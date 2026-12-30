# Wear OS validation

CI renders synthetic vehicle data with Robolectric. Download the reports artifact and inspect
`watch-screens` for clipping, especially the multi-car charging label and confirmation prompt.
These renders do not measure device performance.

## Physical watch run

Use a dedicated test watch with a local demo session. Do not issue commands to a real vehicle.
Record watch model, screen size, Android version, commit, network type, brightness and battery level.
Use a release build signed with your test key. Install manually and select demo mode.
Keep the same conditions for the reference and candidate builds.

1. On a 192 dp round display and a larger watch, inspect sign-in, Details, charging and confirmation
   screens with standard and large fonts. Verify crown scrolling, swipe-back and TalkBack labels.
2. With only the test watch attached, run these read-only measurements before and after each run.

```sh
adb shell dumpsys battery
adb shell dumpsys gfxinfo com.droid.wearoslucidwatch
adb shell dumpsys meminfo com.droid.wearoslucidwatch
```

3. For each polling profile, repeat a five-minute foreground session three times. Open Details,
   scroll, return home, and visit Climate and Charging every minute. Record changes in frame totals,
   janky frames, memory and charge counter if available. Compare medians. The demo excludes radio
   and real network costs. Record unsupported counters as unavailable.
4. Return to the watch face for 30 minutes with the Tile and complication enabled. Record battery
   change and check for unsolicited foreground UI. Repeat without those surfaces.
5. Repeat with an authorized test account for network measurements only. Disable wake on open
   before connecting. Observe passive status, avoid vehicle commands and keep account data private.

| Build | Device | Profile | Run | Janky / total frames | PSS change | Charge change | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- |
| | | | | | | | |

Investigate regressions against the same watch and OS. Do not publish raw account, vehicle or
diagnostic data in CI artifacts.
