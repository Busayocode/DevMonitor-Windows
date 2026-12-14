# DevMonitor 5.2 Next — Product Improvement Proposals

**Status:** Proposal / documentation only  
**Branch:** `5.2-next`  
**Baseline:** `feature/device-partner-code-rules-all-apps`  
**Scope:** Proposals beginning with roadmap item 3. This document does not authorize implementation or change existing app behaviour.

## Product direction

DevMonitor should remain a practical personal operations assistant. Improvements should make daily work easier, bring useful information together, reduce repetitive effort, and surface technical problems early.

The app must not become a workplace supervisor. Avoid performance-policing language, employee scorecards, unnecessary accountability reports, or notifications that feel like management reviews. Insights should be factual, useful, and easy to dismiss or explore.

## Existing item retained from roadmap item 2

- **Duplicate report detection remains approved and in scope.**
- This proposal does not expand item 2 into manual-edit audit trails, user attribution, before-and-after surveillance, or performance accountability features.

## 3. Operational dashboard

### Purpose
Provide a concise overview that answers:
1. What is happening across the operation?
2. Is anything technically or operationally stuck?
3. What information may be useful to look at today?

### Candidate dashboard content
- Active device count.
- Activation progress against the applicable target and activation cycle.
- Company and partner summary.
- Today's SMS-checking progress.
- Devices with missing or unusual data that may need a closer look.
- Gateway jobs waiting, failed, or completed, where relevant to the installed edition.
- A small feed of useful recent events, such as report imports or completed checks.

### Experience principles
- Prioritize at-a-glance clarity over dense KPI walls.
- Allow tapping a summary to open its relevant existing screen or filtered list.
- Keep the dashboard configurable or progressively refined; do not force every metric onto every user.
- Explain unusual values neutrally. Do not label people as poor performers or create employee rankings by default.
- Respect the app's existing activation-circle and payment-cycle definitions; do not combine them.

### Acceptance direction
A user should be able to understand the current operational picture quickly and reach the relevant detail without navigating through several menus.

## 4. Reporting and historical analysis

### Purpose
Make existing operational history easier to compare, understand, and share.

### Candidate improvements
- Daily, weekly, and monthly summaries.
- Compare the current activation cycle with the previous cycle.
- Device-level trends over time.
- Company-versus-partner summaries.
- Partner and staff filters where already supported by the data model and user workflow.
- Export selected reports to Excel and PDF.
- A consolidated report that brings together the key existing report types.

### Guardrails
- Reuse verified stored data; do not fabricate missing historical values.
- Clearly identify date ranges, activation cycles, and payment periods.
- Keep existing report downloads and the Drive-report configuration working.
- Do not create rankings or employee appraisal reports by default.

### Acceptance direction
Users can answer practical questions such as “How does this cycle compare with the last one?” and export the relevant figures without manually combining several screens.

## 5. Reliability and system transparency

### Purpose
Help users understand whether DevMonitor's own services are working and recover gracefully from interruptions.

### Candidate system-health view
- Local database availability.
- Last successful synchronization, where synchronization is used.
- SMS service state and last successful check.
- Gateway connection and job state in gateway-enabled editions.
- Pending or failed operations.
- Last successful report download/import.
- Clear, user-readable explanations when a service is unavailable.

### Recovery improvements to evaluate
- Safer resume after app or device interruption.
- Clear indication when an operation is still running, queued, paused, or failed.
- Retry controls only where safe, with no uncontrolled automatic retry loops.
- Preserve user data when an operation fails.
- Provide a simple diagnostic summary that can be shared when requesting technical support.

### Guardrails
- Do not expose secrets, tokens, phone numbers, or sensitive account data in diagnostic output.
- Do not imply that a service is healthy merely because the app can open.
- Distinguish local device status, Cloudflare Worker status, Firebase status, and gateway status.

### Acceptance direction
A user can tell whether the app is working, what is not working, and what safe next step is available without needing to interpret raw technical errors.

## 6. Usability and everyday efficiency

### Purpose
Reduce the effort required to complete frequent tasks.

### Candidate improvements
- Search across devices, partners, and profiles.
- More efficient bulk device editing.
- Useful filters and saved views.
- Clear navigation between SMS Checker, Partner Menu, and reports.
- Undo or safe confirmation for destructive actions.
- Clear first-use guidance for features that are otherwise confusing.
- Consistent interaction patterns across Full Android, Gateway Edition, Gateway Worker, and DevMonitor PC where the feature exists.

### Guardrails
- Preserve established workflows unless a change is explicitly approved.
- Do not add extra confirmation steps to harmless routine actions.
- Keep edition-specific capabilities distinct; for example, do not introduce native SMS permissions into Gateway Edition.
- Avoid adding controls that look interactive but do not perform a real action.

### Acceptance direction
Common tasks take fewer steps, are easier to understand, and behave consistently without disrupting familiar workflows.

## 7. DevMonitor Intelligence — optional later layer

### Purpose
Offer concise, data-grounded observations that help the user notice meaningful changes without manually inspecting every record.

### Candidate capabilities
- Summarize notable changes since the previous check.
- Point out missing reports or unusual data movements.
- Show simple trend comparisons.
- Provide an optional projection of progress against a target when enough reliable history exists.
- Explain which underlying records support an observation.

### Guardrails
- Start with transparent, deterministic rules rather than an opaque AI dependency.
- Never invent observations when data is missing or stale.
- Label projections as estimates, show their basis, and avoid false precision.
- Keep this feature optional and non-intrusive.
- No employee surveillance, performance policing, or automatic disciplinary-style summaries.

### Acceptance direction
The intelligence layer offers useful observations, explains their evidence, and leaves decisions and actions with the user.

## Suggested delivery sequence

1. Finish and verify current app fixes before starting new feature work.
2. Design the operational dashboard using existing, verified data.
3. Improve historical comparisons and report exports.
4. Add a system-health view and safe recovery guidance.
5. Refine high-frequency workflows and navigation.
6. Consider the optional intelligence layer after data quality and historical coverage are sufficient.

## Implementation policy

- This branch is a separate 5.2 planning and development line.
- This initial commit is documentation only; no application source, build configuration, permissions, backend, or release workflow is changed.
- Implement proposals incrementally, with explicit acceptance criteria and regression tests.
- Preserve existing production branches and releases.
- Any cross-app feature must be evaluated separately for Full Android, Gateway Edition, Gateway Worker, and DevMonitor PC; do not assume all editions share the same capabilities.
