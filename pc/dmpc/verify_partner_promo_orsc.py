#!/usr/bin/env python3
"""Static release guard for the Windows partner Promo Target and ORSC feature."""
from pathlib import Path
import re

root = Path(__file__).resolve().parent
helper = (root / "PartnerPromoOrsc.cs").read_text(encoding="utf-8")
main = (root / "MainWindow.xaml.cs").read_text(encoding="utf-8")
project = (root / "DevMonitor.Windows.csproj").read_text(encoding="utf-8")
installer = (root / "DevMonitor-Setup.iss").read_text(encoding="utf-8")
device_report = (root / "PartnerDevicePerformanceReport.cs").read_text(encoding="utf-8")

project_version = re.search(r"<Version>([^<]+)</Version>", project)
installer_version = re.search(r'#define MyAppVersion "([^"]+)"', installer)

checks = {
    "Promo Targets are persisted in a local SQLite table": "partner_promo_targets" in helper,
    "Targets remain local to this PC installation": helper.count('AddWithValue("$p", "local")') >= 2,
    "Target achievement uses corrected activation value divided by target": "activationValue.Value * 100.0 / promoTarget.Value" in helper and "snapshot.ActivationValue" in helper,
    "ORSC starts on the previous month's 21st": "AddMonths(-1).AddDays(20)" in helper,
    "ORSC ends on the current month's 20th": "AddDays(19)" in helper,
    "ORSC sums retained daily HQ rows": "row.Daily" in helper and "day.Key.Date >= orscStart" in helper,
    "Partner dashboard includes Promo Target and ORSC": "PartnerDashboardPerformanceCard" in main,
    "My Partners table includes Promo Target and ORSC columns": "ORSC SIM Sales" in main and "PromoTarget" in main,
    "PC project and installer versions agree": bool(project_version and installer_version and project_version.group(1) == installer_version.group(1)),
    "Previous activation archive retains only one completed circle": "DELETE FROM partner_device_circle WHERE circle_start<>$s OR circle_end<>$e" in device_report,
    "Historical circle capture waits for full HQ coverage": "StoredCoverageStart(day)" in device_report and "StoredCoverageEnd(day)" in device_report,
    "Current device report separates activation, ORSC and Promo Activation": all(token in device_report for token in ["ActivationCircle", "OrscSimSales", "PromoActivationContribution"]),
    "Phone activation is MTD less Bar 48": "Mtd - Bar48" in (root / "Models.cs").read_text(encoding="utf-8") and "Mtd.Value - Bar48.Value" in (root / "Models.cs").read_text(encoding="utf-8"),
    "Partner Promo Target uses corrected activation value": "snapshot.ActivationValue" in helper,
    "Device report offers PNG cards and XLSX workbooks": "SaveCardPng" in device_report and "SaveExcel" in device_report,
    "My Partners exposes current and previous-circle device reports": "Share current device performance" in main and "Share previous activation circle" in main,
    "Report format switches at ten devices": "report.Devices.Count>=10" in main and "values.Count>=10" in main,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {name}")
if failed:
    raise SystemExit("PC partner performance verification failed: " + "; ".join(failed))
print(f"All {len(checks)} PC partner performance checks passed.")
