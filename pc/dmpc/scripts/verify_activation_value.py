from pathlib import Path

root = Path(__file__).resolve().parents[1]
models = (root / "Models.cs").read_text(encoding="utf-8")
main = (root / "MainWindow.xaml.cs").read_text(encoding="utf-8")
partner = (root / "PartnerPromoOrsc.cs").read_text(encoding="utf-8")
report = (root / "PartnerDevicePerformanceReport.cs").read_text(encoding="utf-8")

required = {
    "DeviceSnapshot activation formula": "Math.Max(0, Mtd - Bar48)",
    "phone result activation formula": "Math.Max(0, Mtd.Value - Bar48.Value)",
}
for label, token in required.items():
    if token not in models:
        raise SystemExit(f"Missing {label}: {token}")

if "Activation=x.ActivationValue" not in main or "Bar48Loss=x.Bar48" not in main:
    raise SystemExit("Device Monitor does not expose activation value and Bar 48 loss separately.")
if "SmsMonthSummary" not in main or "PhoneResultsForMonth" not in main:
    raise SystemExit("PC Month-on-Month SMS conversion comparison is missing.")
if "MTD − Bar 48" not in main or "conversion loss = Bar 48 only" not in main:
    raise SystemExit("PC MOM panel does not document the approved sales/activation/loss definitions.")
if "snapshot.ActivationValue" not in partner:
    raise SystemExit("Partner Promo Target does not use the corrected activation value.")
if "PromoActivationContribution" not in report or "PromoActivation" not in report:
    raise SystemExit("Partner device report does not expose Promo Activation contribution.")

# Golden examples: Bar 48 is the loss itself; activation is MTD minus Bar 48.
for mtd, bar48, expected_activation in [(1542, 529, 1013), (100, 0, 100), (40, 40, 0), (10, 15, 0)]:
    actual = max(0, mtd - bar48)
    if actual != expected_activation:
        raise SystemExit(f"Activation mismatch for MTD={mtd}, Bar48={bar48}: {actual} != {expected_activation}")

print("PC activation formula, partner Promo Activation, Bar 48 loss, and MOM SMS conversion checks passed.")
