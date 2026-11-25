import os
from pathlib import Path

# The API key is supplied by the build environment (GitHub Actions secret or
# a local environment variable). Never commit the key to this script or source.
API_KEY = os.environ.get("DRIVE_REPORT_API_KEY", "").strip()
if not API_KEY:
    raise SystemExit("DRIVE_REPORT_API_KEY environment variable is required.")

properties = Path("gradle.properties")
if not properties.is_file():
    raise SystemExit("Top-level gradle.properties was not found.")

lines = properties.read_text(encoding="utf-8").splitlines()
lines = [line for line in lines if not line.strip().startswith("DRIVE_REPORT_API_KEY=")]
lines.append(f"DRIVE_REPORT_API_KEY={API_KEY}")
properties.write_text("\n".join(lines) + "\n", encoding="utf-8")
print("Injected Online Reports API key from the build environment into top-level gradle.properties.")
