# MT5SL v3.0 (Init-Plus Modify Flow + One-Tap SET SL + Live Step Diagnostics)

## What's Fixed in v3.0
1. **Initialize-Then-Inject Modify Flow:** When MT5's SL box shows `Not set`, MT5SL taps `+` first to initialize MT5's numeric price state, injects the exact `$3.00` loss SL price, and nudges `+`/`-` (or steps exact ticks if `ACTION_SET_TEXT` is blocked) so `MODIFY` reliably turns bright white and submits.
2. **Default `CHART_AUTOHOP` Mode (No Screen-Capture Permission Needed):** Instantly detects open trades from the middle tab's floating P&L badge (`< 500 ms`), avoiding Android 14/15 `Share one app` freeze issues.
3. **One-Tap `SET SL` Button & Persistent Diagnostic Banner:** Tap `SET SL` on the floating pill anytime to force an immediate SL update and see the exact step trace (`Entry`, `Target SL`, `Box text`, `MODIFY` state) right on the pill.
