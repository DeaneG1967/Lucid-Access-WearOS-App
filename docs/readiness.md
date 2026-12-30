# Release evidence worksheet

Record a candidate commit, build type, watch model, OS, locale, font scale and test date per run. Use anonymous run IDs. Keep account identifiers, vehicle names, locations, serials and raw diagnostics out of reports. Leave untested cells pending.

## Watch measurements

Start with the [physical watch procedure](watch-validation.md). Use the demo account for UI work. With Python 3 and adb on PATH, select one authorized test watch. Run the following from the repository root.

```sh
python -B -m unittest discover -s tools
python tools/watch_benchmark.py --duration 1800
```

Use `--serial` locally for multiple devices. The script takes two read-only samples. It never launches the app or resets statistics. Keep the watch unplugged with brightness, always-on display, radio, temperature and background activity comparable. Repeat each reference and candidate scenario three times. Compare medians and record the spread. Extend the interval if battery resolution hides changes.

| Build / run | Scenario | Seconds | Battery drop (points) | Device RX / TX bytes | App janky / total frames |
|---|---|---|---|---|---|
| | Idle baseline | | | | |
| | Foreground, same navigation sequence | | | | |
| | Background with Tile and complication | | | | |

Discard powered or interrupted runs. Frame counters require a continuous app process. Network totals include other apps, ADB traffic and potentially overlapping virtual interfaces. Missing, changed or reset counters can yield null. Null does not mean zero. Use separate runs for handoffs. Demo mode cannot measure real cloud traffic.

## Vehicle observations

Only the owner or authorized operator should perform a separate supervised check on a safely parked vehicle. Start with read-only observations. Keep physical controls available. Skip actions unless the operator can safely supervise the effect and restore the initial state. Never repeat a command to resolve an ambiguous result.

| Model | Initial observation | Single requested action | Independent physical observation and time | Watch result and time | Restored / verdict |
|---|---|---|---|---|---|
| Air | pending | | | | |
| Gravity | pending | | | | |

Repeat per supported feature. Compare battery, range, individual windows, doors, charging, climate and report age against the car. Distinguish accepted, confirmed, unconfirmed and failed outcomes. Record delayed effects. Stop on an unexpected effect, a duplicate action or confirmation inconsistent with the car. A simulated response cannot establish vehicle compatibility.

For each model observe Wi-Fi to LTE, LTE to Bluetooth through the phone, Bluetooth to Wi-Fi and offline to online. Record the actual active transport, outage duration, time to fresh data and whether controls recover. Check that stale data is identified and reconnect never replays a command. Use read-only observations for deliberate outages.

## Accessibility and independent review

- With TalkBack, traverse sign-in, vehicle selection, home, details, settings and cancellation in demo mode. Check switch state, focus return, direction and target of actions, unavailable controls and whether errors are announced. Repeat with larger text and round screens. Scroll rows to the center before judging clipping.
- Have fluent speakers check English, Spanish, French and German prompts, units, time labels, Tile and complication. Check names and service messages separately. Automated resource checks cover keys and placeholders only.
- A separate reviewer should compare the release manifest, storage and backup configuration, logging policy, session removal, lock requirement and privacy settings against the product disclosures. Observe demo surfaces before and after privacy changes, restart and sign-out. Record expected and observed behavior, reviewer, date, commit, unresolved items and sign-off decision.

## Synthetic previews

| Spanish | French | German |
|---|---|---|
| ![Spanish settings](screenshots/es-settings.png) | ![French settings](screenshots/fr-settings.png) | ![German settings](screenshots/de-settings.png) |
