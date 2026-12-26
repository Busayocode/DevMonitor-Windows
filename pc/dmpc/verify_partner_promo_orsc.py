#!/usr/bin/env python3
"""Static release guard for the Windows partner Promo Target and ORSC feature."""
from pathlib import Path

root = Path(__file__).resolve().parent
helper = (root / "PartnerPromoOrsc.cs").read_text(encoding="utf-8")
main = (root / "MainWindow.xaml.cs").read_text(encoding="utf-8")
project = (root / "DevMonitor.Windows.csproj").read_text(encoding="utf-8")
installer = (root / "DevMonitor-Setup.iss").read_text(encoding="utf-8")

checks = {
    "Promo Targets are persisted in a local SQLite table": "partner_promo_targets" in helper,
    "Targets are scoped by local profile and Trade Code": "PRIMARY KEY(profile, trade_code)" in helper,
    "Target achievement uses Active divided by target": "active.Value * 100.0 / promoTarget.Value" in helper,
    "ORSC starts on the previous month's 21st": "AddMonths(-1).AddDays(20)" in helper,
    "ORSC ends on the current month's 20th": "AddDays(19)" in helper,
    "ORSC sums retained daily HQ rows": "row.Daily" in helper and "day.Key.Date >= orscStart" in helper,
    "Partner dashboard includes Promo Target and ORSC": "PartnerDashboardPerformanceCard" in main,
    "My Partners table includes Promo Target and ORSC columns": "ORSC SIM Sales" in main and "PromoTarget" in main,
    "PC project and installer versions agree": project.count("4.7.0.363") >= 3 and "4.7.0.363" in installer,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {name}")
if failed:
    raise SystemExit("PC partner performance verification failed: " + "; ".join(failed))
print(f"All {len(checks)} PC partner performance checks passed.")
