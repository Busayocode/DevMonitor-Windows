using System.IO;
using System.Globalization;
using ClosedXML.Excel;
using Microsoft.Data.Sqlite;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace DevMonitor.Windows;

public sealed record PartnerDevicePerformanceRow(
    string DeviceCode,
    int? ActivationCircle,
    int? OrscSimSales,
    int? PromoActivationContribution,
    double? PromoTargetContributionPercent);

public sealed record PartnerDevicePerformanceData(
    string TradeCode,
    DateTime ActivationStart,
    DateTime ActivationThrough,
    DateTime OrscStart,
    DateTime OrscThrough,
    int? PromoTarget,
    int? PromoActivation,
    double? PromoAchievementPercent,
    IReadOnlyList<PartnerDevicePerformanceRow> Devices);

public sealed record PartnerActivationCircleValue(string DeviceCode, int Activation);

/// <summary>Persists only the immediately previous completed 26th–25th circle.</summary>
public static class PartnerDeviceCircleArchive
{
    private static string FilePath
    {
        get
        {
            var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "DevMonitor");
            Directory.CreateDirectory(dir);
            return Path.Combine(dir, "partner_device_circle_history.db");
        }
    }

    private static SqliteConnection Open()
    {
        var connection = new SqliteConnection($"Data Source={FilePath}");
        connection.Open();
        using var command = connection.CreateCommand();
        command.CommandText = @"CREATE TABLE IF NOT EXISTS partner_device_circle(
            trade_code TEXT NOT NULL, device_code TEXT NOT NULL,
            circle_start TEXT NOT NULL, circle_end TEXT NOT NULL,
            activation_value INTEGER NOT NULL CHECK(activation_value>0),
            captured_at TEXT NOT NULL,
            PRIMARY KEY(trade_code,device_code,circle_start,circle_end));
            CREATE INDEX IF NOT EXISTS idx_partner_device_circle_lookup
            ON partner_device_circle(trade_code,circle_start,circle_end);";
        command.ExecuteNonQuery();
        return connection;
    }

    public static bool CapturePreviousCompleted(DevMonitorDb db, DateTime? asOfRequested = null)
    {
        var asOf = PaymentRules.CurrentAwareDate(asOfRequested ?? DateTime.Today);
        var currentStart = PaymentRules.PaymentCycleForDate(asOf).Start;
        var end = currentStart.AddDays(-1);
        var priorMonth = end.AddMonths(-1);
        var start = new DateTime(priorMonth.Year, priorMonth.Month, 26);
        if (start.AddMonths(1).AddDays(-1) != end) return false;

        // Require every date in the circle to be covered by a stored HQ report before replacing history.
        for (var day = start; day <= end; day = day.AddDays(1))
        {
            var coverageStart = db.StoredCoverageStart(day);
            var coverageEnd = db.StoredCoverageEnd(day);
            if (coverageStart is null || coverageEnd is null ||
                coverageStart.Value.Date > day.Date || coverageEnd.Value.Date < day.Date) return false;
        }

        var firstMonth = new DateTime(start.Year, start.Month, 1);
        var lastMonth = new DateTime(end.Year, end.Month, 1);
        var rows = db.LoadMonth(firstMonth).Concat(
            firstMonth == lastMonth ? Enumerable.Empty<DeviceRow>() : db.LoadMonth(lastMonth));
        var byPartner = rows
            .Where(row => !string.IsNullOrWhiteSpace(row.TradeCode) && !string.IsNullOrWhiteSpace(row.DeviceId))
            .GroupBy(row => DevMonitorDb.Canonical(row.TradeCode), StringComparer.OrdinalIgnoreCase)
            .ToList();

        using var connection = Open();
        using var tx = connection.BeginTransaction();
        using (var prune = connection.CreateCommand())
        {
            prune.Transaction = tx;
            prune.CommandText = "DELETE FROM partner_device_circle WHERE circle_start<>$s OR circle_end<>$e";
            prune.Parameters.AddWithValue("$s", start.ToString("yyyy-MM-dd"));
            prune.Parameters.AddWithValue("$e", end.ToString("yyyy-MM-dd"));
            prune.ExecuteNonQuery();
        }
        using (var replace = connection.CreateCommand())
        {
            replace.Transaction = tx;
            replace.CommandText = "DELETE FROM partner_device_circle WHERE circle_start=$s AND circle_end=$e";
            replace.Parameters.AddWithValue("$s", start.ToString("yyyy-MM-dd"));
            replace.Parameters.AddWithValue("$e", end.ToString("yyyy-MM-dd"));
            replace.ExecuteNonQuery();
        }
        foreach (var partner in byPartner)
        {
            var devices = partner.GroupBy(row => DevMonitorDb.Canonical(row.DeviceId), StringComparer.OrdinalIgnoreCase);
            foreach (var device in devices)
            {
                var total = device.SelectMany(row => row.Daily)
                    .Where(day => day.Key.Date >= start.Date && day.Key.Date <= end.Date)
                    .GroupBy(day => day.Key.Date)
                    .Sum(days => Math.Max(0, days.Last().Value));
                if (total <= 0) continue;
                using var insert = connection.CreateCommand();
                insert.Transaction = tx;
                insert.CommandText = @"INSERT OR REPLACE INTO partner_device_circle
                    (trade_code,device_code,circle_start,circle_end,activation_value,captured_at)
                    VALUES($t,$d,$s,$e,$v,$at)";
                insert.Parameters.AddWithValue("$t", partner.Key);
                insert.Parameters.AddWithValue("$d", device.Key);
                insert.Parameters.AddWithValue("$s", start.ToString("yyyy-MM-dd"));
                insert.Parameters.AddWithValue("$e", end.ToString("yyyy-MM-dd"));
                insert.Parameters.AddWithValue("$v", total);
                insert.Parameters.AddWithValue("$at", DateTimeOffset.UtcNow.ToString("O"));
                insert.ExecuteNonQuery();
            }
        }
        tx.Commit();
        return true;
    }

    public static List<PartnerActivationCircleValue> Load(string tradeCode, DateTime start, DateTime end)
    {
        using var connection = Open();
        using var command = connection.CreateCommand();
        command.CommandText = @"SELECT device_code,activation_value FROM partner_device_circle
            WHERE trade_code=$t AND circle_start=$s AND circle_end=$e AND activation_value>0
            ORDER BY activation_value DESC,device_code";
        command.Parameters.AddWithValue("$t", DevMonitorDb.Canonical(tradeCode));
        command.Parameters.AddWithValue("$s", start.ToString("yyyy-MM-dd"));
        command.Parameters.AddWithValue("$e", end.ToString("yyyy-MM-dd"));
        using var reader = command.ExecuteReader();
        var values = new List<PartnerActivationCircleValue>();
        while (reader.Read()) values.Add(new(reader.GetString(0), reader.GetInt32(1)));
        return values;
    }
}

public static class PartnerDeviceReportCalculator
{
    public static PartnerDevicePerformanceData Calculate(DevMonitorDb db, string tradeCode, DateTime asOfRequested, int? promoTarget)
    {
        var asOf = PaymentRules.CurrentAwareDate(asOfRequested);
        var cycle = PaymentRules.PaymentCycleForDate(asOf);
        var orscStart = new DateTime(asOf.Year, asOf.Month, 1).AddMonths(-1).AddDays(20);
        var orscEnd = new DateTime(asOf.Year, asOf.Month, 1).AddDays(19);
        var orscDataEnd = asOf < orscEnd ? asOf : orscEnd;
        var normalizedTrade = DevMonitorDb.Canonical(tradeCode);
        var months = db.Reports().OrderByDescending(report => report.Month).Take(2).ToList();
        var mapped = months.SelectMany(report => db.LoadMonth(report.Month))
            .Where(row => DevMonitorDb.Canonical(row.TradeCode) == normalizedTrade)
            .GroupBy(row => DevMonitorDb.Canonical(row.DeviceId), StringComparer.OrdinalIgnoreCase)
            .Select(group =>
            {
                var first = group.First();
                var daily = group.SelectMany(row => row.Daily)
                    .GroupBy(day => day.Key.Date)
                    .ToDictionary(days => days.Key, days => days.Last().Value);
                return new DeviceRow(first.DeviceId, first.TradeCode, first.PartnerName,
                    first.Cluster, first.Region, first.Territory, first.StaffName, daily);
            }).ToList();
        var snapshots = db.DeviceSnapshots(mapped.Select(row => row.DeviceId), asOf)
            .ToDictionary(snapshot => DevMonitorDb.Canonical(snapshot.DeviceId), StringComparer.OrdinalIgnoreCase);
        var devices = mapped.Select(row =>
        {
            var id = DevMonitorDb.Canonical(row.DeviceId);
            int? promoActivation = snapshots.TryGetValue(id, out var snapshot) && string.IsNullOrWhiteSpace(snapshot.Flag) ? snapshot.ActivationValue : null;
            promoActivation = promoActivation > 0 ? promoActivation : null;
            var activation = row.Daily.Where(day => day.Key.Date >= cycle.Start.Date && day.Key.Date <= asOf.Date)
                .Sum(day => Math.Max(0, day.Value));
            int? activationValue = activation > 0 ? activation : null;
            var orsc = row.Daily.Where(day => day.Key.Date >= orscStart.Date && day.Key.Date <= orscDataEnd.Date)
                .Sum(day => Math.Max(0, day.Value));
            int? orscValue = orsc > 0 ? orsc : null;
            if (activationValue is null && orscValue is null && promoActivation is null) return null;
            return new PartnerDevicePerformanceRow(id, activationValue, orscValue, promoActivation,
                promoActivation.HasValue && promoTarget is > 0 ? promoActivation.Value * 100.0 / promoTarget.Value : null);
        }).Where(row => row is not null).Cast<PartnerDevicePerformanceRow>()
          .OrderByDescending(row => row.ActivationCircle ?? 0).ThenBy(row => row.DeviceCode).ToList();
        var promoActivation = devices.Where(row => row.PromoActivationContribution.HasValue).Sum(row => row.PromoActivationContribution!.Value);
        int? activeTotal = devices.Any(row => row.PromoActivationContribution.HasValue) ? promoActivation : null;
        return new PartnerDevicePerformanceData(normalizedTrade, cycle.Start, asOf, orscStart, orscEnd,
            promoTarget, activeTotal, activeTotal.HasValue && promoTarget is > 0 ? activeTotal.Value * 100.0 / promoTarget.Value : null, devices);
    }
}

public static class PartnerDeviceReportExporter
{
    public static void SaveExcel(string path, PartnerDevicePerformanceData report)
    {
        using var workbook = new XLWorkbook();
        var sheet = workbook.Worksheets.Add("Device Performance");
        sheet.Cell(1, 1).Value = "DevMonitor Partner Device Performance";
        sheet.Cell(2, 1).Value = "Activation Circle"; sheet.Cell(2, 2).Value = $"{report.ActivationStart:yyyy-MM-dd} to {report.ActivationThrough:yyyy-MM-dd}";
        sheet.Cell(3, 1).Value = "ORSC Period"; sheet.Cell(3, 2).Value = $"{report.OrscStart:yyyy-MM-dd} to {report.OrscThrough:yyyy-MM-dd}";
        sheet.Cell(4, 1).Value = "Promo Target"; sheet.Cell(4, 2).Value = report.PromoTarget;
        sheet.Cell(5, 1).Value = "Promo Activation achieved"; sheet.Cell(5, 2).Value = report.PromoActivation;
        sheet.Cell(6, 1).Value = "Partner Achievement"; sheet.Cell(6, 2).Value = report.PromoAchievementPercent;
        var header = 8;
        sheet.Cell(header, 1).Value = "Device Code";
        sheet.Cell(header, 2).Value = "Activation Circle";
        sheet.Cell(header, 3).Value = "ORSC SIM Sales";
        sheet.Cell(header, 4).Value = "Promo Activation Contribution";
        sheet.Cell(header, 5).Value = "Promo Target Contribution (%)";
        for (var i = 0; i < report.Devices.Count; i++)
        {
            var row = report.Devices[i]; var targetRow = header + i + 1;
            sheet.Cell(targetRow, 1).Value = row.DeviceCode;
            if (row.ActivationCircle.HasValue) sheet.Cell(targetRow, 2).Value = row.ActivationCircle.Value;
            if (row.OrscSimSales.HasValue) sheet.Cell(targetRow, 3).Value = row.OrscSimSales.Value;
            if (row.PromoActivationContribution.HasValue) sheet.Cell(targetRow, 4).Value = row.PromoActivationContribution.Value;
            if (row.PromoTargetContributionPercent.HasValue) sheet.Cell(targetRow, 5).Value = row.PromoTargetContributionPercent.Value;
        }
        sheet.Columns().AdjustToContents();
        sheet.SheetView.FreezeRows(header);
        workbook.SaveAs(path);
    }

    public static void SaveHistoricalExcel(string path, string tradeCode, DateTime start, DateTime end, IReadOnlyList<PartnerActivationCircleValue> values)
    {
        using var workbook = new XLWorkbook();
        var sheet = workbook.Worksheets.Add("Activation Circle");
        sheet.Cell(1, 1).Value = "Previous Partner Activation Circle";
        sheet.Cell(2, 1).Value = "Period"; sheet.Cell(2, 2).Value = $"{start:yyyy-MM-dd} to {end:yyyy-MM-dd}";
        sheet.Cell(4, 1).Value = "Device Code"; sheet.Cell(4, 2).Value = "Activation";
        for (var i = 0; i < values.Count; i++) { sheet.Cell(i + 5, 1).Value = values[i].DeviceCode; sheet.Cell(i + 5, 2).Value = values[i].Activation; }
        sheet.Columns().AdjustToContents(); sheet.SheetView.FreezeRows(4); workbook.SaveAs(path);
    }

    public static void SaveCardPng(string path, string title, string period, string tradeCode, IEnumerable<string> lines)
    {
        var stack = new StackPanel { Margin = new Thickness(34), Background = Brushes.White };
        stack.Children.Add(new TextBlock { Text = "DEVMonitor", FontSize = 16, FontWeight = FontWeights.Bold, Foreground = new SolidColorBrush(Color.FromRgb(0, 132, 61)), Margin = new Thickness(0, 0, 0, 10) });
        stack.Children.Add(new TextBlock { Text = title, FontSize = 28, FontWeight = FontWeights.Bold, Foreground = new SolidColorBrush(Color.FromRgb(18, 35, 58)), TextWrapping = TextWrapping.Wrap });
        if (!string.IsNullOrWhiteSpace(tradeCode))
            stack.Children.Add(new TextBlock { Text = $"Trade Code: {tradeCode}", FontSize = 14, Foreground = Brushes.SlateGray, Margin = new Thickness(0, 8, 0, 2) });
        stack.Children.Add(new TextBlock { Text = period, FontSize = 14, Foreground = Brushes.SlateGray, Margin = new Thickness(0, 0, 0, 18) });
        foreach (var line in lines)
            stack.Children.Add(new TextBlock { Text = line, FontSize = 16, FontWeight = FontWeights.SemiBold, Foreground = new SolidColorBrush(Color.FromRgb(35, 50, 68)), Margin = new Thickness(0, 4, 0, 4), TextWrapping = TextWrapping.Wrap });
        var border = new Border { Background = new SolidColorBrush(Color.FromRgb(239, 247, 250)), CornerRadius = new CornerRadius(20), Child = stack, Padding = new Thickness(10) };
        border.Measure(new Size(1000, double.PositiveInfinity));
        border.Arrange(new Rect(0, 0, 1000, border.DesiredSize.Height));
        border.UpdateLayout();
        var bitmap = new RenderTargetBitmap(1500, Math.Max(400, (int)Math.Ceiling(border.ActualHeight * 1.5)), 144, 144, PixelFormats.Pbgra32);
        bitmap.Render(border);
        var encoder = new PngBitmapEncoder(); encoder.Frames.Add(BitmapFrame.Create(bitmap));
        using var stream = File.Create(path); encoder.Save(stream);
    }
}
