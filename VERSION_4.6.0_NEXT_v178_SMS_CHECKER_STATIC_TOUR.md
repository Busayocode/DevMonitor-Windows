# DevMonitor 4.6.0-NEXT v178 — Context-Aware Static SMS CHECKER Tour

## Implemented

The SMS CHECKER guided-tour trigger and presentation were corrected to avoid clashing with the established Check My Devices workflow.

### Trigger boundary

- Dashboard **SMS CHECKER** button: automatic tour on first dashboard use only.
- **CHECK MY DEVICES**: no automatic SMS CHECKER tour.
- Bottom navigation / ordinary Device Monitor navigation: no automatic SMS CHECKER tour.
- Manual **Take the Guided Tour Again**: explicitly allowed to force the tour.

### Context awareness

The tour evaluates the current Device Monitor state before choosing its first step. It skips setup that is already established, including an active selected SIM and existing loaded codes/results. The Check My Devices path therefore remains free to establish and immediately use the user's selected devices.

### Static/automatic presentation

The SMS CHECKER tour follows the dashboard orientation style: it does not ask the user to press a separate Next/Start/Continue button merely to advance the explanation. Informational stages advance automatically. Action stages remain attached to the real SMS CHECKER controls and advance when the corresponding real workflow state is reached.

### Protected

No changes were made to payment formulas, payment progression, payment-cycle rules, HQ report authority, Company Skeleton data, Profile Builder hierarchy, Month-on-Month architecture, SMS destination/protocol, or the explicit-refresh performance culture.

## Build status

Source package updated to versionCode 178. GitHub Actions remains the authoritative compile gate. No successful Gradle build is claimed from this environment.
