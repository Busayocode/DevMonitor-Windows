# DevMonitor Full v366 — Historical Active-Count Integrity Guard

## Purpose

Compare every successful 3030 result's Active count with the latest trusted historical result for the same canonical device or partner code.

## Rules

- A lower Active count than the previous trusted result is flagged as **HIGHLY QUESTIONABLE**. Active is treated as a cumulative count and should not decrease.
- An increase is flagged when it adds at least 20 and is at least as large as the previous Active count (a doubling or greater). Example: 50 → 150 is flagged.
- The detector uses the separate Device Monitor or My Partners history for the current menu, plus the completed-run history for that exact code.
- A previously flagged result is never used as the next trusted baseline.
- The first result for a code is not flagged because there is no baseline.
- Missing Active values do not trigger this check.

## User experience and data safety

- Keep the original 3030 response and parsed values unchanged.
- Display a red **HIGHLY QUESTIONABLE RESULT** warning on the affected row and a summary alert above the results list.
- Show the warning in saved SMS history.
- Exclude flagged results from trusted success counts, conversion totals, and Device Monitor observation/payment calculations.
- Disable the EARNING PROGRESS action for a flagged result until a fresh recheck clears the warning.
- Rechecking the same code runs the comparison again. A normal result clears the current warning; a still-questionable result remains flagged.
- No automatic correction, deletion, or silent replacement of the reported Active count.

## Scope

Android Full DevMonitor only. Device Monitor and My Partners retain separate history databases. No changes to SMS sending, retry, timeout, SIM selection, gateway transport, payment formulas, MOM rules, Loaded Report logic, or Windows build.

## Verification

The v366 GitHub workflow runs focused unit tests for first-result handling, decreases, large increases, normal changes, partner-code isolation, and exclusion of previously flagged baselines, followed by the signed Full Android release build.
