import os
from pathlib import Path

# Read the key only from the build environment; never store it in source.
api_key = os.environ.get("DRIVE_REPORT_API_KEY", "").strip()
if not api_key:
    raise SystemExit("DRIVE_REPORT_API_KEY environment variable is required.")

properties = Path("gradle.properties")
if not properties.is_file():
    raise SystemExit("Top-level gradle.properties was not found.")

lines = properties.read_text(encoding="utf-8").splitlines()
lines = [line for line in lines if not line.strip().startswith("DRIVE_REPORT_API_KEY=")]
lines.append(f"DRIVE_REPORT_API_KEY={api_key}")
properties.write_text("\n".join(lines) + "\n", encoding="utf-8")
print("Injected Online Reports API key from the build environment.")
