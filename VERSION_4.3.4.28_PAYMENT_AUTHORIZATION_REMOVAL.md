# FieldPulse 4.3.4.28 — Payment Access Simplification

## Purpose
Remove the partner-payment authorization gate from the Payments experience.

## Behavior
- Payments is directly accessible without Partner Authorization.
- Monthly activation and Sunday payment calculations remain unchanged.
- Partner incentive rates remain confidential and are not displayed.
- Agent/device and partner-group payment estimates remain available from the loaded HQ/SIMReg data.
- FDS, app-download and recharge tiers above the assumed minimum remain excluded where the source report cannot establish them.
- Sunday activations remain part of the monthly activation count once; the Sunday bonus is assessed independently per calendar Sunday, requiring at least 5 qualifying activations on that Sunday, with an additional ₦200 per qualifying activation.
- The existing working Aurora UI, SIMReg behavior, Excel handling and payment flyer are preserved.

## Scope discipline
The change removes the user-facing payment authorization/access gate. The underlying Firebase/authentication source files are retained in this build to avoid unnecessary dependency/toolchain or unrelated authentication churn.
