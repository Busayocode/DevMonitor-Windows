# Device and Partner Code Rules

These rules are shared by Full DevMonitor Android, Gateway Edition, Gateway Worker, and DevMonitor PC.

## Device codes

- Device codes are normalized; partner codes are not.
- Recognize GLO device identifiers by their `GLO-XX-` prefix, where `XX` is the two-letter device family. This includes known and previously unseen families.
- For an extended device identifier, keep the prefix `GLO-XX` and the final four alphanumeric characters, then join them with one hyphen.
- Convert the result to uppercase before sending an SMS to 3030.
- Already-short device codes remain in their existing structure, with uppercase applied.
- If a device code does not match the extended pattern, do not guess at a shortened form.

Examples:

| Original device code | Code sent to 3030 |
|---|---|
| `GLO-FR-OGN-2F0-FROGU0255-076A` | `GLO-FR-076A` |
| `GLO-FH-OGN-2F0-FROGU0255-859K` | `GLO-FH-859K` |
| `glo-gd-678j` | `GLO-GD-678J` |

## Partner codes

- Convert partner codes to uppercase only.
- Preserve every character and separator; do not shorten, split, or rewrite the code.
- Do not pass partner codes through the device-code normalizer.
- Partner names are not codes and must remain unchanged.

## Import and sending boundaries

- When importing reports, normalize only the device-code field.
- Keep Trade/Partner Code fields separate and apply uppercase-only handling to those fields.
- At the 3030 sending boundary, normalize device queries only. Partner queries retain their full code, uppercased.
