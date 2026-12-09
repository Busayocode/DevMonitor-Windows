using System.IO;
using ClosedXML.Excel;

namespace DevMonitor.Windows;

public static class ReportImporter
{
    public static List<DeviceRow> Read(string path,out DateTime coverageStart,out DateTime coverageEnd)
    {
        using var wb=new XLWorkbook(path);
        var ws=wb.Worksheets.First();
        var used=ws.RangeUsed() ?? throw new InvalidDataException("The workbook contains no data.");
        var rows=used.RowsUsed().ToList();
        if(rows.Count<2) throw new InvalidDataException("The report does not contain a data table.");

        var header=rows[0].Cells().Select(c=>c.GetString().Trim()).ToList();
        int Find(params string[] names){
            for(int i=0;i<header.Count;i++) if(names.Any(n=>header[i].Contains(n,StringComparison.OrdinalIgnoreCase))) return i+1;
            return -1;
        }
        // Prefer an explicitly named device column. A generic "code" match
        // must never capture a preceding Trade/Partner Code column.
        var deviceCol=Find("device");
        if(deviceCol<1) deviceCol=Find("serial");
        if(deviceCol<1) deviceCol=Find("sim");
        if(deviceCol<1) {
            var genericCode=Find("code");
            if(genericCode>0 &&
               !header[genericCode-1].Contains("partner",StringComparison.OrdinalIgnoreCase) &&
               !header[genericCode-1].Contains("trade",StringComparison.OrdinalIgnoreCase))
                deviceCol=genericCode;
        }
        if(deviceCol<1) throw new InvalidDataException("Could not identify the device/code column.");

        var dateCols=new List<(int col,DateTime date)>();
        for(int c=1;c<=used.ColumnCount();c++){
            var h=header.ElementAtOrDefault(c-1)??"";
            if(DateTime.TryParse(h,out var d)) dateCols.Add((c,d.Date));
            else if(DateTime.TryParse(ws.Cell(1,c).Value.ToString(),out d)) dateCols.Add((c,d.Date));
        }
        if(dateCols.Count==0){
            // Some HQ files place dates on the second header row.
            for(int c=1;c<=used.ColumnCount();c++) if(DateTime.TryParse(ws.Cell(2,c).GetString(),out var d)) dateCols.Add((c,d.Date));
        }
        if(dateCols.Count==0) throw new InvalidDataException("No daily date columns were detected.");

        int Col(string text, string fallback=""){
            var i=Find(text);return i>0?i:Find(fallback);
        }
        var trade=Find("trade");
        if(trade<1) {
            for(int i=0;i<header.Count;i++) {
                var h=header[i];
                if(i+1!=deviceCol &&
                   h.Contains("partner",StringComparison.OrdinalIgnoreCase) &&
                   h.Contains("code",StringComparison.OrdinalIgnoreCase)) {
                    trade=i+1;
                    break;
                }
            }
        }
        if(trade<1) {
            for(int i=0;i<header.Count;i++) {
                var h=header[i];
                if(i+1!=deviceCol &&
                   h.Contains("code",StringComparison.OrdinalIgnoreCase) &&
                   !h.Contains("device",StringComparison.OrdinalIgnoreCase)) {
                    trade=i+1;
                    break;
                }
            }
        }
        // Do not mistake a "Partner Code" column for the partner-name column.
        var partner=Find("partner name");
        if(partner<1) partner=Find("channel partner");
        if(partner<1) partner=Find("name");
        var cluster=Col("cluster");
        var region=Col("region");var territory=Col("territory");var staff=Col("staff");
        var map=new Dictionary<string,DeviceRow>(StringComparer.OrdinalIgnoreCase);
        foreach(var row in rows.Skip(1)){
            var id=row.Cell(deviceCol).GetString().Trim();if(string.IsNullOrWhiteSpace(id))continue;
            var daily=new Dictionary<DateTime,int>();
            foreach(var dc in dateCols){
                var cell=row.Cell(dc.col);if(int.TryParse(cell.GetString(),out var n))daily[dc.date]=n;
                else if(cell.TryGetValue<int>(out var ni))daily[dc.date]=ni;
                else if(double.TryParse(cell.GetString(),out var dn))daily[dc.date]=(int)dn;
            }
            var canonical=DeviceCodeRules.Normalize(id);
            map[canonical]=new DeviceRow(canonical,
                trade>0?DeviceCodeRules.NormalizePartnerCode(row.Cell(trade).GetString()):"",
                partner>0?row.Cell(partner).GetString():"",
                cluster>0?row.Cell(cluster).GetString():"",
                region>0?row.Cell(region).GetString():"",
                territory>0?row.Cell(territory).GetString():"",
                staff>0?row.Cell(staff).GetString():"",daily);
        }
        coverageStart=dateCols.Min(x=>x.date);coverageEnd=dateCols.Max(x=>x.date);
        return map.Values.ToList();
    }
}
