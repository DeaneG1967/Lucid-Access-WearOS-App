# Lucid Access

Lucid Access is an unofficial WearOS Android watch companion app for Lucid's vehicles, allowing locking and unlocking of doors, opening and closing of frunk and trunk, honking the horn and flashing the headlights. It also shows the battery level and charging state, and controls charging, climate, seat heating and cooling, and windows. It works with the Lucid Air and the Lucid Gravity.

The app connects to the car through Lucid's cloud, so it works when both the car and the watch have access to the internet (WiFi or LTE) - the same mechanism as Lucid's phone app. It needs no phone app of its own.

| Home | Charging | Climate | Details |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="190" alt="Home screen: battery level, car name, frunk, lock, trunk, charging, climate and horn buttons"> | <img src="docs/screenshots/charging.png" width="190" alt="Charging page: battery level, charge limit, charge rate and Stop Charging"> | <img src="docs/screenshots/climate.png" width="190" alt="Climate page: cabin and outside temperature, climate power, defrost, seat heat and windows"> | <img src="docs/screenshots/details.png" width="190" alt="Details page: range, odometer and doors"> |

The pictures on this page are drawn from the app's own screens with a made-up car. See [Redrawing the pictures](#redrawing-the-pictures).

## Contents

- [Home screen](#home-screen)
- [Charging](#charging)
- [Climate](#climate)
- [Lights and horn](#lights-and-horn)
- [Details and settings](#details-and-settings)
- [Tile and watch face complication](#tile-and-watch-face-complication)
- [Signing in and choosing a car](#signing-in-and-choosing-a-car)
- [How the app talks to the car](#how-the-app-talks-to-the-car)
- [Security](#security)
- [Installing](#installing)
- [Building](#building)
- [Project layout](#project-layout)
- [Redrawing the pictures](#redrawing-the-pictures)

## Home screen

| Car awake | Plugged in and charging | Asking before unlocking | Car asleep |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="190" alt="Home screen with the car awake"> | <img src="docs/screenshots/home-charging.png" width="190" alt="Home screen while charging: 19 kW, 42 minutes left, green ring on the charging button"> | <img src="docs/screenshots/confirm-unlock.png" width="190" alt="Unlock Doors? with cancel and confirm buttons"> | <img src="docs/screenshots/home-asleep.png" width="190" alt="Home screen with the line Car asleep, tap to wake, and dimmed buttons"> |

Battery SOC percentage is displayed at the top of the watchface. The battery icon changes to yellow, white, or green for charge levels less than or equal to 20%, greater than 20% and less than 80%, and 80% or greater respectively. Tap the percentage (or the gear next to it) to open [Details and settings](#details-and-settings).

The area below the Battery SOC% shows the car's chosen nickname when the car isn't plugged in for charging. The app can manage multiple Lucid vehicles on the same Lucid account - tap the vehicle nickname text to select a different vehicle.

If the car is plugged in, a lightning bolt indicator replaces the nickname, and charging power and remaining charging time are displayed. The charging power line turns blue for RangeXChange discharging, Silver for zero charging power (plugged in but not charging), and green for charging.

The middle row has the Frunk, Door Locks and Trunk buttons. They ask for user confirmation before sending their request to the cloud for safety. The Frunk and Trunk buttons show a yellow ring while that lid is open.

The bottom row has three buttons:

- **Charging** has a ring surround if the car is plugged in, color coded for charging speed. It opens the [Charging](#charging) page.
- **Climate**, in the center, shows the cabin temperature and climate status. It opens the [Climate](#climate) page.
- **Lights and horn** opens a page with [Flash and Honk](#lights-and-horn).

There's also a tiny yellow polling status dot that appears briefly at the very bottom of the screen each time the app polls Lucid's Cloud API.

When the car is asleep the buttons are dimmed, because a sleeping car does not take commands. See [Sleeping cars](#sleeping-cars).

Swipe right, or press the watch's back button, to go back from any page.

## Charging

<img src="docs/screenshots/charging.png" width="230" alt="Charging page">

- The ring around the edge is the battery level. The gold mark on it is the charge limit.
- The line under the percentage shows the charging state, power and time remaining.
- **LIMIT** sets the charge limit and **RATE** sets the AC charging current. Each opens a value picker: turn the crown or bezel, drag around the arc at the edge of the screen, or use the - and + buttons. Nothing is sent to the car until you press ✓.
- The button at the bottom depends on the cable. Plugged in, it is **Start Charging** or **Stop Charging** (stopping asks first). Unplugged, it opens or closes the charge port on cars with a powered port door.

## Climate

| Climate | Seat heat |
| :---: | :---: |
| <img src="docs/screenshots/climate.png" width="230" alt="Climate page"> | <img src="docs/screenshots/seat-heat.png" width="230" alt="Seat heat page: steering wheel heater and the two front seats"> |

- The large number is the cabin temperature, with the outside temperature below it.
- In the pill on the left, the round button turns climate preconditioning on and off. The rest of the pill shows the target temperature and opens the value picker to change it. The pill is outlined green while climate is on.
- The other buttons are defrost, Max A/C, seat heat, seat cooling (on cars with cooled seats) and windows. Venting the windows asks first. Closing them does not.
- On the seat pages, tap a seat or the steering wheel to step through its levels. The app waits a moment after the last tap and then sends the result as one request.

## Lights and horn

<img src="docs/screenshots/flonk.png" width="230" alt="Flash and Honk buttons">

**Flash** flashes the headlights and **Honk** sounds the horn. Both are sent at once, without a confirmation step.

## Details and settings

| Car details | Settings |
| :---: | :---: |
| <img src="docs/screenshots/details.png" width="230" alt="Details page: range, odometer, doors, windows"> | <img src="docs/screenshots/settings.png" width="230" alt="Settings: distance unit, Watch lock needed, Wake car on open"> |

Tap the battery percentage at the top of the home screen to open the Details page. It shows range, odometer, which doors are open, window state and the car's software version, and it has the battery preconditioning switch. Scroll by touch or with the crown. Below that are the settings:

- **Temperature** (°F or °C) and **Distance** (miles or kilometres). Until you choose, they follow the watch's region.
- **Watch lock needed**. When on (the default), unlocking the doors, opening the frunk, trunk or charge port and venting the windows only work if the watch has a screen lock (PIN or pattern). A watch with a screen lock locks itself when it leaves your wrist. Locking and closing always work.
- **Wake car on open**. When on (the default), opening the app wakes a sleeping car, up to three attempts. When off, or when the car did not wake, the status line reads "Car asleep · tap to wake".
- **Sign Out**. Removes the sign-in from the watch and tells Lucid to end the session.

## Tile and watch face complication

| Tile | Tile while charging |
| :---: | :---: |
| <img src="docs/screenshots/tile.png" width="230" alt="Tile: Gravity GT, 72%, 309 mi, Locked, time of the reading"> | <img src="docs/screenshots/tile-charging.png" width="230" alt="Tile while charging: 84%, 360 mi, Charging, green ring"> |

- **Tile** ("Lucid battery"): battery level with a ring, range, charging state, lock state and the time of the reading. Tap it to open the app. Add it from the watch's tile list.
- **Complication** ("Car battery"): battery level as a gauge or as text, for watch faces that take a ranged-value or short-text complication. Add it when you customize a watch face.

Both draw from the last car state the app has seen. When that is more than ten minutes old they ask Lucid's cloud for the car's latest report, at most about every 30 minutes. This never wakes the car, so a sleeping car shows the state it reported before it went to sleep. Signing out clears what they show.

## Signing in and choosing a car

| Sign in | Choose a car |
| :---: | :---: |
| <img src="docs/screenshots/sign-in.png" width="230" alt="Sign-in screen: region buttons US, EU, SA, ME and the email field"> | <img src="docs/screenshots/vehicle-picker.png" width="230" alt="Choose Vehicle list with two cars"> |

1. Pick your region: **US** (United States), **EU** (Europe), **SA** (Saudi Arabia) or **ME** (Middle East).
2. Tap the email field and type your Lucid account email with the watch's keyboard.
3. Type your password the same way.

The app keeps you signed in and renews the sign-in by itself. If Lucid ends the session, the app returns to this screen with the message "Sign-in expired. Sign in again."

An account with more than one car shows the list on the right after signing in. To change cars later, tap the car's nickname on the home screen.

## How the app talks to the car

Everything goes through Lucid's cloud. The watch never talks to the car directly, so distance does not matter, but both need an internet connection.

### Reading the car's state

While the app is on screen it asks the cloud for the car's state:

| When | How often |
| --- | --- |
| Normally | every 3 seconds |
| For 10 seconds after a command | every second |
| Watch in ambient (dimmed) mode | every 30 seconds |
| After Lucid's cloud says "too many requests" | every 15 seconds |
| After repeated failures | 3, 6, 12, 24, then 30 seconds apart |

It stops asking when the app is not on screen. A request that gets no answer is given up after 10 seconds.

If no fresh state has arrived for 15 seconds, the app shows "Reading car status…" and freezes the controls until a new state arrives.

### Commands

After a command the app waits for the car itself to report the new state (for example, doors unlocked). Until then the status line names the command and the other controls are frozen. If the car has not reported the new state after 45 seconds, the app shows "not confirmed by car".

The watch vibrates when the car confirms a command, and with a different pattern when a command fails or the car never confirms it. A failed command's message stays on screen for about ten seconds.

### Sleeping cars

A sleeping car does not take commands. With **Wake car on open** on, the app wakes the car when you open it, and tries up to three times. After that, or with the setting off, the status line reads "Car asleep · tap to wake", and tapping it sends one more wake request.

## Security

- The sign-in tokens are stored encrypted with a key kept in the watch's Android Keystore, and the app's data is excluded from backups and device transfer.
- Release builds do not write vehicle data, account details or network payloads to the system log.
- Your password is sent only to Lucid's sign-in service and is not stored.
- Commands that open the car need a screen lock on the watch (see **Watch lock needed** above).
- All traffic uses HTTPS to Lucid's servers. The app has no server of its own and sends nothing anywhere else.
- This is an unofficial app that uses Lucid's private API. It can stop working when Lucid changes that API.

## Installing

The app needs a Wear OS watch running Android 8.0 (API 26) or newer.

To install a build you made yourself, turn on developer options and ADB debugging on the watch, connect to it with `adb`, then:

```
adb install app/build/outputs/apk/debug/LucidAccess-debug.apk
```

## Building

Requires JDK 21 and Android SDK Platform 37.1 for compilation. The app still targets API 36 and supports API 26 and up. The Android SDK location goes in `local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

```
./gradlew testDebugUnitTest   # unit and Robolectric tests
./gradlew lintDebug lintRelease  # Android lint for both build types
./gradlew assembleDebug       # debug APK, signed with the debug key
./gradlew assembleRelease     # release APK
```

A release build is signed when `app/keystore/release.jks` exists and `KEYSTORE_PASSWORD` and `KEY_PASSWORD` are set in the environment (`KEY_ALIAS` is optional and defaults to `releaseKey`). Without them the release APK is left unsigned.

Every pull request and every push to `main` runs the tests, debug and release lint, and both APK builds (`.github/workflows/ci.yml`).

The tests need no car and no account. Three tests under `tools/` are probes of Lucid's live API. They are skipped unless `LUCID_PROBE_EMAIL` and `LUCID_PROBE_PASSWORD` are set, they only read, and they never send a command or wake a car.

## Project layout

All code is under `app/src/main/java/com/droid/lucidgravitywatch/`.

| Folder | What is in it |
| --- | --- |
| `ui/` | The screens (Jetpack Compose): home, drill-down pages, details and settings |
| `viewmodel/` | Screen state, the polling loop, command handling and wake logic |
| `repository/` | Calls to Lucid's cloud, sign-in renewal and the session |
| `network/` | gRPC over HTTP/2 with OkHttp |
| `protocol/` | Encoding and decoding of Lucid's messages |
| `storage/` | Encrypted session storage and settings |
| `summary/` | The small car summary kept for the tile and the complication |
| `tile/`, `complication/` | The tile and the watch face complication |
| `model/` | The car's state and its enums |

The message field numbers follow the publicly documented Lucid API in [nshp/python-lucidmotors](https://github.com/nshp/python-lucidmotors).

## Redrawing the pictures

The app pictures in `docs/screenshots/` come from a test that draws the real screens with a made-up car on a 450 x 450 round display. It is skipped unless `LUCID_SCREENSHOT_DIR` is set:

```
LUCID_SCREENSHOT_DIR=$PWD/docs/screenshots ./gradlew testDebugUnitTest --rerun --tests '*ReadmeScreenshots*'
```

The two tile pictures were drawn once with the Wear tiles renderer library and are not produced by that test. None of the pictures is a photo of a watch, so colors, fonts and spacing can differ slightly on a real one.

An earlier picture of the home screen while charging:

<img width="480" height="480" alt="Charging watchface" src="https://github.com/user-attachments/assets/40b2ade0-99f6-48df-b12b-b1c6a251c490" />

## License

MIT. See [LICENSE](LICENSE).

Lucid Access is not affiliated with or endorsed by Lucid Motors.
