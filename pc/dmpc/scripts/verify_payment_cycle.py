from pathlib import Path

rules = Path("PaymentRules.cs").read_text(encoding="utf-8")
window = Path("MainWindow.xaml.cs").read_text(encoding="utf-8")
required_rules = [
    "date.Day >= 26",
    "date.Month,26",
    "date.AddMonths(1).Month,25",
    "date.AddMonths(-1).Month,26",
    "date.Month,25",
]
required_window = [
    "monthStart.AddDays(24)",
    "if(asOf.Day>=26)",
    "baseline through the 25th",
    "no successful post-25th activation-value result yet",
]
missing = [x for x in required_rules if x not in rules] + [x for x in required_window if x not in window]
if missing:
    raise SystemExit("PC 26th–25th payment-cycle guard failed: " + ", ".join(missing))
for stale in ["date.Day >= 21", "Month,21", "Month,20"]:
    if stale in rules:
        raise SystemExit("Obsolete 21st–20th payment-cycle rule remains in PC PaymentRules.cs: " + stale)
print("DevMonitor PC payment-cycle source guard passed: both dates use 26th–25th.")
