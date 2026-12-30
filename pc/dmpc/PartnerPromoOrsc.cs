using Microsoft.Data.Sqlite;

namespace DevMonitor.Windows;

public sealed record PartnerPerformanceSnapshot(
    int? ActivationValue,
    int? PromoTarget,
    double? PromoAchievement,
    int? OrscSimSales,
    DateTime OrscStart,
    DateTime OrscEnd,
    bool OrscComplete,
    int DeviceCount);

public static class PartnerPromoOrsc
{
    private static SqliteConnection Open(string databasePath)
    {
        var connection = new SqliteConnection($"Data Source={databasePath}");
        connection.Open();
        using var command = connection.CreateCommand();
        command.CommandText = @"CREATE TABLE IF NOT EXISTS partner_promo_targets(
            profile TEXT NOT NULL,
            trade_code TEXT NOT NULL,
            target INTEGER NOT NULL CHECK(target > 0),
            updated_at TEXT NOT NULL,
            PRIMARY KEY(profile, trade_code));";
        command.ExecuteNonQuery();
        return connection;
    }

    public static int? GetTarget(string databasePath, string profile, string tradeCode)
    {
        // One target per Trade Code on this Windows installation, independent of the active profile.
        var code = DevMonitorDb.Canonical(tradeCode);
        if (code.Length == 0) return null;
        using var connection = Open(databasePath);
        using var command = connection.CreateCommand();
        command.CommandText = "SELECT target FROM partner_promo_targets WHERE profile=$p AND trade_code=$c";
        command.Parameters.AddWithValue("$p", "local");
        command.Parameters.AddWithValue("$c", code);
        var value = command.ExecuteScalar();
        return value == null || value == DBNull.Value ? null : Convert.ToInt32(value);
    }

    public static void SetTarget(string databasePath, string profile, string tradeCode, int target)
    {
        var code = DevMonitorDb.Canonical(tradeCode);
        if (code.Length == 0) throw new ArgumentException("A partner Trade Code is required.", nameof(tradeCode));
        if (target <= 0) throw new ArgumentOutOfRangeException(nameof(target), "Promo Target must be greater than zero.");
        using var connection = Open(databasePath);
        using var command = connection.CreateCommand();
        command.CommandText = @"INSERT INTO partner_promo_targets(profile,trade_code,target,updated_at)
            VALUES($p,$c,$t,$u)
            ON CONFLICT(profile,trade_code) DO UPDATE SET target=excluded.target,updated_at=excluded.updated_at";
        command.Parameters.AddWithValue("$p", "local");
        command.Parameters.AddWithValue("$c", code);
        command.Parameters.AddWithValue("$t", target);
        command.Parameters.AddWithValue("$u", DateTimeOffset.Now.ToString("O"));
        command.ExecuteNonQuery();
    }

    public static string ResolveTradeCode(DevMonitorDb db, string tradeCode, string partnerName)
    {
        if (!string.IsNullOrWhiteSpace(tradeCode)) return tradeCode.Trim();
        if (string.IsNullOrWhiteSpace(partnerName)) return "";
        foreach (var report in db.Reports().OrderByDescending(x => x.Month).Take(2))
        {
            var partnerKey = DevMonitorDb.Canonical(partnerName);
            var match = db.LoadMonth(report.Month).FirstOrDefault(row =>
                (row.PartnerName.Equals(partnerName.Trim(), StringComparison.OrdinalIgnoreCase) ||
                 DevMonitorDb.Canonical(row.TradeCode) == partnerKey) &&
                !string.IsNullOrWhiteSpace(row.TradeCode));
            if (match != null) return match.TradeCode;
        }
        return "";
    }

    public static PartnerPerformanceSnapshot Calculate(
        DevMonitorDb db, string tradeCode, string partnerName, DateTime asOf, int? promoTarget)
    {
        var today = PaymentRules.CurrentAwareDate(asOf.Date);
        var orscStart = new DateTime(today.Year, today.Month, 1).AddMonths(-1).AddDays(20);
        var orscEnd = new DateTime(today.Year, today.Month, 1).AddDays(19);
        var cappedEnd = today < orscEnd ? today : orscEnd;
        var reports = db.Reports().OrderByDescending(x => x.Month).Take(2).ToList();
        var rows = reports.SelectMany(report => db.LoadMonth(report.Month)).ToList();
        var normalizedCode = DevMonitorDb.Canonical(tradeCode);
        IEnumerable<DeviceRow> matched = rows.Where(row =>
            normalizedCode.Length > 0 && DevMonitorDb.Canonical(row.TradeCode) == normalizedCode);
        var mapped = matched.GroupBy(row => DevMonitorDb.Canonical(row.DeviceId), StringComparer.OrdinalIgnoreCase)
            .Select(group =>
            {
                var first = group.First();
                var daily = group.SelectMany(row => row.Daily)
                    .GroupBy(day => day.Key.Date)
                    .ToDictionary(days => days.Key, days => days.Last().Value);
                return new DeviceRow(first.DeviceId, first.TradeCode, first.PartnerName,
                    first.Cluster, first.Region, first.Territory, first.StaffName, daily);
            }).ToList();
        if (mapped.Count == 0 && !string.IsNullOrWhiteSpace(partnerName))
        {
            var partnerKey = DevMonitorDb.Canonical(partnerName);
            mapped = rows.Where(row => row.PartnerName.Equals(partnerName.Trim(), StringComparison.OrdinalIgnoreCase) ||
                    DevMonitorDb.Canonical(row.TradeCode) == partnerKey)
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
        }

        int? activationValue = null;
        if (mapped.Count > 0)
        {
            var snapshots = db.DeviceSnapshots(mapped.Select(row => row.DeviceId), today)
                .Where(snapshot => string.IsNullOrWhiteSpace(snapshot.Flag)).ToList();
            if (snapshots.Count > 0) activationValue = snapshots.Sum(snapshot => snapshot.ActivationValue);
        }

        int? orscSales = null;
        var complete = false;
        if (mapped.Count > 0)
        {
            orscSales = mapped.Sum(row => row.Daily
                .Where(day => day.Key.Date >= orscStart && day.Key.Date <= cappedEnd)
                .Sum(day => Math.Max(0, day.Value)));
            complete = today >= orscEnd && mapped.All(row =>
                row.Daily.Keys.Any(date => date.Date <= orscStart) &&
                row.Daily.Keys.Any(date => date.Date >= orscEnd));
        }

        double? achievement = activationValue.HasValue && promoTarget is > 0
            ? activationValue.Value * 100.0 / promoTarget.Value
            : null;
        return new PartnerPerformanceSnapshot(activationValue, promoTarget, achievement, orscSales,
            orscStart, orscEnd, complete, mapped.Count);
    }
}
