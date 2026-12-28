Lucid Access is an unofficial WearOS Android watch companion app for Lucid's vehicles, allowing locking and unlocking of doors, opening and closing of frunk and trunk, honking the horn and flashing the headlights.

Battery SOC percentage is displayed at the top of the watchface. The battery icon changes to yellow, white, or green for charge levels less than or equal to 20%, greater than 20% and less than 80%, and 80% or greater respectively.

The area below the Battery SOC% shows the car's chosen nickname when the car isn't plugged in for charging  The app can manage multiple Lucid vehicles on the same Lucid account - tap the vehicle nickname text to select a different vehicle.

If the car is plugged in, a lightning bolt indicator replaces the nickname, and charging power and remaining charging time are displayed. The charging power line turns blue for RangeXChange discharging, Silver for zero charging power (plugged in but not charging), and green for charging.

The Charging button at the bottom has a ring surround if the car is plugged in, color coded for charging speed. When pressed, the Charging button takes the user to other screens where charge level and charging speed can be set, and charging can be stopped.

The Climate button at the bottom center shows climate status and when pressed, takes the user to Climate screens that control climate preconditioning, seat heating/cooling, and windows.

There's also a tiny yellow polling status dot that appears briefly at the very bottom of the screen each time the app polls Lucid's Cloud API. The app connects to the car through Lucid's cloud, so it works when both the car and the watch have access to the internet (WiFi or LTE) - the same mechanism as Lucid's phone app.

The Frunk, Door Locks, and Trunk buttons ask for user confirmation before sending their request to the cloud for safety.

## Details and settings

Tap the battery percentage at the top to open the Details page. It shows range, odometer, which doors are open, window state and the car's software version, and it has the battery preconditioning switch. Below that are the settings:

- **Temperature** (°F or °C) and **Distance** (miles or kilometres). Until you choose, they follow the watch's region.
- **Watch lock needed**. When on (the default), unlocking the doors, opening the frunk, trunk or charge port and venting the windows only work if the watch has a screen lock (PIN or pattern). A watch with a screen lock locks itself when it leaves your wrist. Locking and closing always work.
- **Wake car on open**. When on (the default), opening the app wakes a sleeping car, up to three attempts. When off, or when the car did not wake, the status line reads "Car asleep · tap to wake".
- **Sign Out**. Removes the sign-in from the watch and tells Lucid to end the session.

## Tile and watch face complication

- **Tile** ("Lucid battery"): battery level with a ring, range, charging state, lock state and the time of the reading. Tap it to open the app.
- **Complication** ("Car battery"): battery level as a gauge or as text, for watch faces that take a ranged-value or short-text complication.

Both draw from the last car state the app has seen. When that is more than ten minutes old they ask Lucid's cloud for the car's latest report, at most about every 30 minutes. This never wakes the car, so a sleeping car shows the state it reported before it went to sleep.

## Feedback

The watch vibrates when the car confirms a command, and with a different pattern when a command fails or the car never confirms it. A failed command's message stays on screen for about ten seconds.

## Security

- The sign-in tokens are stored encrypted with a key kept in the watch's Android Keystore, and the app's data is excluded from backups and device transfer.
- Release builds do not write vehicle data, account details or network payloads to the system log.
- Your password is sent only to Lucid's sign-in service and is not stored.
- This is an unofficial app that uses Lucid's private API. It can stop working when Lucid changes that API.

## Building

Requires JDK 21. The Android SDK location goes in `local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

```
./gradlew testDebugUnitTest   # unit and Robolectric tests
./gradlew assembleDebug       # debug APK, signed with the debug key
./gradlew assembleRelease     # release APK
```

A release build is signed when `app/keystore/release.jks` exists and `KEYSTORE_PASSWORD` and `KEY_PASSWORD` are set in the environment (`KEY_ALIAS` is optional and defaults to `releaseKey`). Without them the release APK is left unsigned.

<img width="480" height="480" alt="Charging watchface" src="https://github.com/user-attachments/assets/40b2ade0-99f6-48df-b12b-b1c6a251c490" />



