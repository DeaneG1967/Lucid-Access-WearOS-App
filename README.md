# Lucid Access

Lucid Access is an unofficial WearOS Android watch companion app for Lucid's vehicles, allowing locking and unlocking of doors, opening and closing of frunk and trunk, honking the horn and flashing the headlights. It also shows the battery level and charging state, and controls charging, climate, seat heating and cooling, and windows. It works with the Lucid Air and the Lucid Gravity.

The app connects to the car through Lucid's cloud, so it works when both the car and the watch have access to the internet (WiFi or LTE) - the same mechanism as Lucid's phone app. It needs no phone app of its own.

> **Unofficial software, used at your own risk.** Lucid Access is not made, endorsed or supported by Lucid, and it comes with no warranty. Read the [Disclaimer](#disclaimer) before you use it.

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
- [Disclaimer](#disclaimer)
- [License](#license)

## Home screen

| Car awake | Plugged in and charging | Asking before unlocking | Car asleep |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="190" alt="Home screen with the car awake"> | <img src="docs/screenshots/home-charging.png" width="190" alt="Home screen while charging: 19 kW, 42 minutes left, green ring on the charging button"> | <img src="docs/screenshots/confirm-unlock.png" width="190" alt="Unlock Doors? with cancel and confirm buttons"> | <img src="docs/screenshots/home-asleep.png" width="190" alt="Home screen with the line Car asleep, tap to wake, and dimmed buttons"> |

Battery SOC percentage is displayed at the top of the home screen. The battery icon changes to yellow, white, or green for charge levels less than or equal to 20%, greater than 20% and less than 80%, and 80% or greater respectively. Tap the percentage (or the gear next to it) to open [Details and settings](#details-and-settings).

The area below the Battery SOC% shows the car's chosen nickname when the car isn't plugged in for charging. A status line ("Car asleep", a command in progress, an error) takes its place while there is one. When a door is open and the line has nothing else to say, it names the open doors in yellow, for example "Open: FL RR" for front left and rear right, in place of the nickname or the charging power. A sleeping car keeps its "Car asleep · tap to wake" line for as long as it sleeps, so its open doors are named on a line of their own above that one. The app can manage multiple Lucid vehicles on the same Lucid account - a small round button with two arrows appears to the left of that line; tap it to select a different vehicle.

If the car is plugged in, a lightning bolt indicator replaces the nickname, and charging power and remaining charging time are displayed. The charging power line turns blue for RangeXChange discharging, Silver for zero charging power (plugged in but not charging), and green for charging.

The middle row has the Frunk, Door Locks and Trunk buttons. Opening or closing the frunk or the trunk and unlocking the doors ask for user confirmation before sending their request to the cloud for safety. Locking the doors is sent at once. A confirmation's tick takes no tap for the first half second, so a double tap on a button cannot answer its own question, and a confirmation nobody answers closes after ten seconds or when the screen goes off. The Frunk and Trunk buttons show a yellow ring while that lid is open.

The bottom row has three buttons:

- **Charging** has a ring surround while the charge port door is open. The ring has the color of the charging power line: blue for RangeXChange discharging, green for charging, silver otherwise. It opens the [Charging](#charging) page.
- **Climate**, in the center, shows the cabin temperature and climate status. It opens the [Climate](#climate) page.
- **Lights and horn** opens a page with [Flash and Honk](#lights-and-horn).

There's also a tiny yellow polling status dot that appears briefly at the very bottom of the screen each time the app polls Lucid's Cloud API.

When the car is asleep the buttons are dimmed, because a sleeping car does not take commands. See [Sleeping cars](#sleeping-cars).

Swipe right, or press the watch's back button, to go back from a page. In a value picker the back button closes the picker only.

## Charging

<img src="docs/screenshots/charging.png" width="230" alt="Charging page">

- The ring around the edge is the battery level. The gold mark on it is the charge limit.
- The line under the percentage shows the charging state, power and time remaining.
- **LIMIT** sets the charge limit and **RATE** sets the AC charging current. Each opens a value picker: turn the crown or bezel, drag around the arc at the edge of the screen, or use the - and + buttons. Nothing is sent to the car until you press ✓, and the ✓ takes no tap for the first half second, so a double tap on the field sends nothing. A higher charging current than the car has now is asked about first ("Raise Rate to 32 A?"); a lower one is sent at once. When the car reports no rate, the picker opens at the lowest, and whatever you choose is asked about ("Set Rate to 10 A?"). When the car reports no limit, the field reads `--`, the picker opens at 80 %, and what you choose is asked about as well ("Set Limit to 80%?"): that 80 is not the car's limit.
- The button at the bottom depends on the cable. Plugged in, it is **Start Charging** or **Stop Charging** (stopping asks first). Unplugged, it opens or closes the charge port on cars with a powered port door.
- **Start Charging** counts as done when the car reports that it is connecting, authorizing or preparing. If the session then ends in a fault, or the cable comes out, within the next two minutes, the watch says so ("Starting Charge failed: Charger Fault") with the vibration for a failed command.

## Climate

| Climate | Seat heat |
| :---: | :---: |
| <img src="docs/screenshots/climate.png" width="230" alt="Climate page"> | <img src="docs/screenshots/seat-heat.png" width="230" alt="Seat heat page: steering wheel heater and the two front seats"> |

- The large number is the cabin temperature, with the outside temperature below it. Both are the car's own readings. A car that stops sending one (a dozing car sends a placeholder in its place) shows the last reading for a minute and then `--`, so an old temperature is not shown as the current one.
- In the pill on the left, the round button turns climate preconditioning on and off. The rest of the pill shows the target temperature and opens the value picker to change it. The pill is outlined green while climate is on.
- The other buttons are defrost, Max A/C, seat heat, seat cooling (on cars with cooled seats) and windows. Venting and closing the windows both ask first, and neither is sent while the window state is unknown.
- Turning Max A/C or defrost off leaves climate as it is, as in Lucid's app. Turn climate off with its own button.
- When the car's last report shows the battery at 5 % or less and the car is not charging, starting climate, Max A/C or defrost asks first ("Battery at 4%. Start anyway?"), and so does battery preconditioning on the Details page. Turning them off never asks. A car that is charging, or whose report carries no battery level, is not asked about. On the seat heat and seat cooling pages the first tap that turns a seat or the steering wheel on is asked about in the same way; "yes" holds for the rest of that visit to the page.
- While the car reports Keep Climate, stopping climate asks first, and the target temperature cannot be changed from the watch: the only mode that request can carry is preconditioning, which ends by itself.
- On the seat pages, tap a seat or the steering wheel to step through its levels. The app waits a moment after the last tap and then sends the result: one request for the seats and one for the steering wheel, whichever changed. The seat request carries only the seats you changed, so a seat somebody has set in the car in the meantime is left as it is. If the seats are set and the steering wheel request is then refused, the message names the steering wheel ("Steering Heat On failed"), and the seats stay as set. If both are accepted and the car then shows only one of them, "not confirmed by car" names the other one. Leaving the page before that drops the taps, which is the way to take back a tap that was not meant. If the controls freeze during that moment (a read of the car fails, another command is under way), the taps are not sent and the watch says so ("Setting Seats failed: Not sent in time").

## Lights and horn

<img src="docs/screenshots/flonk.png" width="230" alt="Flash and Honk buttons">

**Flash** flashes the headlights and **Honk** sounds the horn. Both are sent at once, without a confirmation step. After either has been sent, both buttons are dimmed for five seconds and neither can be sent again until then, so a sleeve brushing the page does not sound the horn several times in a row. Neither is sent to a car that is being driven.

## Details and settings

| Car details | Settings |
| :---: | :---: |
| <img src="docs/screenshots/details.png" width="230" alt="Details page: range, odometer, doors, windows"> | <img src="docs/screenshots/settings.png" width="230" alt="Settings: distance unit, Watch lock needed, Wake car on open"> |

Tap the battery percentage at the top of the home screen to open the Details page. It shows range, odometer, which doors are open, window state and the car's software version, and it has the battery preconditioning switch and a **Wake car** button. Scroll by touch or with the crown. Below that are the settings:

- **Battery preconditioning** is confirmed by the car like the other commands: the watch waits until the car reports that it is warming its battery (or has stopped), and says "not confirmed by car" if it never does.
- **Wake car** sends one wake request, whatever the car's last report says and also when the car's state cannot be read. The home screen offers "tap to wake" only for a car that reads as asleep or silent; this button is for the cases where that report is wrong or missing. It keeps to the same pauses as every other wake request (see "Sleeping cars"), shows "Waking car…" or the failure on the button itself, and the outcome is listed under Recent.

- **Temperature** (°F or °C) and **Distance** (miles or kilometres). Until you choose, they follow the watch's region.
- **Watch lock needed**. When on (the default), unlocking the doors, opening the frunk, trunk or charge port and venting the windows only work if the watch has a screen lock (PIN or pattern). A watch with a screen lock locks itself when it leaves your wrist. Locking and closing always work. The switch can always be turned on. It can be turned off on a watch that has had its screen lock ever since you signed in, or within ten minutes after you signed in with your password; otherwise the app says "Sign in again to turn this off". If the app has seen the watch without a screen lock since you signed in, a lock set later does not count, because it may be somebody else's: the app says "Watch lock is new. Sign in again." until you sign out and sign in again. The app looks for a missing lock while it is open, and each time the system redraws its tile or its complication (about every 30 minutes each, where you use them). To catch a lock that is taken off and replaced between two such looks, the app also keeps a key in the watch's Android Keystore, of a kind that Android destroys when the screen lock is switched off. The key is made when you sign in with your password on a watch that has a screen lock; a sign-in from an earlier version of the app has none until you sign out and in again. If the key is gone later, the lock counts as new. Changing the PIN, or going from a PIN to a pattern, should leave the key alone as long as the lock is never switched off in between. This key has not been tested on a real watch. Where it cannot be made or read, the app goes by what it has seen, as described above. If a watch destroys it for another reason, the app asks you to sign in again although the lock is yours. The app never asks for the PIN itself, so a person who holds your unlocked watch can use the app as you can. Keep a screen lock on the watch.
- **Wake car on open**. When on (the default), opening the app wakes a sleeping car, up to three attempts, and only during the first ten minutes after the app came to the screen. When off, or when the car did not wake, or after those ten minutes, the status line reads "Car asleep · tap to wake". A car at 5 % of battery or less that is not charging is not woken by opening the app, whatever this setting says: the line is there to tap.
- **Diagnostic log**. Off unless you switch it on. While it is on, the app records what it does and what the car reports in a file on the watch, for tracking a problem down (see "Diagnostic log" below). It asks nothing more of Lucid's cloud or of the car. While it is on, two more rows hand the log over without a cable: **Show log on Wi-Fi** and **Send log to phone**.
- **Sign Out**. Removes the sign-in from the watch and tells Lucid to end the session. It also switches the diagnostic log off and removes its file.

## Tile and watch face complication

Turn on [Privacy mode](docs/screenshots/privacy.png) in Settings to hide vehicle data on both
surfaces. This clears their saved summary, stops background reads and asks Wear OS to redraw
both surfaces. The previous display may remain until the system redraws it. The app itself
continues to show the selected vehicle. Privacy mode is off by default and stays as set across
sign-outs. Turn it off to resume updates.

| Tile | Tile while charging |
| :---: | :---: |
| <img src="docs/screenshots/tile.png" width="230" alt="Tile: Gravity GT, 72%, 309 mi, Locked, time of the reading"> | <img src="docs/screenshots/tile-charging.png" width="230" alt="Tile while charging: 84%, 360 mi, Charging, green ring"> |

- **Tile** ("Lucid battery"): battery level with a ring, range, charging state, lock state and the time of the reading. A locked car with a door, the frunk or the trunk open reads "Car open", not "Locked". Tap it to open the app. Add it from the watch's tile list.
- **Complication** ("Car battery"): battery level as a gauge or as text, for watch faces that take a ranged-value or short-text complication. Add it when you customize a watch face.

Both draw from the last car state the app has seen. When that is more than ten minutes old they ask Lucid's cloud for the car's latest report. The system redraws each of them about every 30 minutes, so with both in use that is at most about four requests an hour. For a car that has been silent for a while (parked and asleep, no cable in) a reading is kept for up to 30 minutes instead of ten, because its numbers do not change and each request costs battery. This never wakes the car, so a sleeping car shows the state it reported before it went to sleep, with the date when that was not today. Signing out clears what they show. When Lucid rejects the sign-in for good (it has expired, or was ended elsewhere), they stop asking and keep showing the last reading until you open the app, which then asks you to sign in again.

## Signing in and choosing a car

| Sign in | Choose a car |
| :---: | :---: |
| <img src="docs/screenshots/sign-in.png" width="230" alt="Sign-in screen: region buttons US, EU, SA, ME and the email field"> | <img src="docs/screenshots/vehicle-picker.png" width="230" alt="Choose Vehicle list with two cars"> |

1. Pick your region: **US** (United States), **EU** (Europe), **SA** (Saudi Arabia) or **ME** (Middle East).
2. Tap the email field and type your Lucid account email with the watch's keyboard.
3. Type your password the same way.

The sign-in screen says that the app is unofficial, comes with no warranty and is used at your own risk. The same notice stays at the bottom of the Details page. The full text is in the [Disclaimer](#disclaimer).

The app keeps you signed in and renews the sign-in by itself. If Lucid ends the session, the app returns to this screen with the message "Sign-in expired. Sign in again."

An account with more than one car shows the list on the right after signing in. To change cars later, tap the small round button with two arrows next to the car's nickname on the home screen. The newly chosen car's controls stay frozen for a moment, until its state has been read.

## How the app talks to the car

Everything goes through Lucid's cloud. The watch never talks to the car directly, so distance does not matter, but both need an internet connection.

### Reading the car's state

While the app is on screen it asks the cloud for the car's state:

| When | How often |
| --- | --- |
| Normally | every 3 seconds |
| For 10 seconds after a command that the car confirms, and while the car is being woken | every second |
| After Start Charging, until the car charges (at most 2 minutes) | every second |
| App still visible but not in front (a system dialog over it), or the screen dimmed or off | every 30 seconds |
| After Lucid's cloud says "too many requests" | every 15 seconds |
| After repeated failures | 3, 6, 12, 24, then 30 seconds apart |

It stops asking when the app is no longer on screen. The app has no ambient mode of its own, but on Wear OS 6 and later the watch's always-on display keeps the app visible on a dimmed screen for a while before it returns to the watch face, and the system may run the app only now and then during that time. A dimmed or covered app therefore shows "Reading car status…" with its controls dimmed, and no ages in Details: a screen that is not being refreshed must not pass for the state of the car now. When you look again the app reads the car at once. A request that gets no answer is given up after 10 seconds.

When a request fails, the app shows the error and freezes the controls until a new state arrives. When you come back to the app and the state it has is more than 15 seconds old, it shows "Reading car status…" and freezes the controls in the same way.

A car that has just woken can answer before it has read all of itself: its first reports may leave the frunk and the trunk as unknown. Until both are reported, the home screen holds the buttons that open the car (unlock, frunk, trunk) and the buttons to the other pages, and its status line reads "Reading car status…" to say so. The lock button still locks: locking needs neither of the two and can only make the car safer.

### Commands

After a command the app waits for the car itself to report the new state (for example, doors unlocked). Flash and Honk change no state that the car reports, so they count as done once Lucid's cloud accepts them. Until then the status line names the command and the other controls are frozen. If the car has not reported the new state after 45 seconds, the app shows "not confirmed by car". When the car confirms a Lock while a door, the frunk or the trunk is open, the status line names what is open ("Open: FL, Frunk") and the watch vibrates as for a failure: the car is locked, but not shut.

A command has 20 seconds from the tap to leave the watch. If the network is too slow for that, the command is given up and shown as "failed: Not sent in time". It is never sent later.

**A car that is being driven.** When the car reports a speed, a gear other than Park, or that it is switched on to drive without naming a gear, the watch shows "Car is in gear" and does not send: unlock, open frunk, open trunk, open charge port, vent or close windows, flash, honk, climate off and defrost off. Locking, closing the frunk or trunk, turning climate or defrost on, seats and charging settings still work. A car that has stopped reporting takes no command at all, whatever its last report says: it may have driven off since, or be on its way to sleep (see "Sleeping cars" below). This is the app's own rule. Whether the car itself refuses these commands while moving is not known to this project.

The watch vibrates when the car confirms a command, and with a different pattern when a command fails or the car never confirms it. A failed command's message stays on screen for about ten seconds. Only time with the screen on counts: a message that came up as you lowered your wrist is still there when you look again.

### Sleeping cars

A sleeping car does not take commands. With **Wake car on open** on, the app wakes the car when you open it, and tries up to three times. A watch dims after a few seconds, and bringing the screen back within a minute goes on with the same three: the ones already sent count. A look after more than a minute away starts another three, but only for ten minutes after the app came to the screen: an app left in front does not keep the car awake for hours. A car that is not plugged in sometimes answers a wake request with a few seconds of new reports that still say "asleep", and then goes silent again. That is not the car waking up: the status line stays on "Waking car…", the buttons stay held, the next request goes out when it is due, and the ones already sent count. The watch takes such a car for online only when its reports have kept coming for 20 seconds. (A car that is plugged in also reports "asleep" while it is online and charging. That one is believed at once.) After the three attempts, after the ten minutes, or with the setting off, the status line reads "Car asleep · tap to wake". A tap, another car, or leaving the app and opening it again start the ten minutes anew. Tapping it sends a wake request, and with the setting on the app may follow it with up to three more of its own. A car that is installing a software update is not woken automatically: the status line reads "Car updating · tap to wake". Neither is a car at 5 % of battery or less that is not charging: awake, a car draws on its drive battery, and looking at the watch to see how much is left should not use it up. For both, a tap on the line still sends one wake request. A car that reports no power state at all is not called asleep: the line reads "Status unknown · tap to wake", and the app tries to wake it like a sleeping car.

A car that is awake sends Lucid's cloud a report every few seconds. It stops before it goes to sleep, and when its own connection drops. Lucid's cloud goes on answering "OK" to a command for such a car, and the car never gets it: the watch showed the command as sent, waited, and said "not confirmed by car". So the watch does not go by the last report's word alone. When the newest report is more than 6 seconds old and no new one arrives, every button is held and the status line reads "No recent report · tap to wake" ("Car updating · tap to wake" when that report says the car was installing software). A tap sends one wake request, and the buttons come back as soon as the car reports again, by itself or woken. A command tapped in the first seconds of such a silence still goes out: nothing tells the watch that soon that the car has stopped listening.

**A lock or unlock the car never got is sent a second time, once.** These two requests name the state that is wanted, so a second one asks for nothing the first did not. The watch sends it when the car is awake and reporting, at least 6 seconds have passed since Lucid accepted the first, and the car still shows the old state (a car that got the request shows it within about four seconds). When the car went silent after a lock was tapped and is still silent at the end of the usual 45 seconds, the watch waits once more, up to 45 seconds, for it to come back. There is one second request and never a third. The watch waits 20 seconds from Lucid's answer to it, and says "not confirmed by car" as before when the car does not carry that one out either. The controls stay held until the second request has been answered, so that it cannot arrive after a newer command that asks for the opposite.

A lock is sent a second time up to two minutes after the tap, and not while a door, the frunk or the trunk is open: somebody is at the car then, and may have unlocked it since. An unlock has stricter terms, because it opens the car: only within 20 seconds of the tap, only if the app has stayed in front on a lit screen ever since, and only if everything a tap is checked for still holds (the car is not being driven, its frunk and trunk are known, the watch's screen lock is trusted). The time limit, the screen and the drive check are asked once more at the moment the request leaves the watch, which can be seconds later on a slow connection. So an unlock that was tapped just as the car went silent for a minute is not sent again: by the time the car is back the watch cannot know that anyone is still looking, and the car may have been opened with the key and locked again in between. That unlock ends as "not confirmed by car", and a second tap sends it. Nothing else is sent twice: the frunk, the trunk, the charge port and the windows move, and what a second request does to one that is moving is not known. No wake request is sent for any of this: a car that reads as asleep gets no second request, because a command to such a car takes a wake request with it.

While a command waits for the car the watch keeps its screen on, so that the wait runs to its end and you get the vibration that says how it went. Left alone the watch would dim after a few seconds and stop the app soon after, and a lock that the car never got could not be sent again. The screen goes back to its usual timeout as soon as the car has answered or the wait is over. Because a lit screen does not mean that you are looking during such a wait, the app wakes no car by itself while it lasts; **Wake car** on the Details page still sends one. A watch whose clock is wrong is not locked out by this: reports that the watch sees arriving count, whatever the clocks say.

When the silence has lasted a minute, the app also wakes the car by itself, like a sleeping car and with the same limits: the status line reads "Waking car…" meanwhile, and "No recent report · tap to wake" when the car did not answer or **Wake car on open** is off. Such a car is on its way to sleep, and would be woken on open a few minutes later in any case. Before a minute is up its silence may be a connection that comes back by itself, and only a tap wakes it. The app also watches for ten seconds that no new report arrives before it sends this wake request, so that a watch whose clock runs ahead does not wake a car that is reporting. A car whose last report says it was being driven is woken by the app itself only after five minutes: on the road without a signal a wake request does not reach it either, and Lucid's cloud can hold "in gear" for hours after the signal was lost on the way into a garage. When the old report says that the car was installing a software update, the app sends no wake request by itself; the line can still be tapped.

The app sends one car at most one wake request in 30 seconds, whether it comes from opening the app, a tap or a command. The 30 seconds are real time: a watch that dims while you wait does not stretch them, and when you bring the screen back after them the next request goes out, or the line is there to tap. A request that fails (no network, a server error) is sent again once after five seconds. If that fails too, the next one waits 30 seconds, and the status line goes back to "Car asleep · tap to wake" meanwhile. A request that Lucid turns down outright ("Not permitted", "Vehicle not found", "Not supported by cloud") is not repeated unless you tap.

When Lucid's cloud refuses a wake request because too many requests were made, the app sends no wake request at all for a minute: not by itself, not when you look away and back, not with a command, and not when you tap the line. A tap during that minute shows "Wake failed: Rate limited, retrying" again. The app keeps this pause for as long as it stays in the watch's memory, so closing the app and opening it again does not shorten it. Lucid counts requests for the whole account, the phone app's included. When Lucid's answer says how long to wait (a `Retry-After` header, or gRPC's `grpc-retry-pushback-ms`), the request that was refused waits that long instead of the app's own pause if it is longer, but never more than five minutes. Only that request: Lucid limits its requests separately (the vehicle list at about five a minute, the car's state not at one a second), so a long wait named with a refused vehicle list or wake request does not stop the reads of the car's state, which would freeze the controls for as long. Those slow down for the usual minute.

### If the car does not wake

The watch can only ask Lucid's cloud to wake the car, and the cloud has to reach the car over the car's own mobile or Wi-Fi connection. The app has no command that switches that connection off, puts the car into a transport or service mode, or removes a key. As far as this project knows, a request for the car's state is answered from the copy the cloud holds and does not wake the car. When a wake request does not get through:

- Wait a minute, then tap the line once. More taps do not help: the app holds them back, and requests that do go out count against Lucid's limit for the account.
- If the home screen offers no "tap to wake" (the car reads as awake, or its state cannot be read), use **Wake car** on the Details page.
- Try Lucid's phone app. If it cannot wake the car either, the car is out of coverage or its connection is stuck, and no app reaches it until the car reports again.
- The key fob and the key card do not go through Lucid's cloud, and neither does the phone as a key where the car has it. Keep one of them with you. The watch is not a key.
- Some owners report a car on home Wi-Fi that stopped answering wake requests until Wi-Fi was switched off and on again in the car. This project has not tested that.
- A car with an empty drive battery cannot be woken by any app. Lucid's owner's manual for the Gravity says that the car must not remain at a 0 % state of charge for more than 24 hours. For a car that does not answer its keys either, see the owner's manual or call Lucid's roadside assistance.

## Security

- The sign-in tokens are stored encrypted with a key kept in the watch's Android Keystore, and the app's data is excluded from backups and device transfer.
- Release builds omit debug and info logs. Even in debug builds the transport logs method names, byte counts, status and timing without dumping request bodies, response bodies or server error text.
- Your password is sent only to Lucid's sign-in service and is not stored.
- Commands that open the car need a screen lock on the watch, unless you turn that off (see **Watch lock needed** above). The screen lock of the watch is what stops someone else from using the app.
- All traffic uses HTTPS to Lucid's servers. The app has no server of its own and sends nothing anywhere else.
- This is an unofficial app that uses Lucid's private API. It can stop working when Lucid changes that API.

### If the watch is lost or stolen

The watch keeps a Lucid session that can control the car until that session is ended.

- With **Watch lock needed** on, the app sends nothing that unlocks or opens the car unless the watch has a screen lock, and a watch with a screen lock asks for its PIN once it is off your wrist. Without a screen lock, or with the switch off, whoever holds the watch can use everything in the app. With the switch on, a screen lock that somebody else puts on the watch afterwards does not count as yours: the app then wants a new sign-in with your password before it unlocks or opens the car. How it notices, and where it may not, is described under **Watch lock needed** above.
- If you still have the watch, sign out in the app (Details, **Sign Out**). That removes the session from the watch and asks Lucid to end it.
- If you do not have it, change your Lucid account password and contact Lucid. This project cannot confirm whether, or how quickly, Lucid ends sessions that already exist when the password changes.

## Installing

The app needs a Wear OS watch running Android 8.0 (API 26) or newer.

To install a build you made yourself, turn on developer options and ADB debugging on the watch and connect to it with `adb`.

For daily use, install a signed release build (see **Building** for the signing key):

```
adb install app/build/outputs/apk/release/LucidAccess-release.apk
```

A debug build is quicker to make and is meant for development only:

```
adb install app/build/outputs/apk/debug/LucidAccess-debug.apk
```

The debug build writes the commands you send, changes in the car's state and the name, size and timing of each request to the system log of the watch, where anyone with ADB access to the watch can read them, and it can be inspected with a debugger. The release build writes none of that: it logs warnings only, which name the kind of request that failed and its status code, never the car's state, your account or its tokens. It writes more only while you have switched the **Diagnostic log** on (see "Diagnostic log"), and never your account or its tokens. The two are signed with different keys, so uninstall one before you install the other.

Turn ADB debugging off again when you are done.

## Validation and polling

[Watch validation checklist](docs/watch-validation.md) · [Multi-car charging](docs/screenshots/multi-charging.png)

Tap Polling in Settings to cycle between Balanced (3 seconds), Saver (10 seconds) and Responsive
(2 seconds). Command checks, ambient polling and cooldowns take precedence. Details shows up to
five recent outcomes for the selected car. Changing cars or signing out clears that history.
Accepted means the cloud acknowledged a command such as honking. Unconfirmed means the car did
not report the expected result before the deadline. Unknown window readings cannot confirm closure.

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

### Diagnostic log

When something goes wrong that the screen does not explain (the car woke and a button did nothing, a command was "not confirmed"), switch on **Diagnostic log** on the Details page, and do again what went wrong. The log is off as the app is installed, and stays as you set it until you sign out.

While it is on, the app writes one line for each thing it does and each change it sees:

- each request to Lucid's cloud by name, with how long it took and the status that came back,
- the regular read of the car's state, counted: it goes out every second or so while the app is on the screen, so a run of reads that went well is one line, with how many there were, how long the answers took and how old the car's newest report was (`since 16:27:45.142: 9× ← GetVehicleState OK 194–240ms; 9× poll completed, report age 27–35s`). A car that is listening keeps that age at a few seconds; one that has stopped shows it growing. A read that fails, or that the app gives up, is a line of its own,
- what the car reports when that changes: power state, lock, frunk, trunk, charge port, doors, gear, charging state, which parts the report carried, how old it is and whether new ones keep arriving,
- what the screen shows and holds: the page, the message on the status line, why the controls are frozen,
- each command from the tap to the car's confirmation, and each tap that was ignored, with the reason,
- each wake request that was sent, held back or refused, and why none was sent when none was.

It does not write the sign-in (no token, no password, no e-mail address), the VIN, the car's id or name, or where the car is. The log only records: the app sends the same requests with it on as with it off.

#### Getting the log off the watch

Two rows under the switch do it without a cable or ADB. They are there while the log is on.

- **Show log on Wi-Fi** opens the whole log as a page of plain text on the watch's own Wi-Fi address. The watch shows the address in two parts, for example `192.168.1.23:8080` and `/k7q2`: type them one after the other (`192.168.1.23:8080/k7q2`) into a browser on a phone or a computer on the same Wi-Fi. From there the page can be read, copied or saved. The watch's screen stays on while the page is open. The page closes when you tap the cross, and by itself after two minutes.
- **Send log to phone** asks the paired phone to open an e-mail draft with the most recent lines of the log in it (about 16,000 characters; the first line says how many lines were left out). Nothing is sent until you send the draft. It needs an Android phone with a mail app; the row says so when the phone does not take it.

What the page is, and is not: it answers one address only, the one on the watch, whose last part is made up anew each time; every other address gets "not found", and after 20 of those the page closes. It can only be read, it serves nothing but the log, and the log holds none of what is listed above as left out. Anyone on the same Wi-Fi who has the address can read it for those two minutes, so open it on a network you trust. For this the app asks Android for two more permissions, `ACCESS_NETWORK_STATE` and `CHANGE_NETWORK_STATE`: to bring the watch's Wi-Fi up while the page is open, and to learn the watch's address on it. Neither row asks anything of Lucid's cloud or of the car.

With ADB the lines can be had in two more places. The first is the watch's system log, under the tags `LucidVM`, `LucidRepo`, `LucidGrpc` and `LucidLog`:

```
adb logcat -d -s LucidVM LucidRepo LucidGrpc LucidLog
```

The second is a file in the app's own folder on the watch's shared storage, which is still there after the watch has restarted:

```
adb pull /sdcard/Android/data/com.droid.wearoslucidwatch/files/diagnostic-log.txt
adb pull /sdcard/Android/data/com.droid.wearoslucidwatch/files/diagnostic-log.1.txt
```

The file is kept to about half a megabyte. When it is full it becomes `diagnostic-log.1.txt`, in place of the one before, and a new one is started, so the two hold the most recent activity. Switching the log off keeps both files; signing out removes them. Both need ADB debugging on the watch: turn it off again when you have the file.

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
| `theme/` | Colors and type |
| `util/` | Logging that leaves car data out of release builds, the diagnostic log that the wearer can switch on and the two ways to hand it over (a page on Wi-Fi, a mail draft on the phone), and unit defaults by region |

`MainActivity.kt` starts and stops polling with the screen, and `LucidServices.kt` builds the objects that the app, the tile and the complication share.

The message field numbers follow the publicly documented Lucid API in [nshp/python-lucidmotors](https://github.com/nshp/python-lucidmotors).

## Redrawing the pictures

The app pictures in `docs/screenshots/` come from a test that draws the real screens with a made-up car on a 450 x 450 round display. It is skipped unless `LUCID_SCREENSHOT_DIR` is set:

```
LUCID_SCREENSHOT_DIR=$PWD/docs/screenshots ./gradlew testDebugUnitTest --rerun --tests '*ReadmeScreenshots*'
```

The two tile pictures were drawn once with the Wear tiles renderer library and are not produced by that test. None of the pictures is a photo of a watch, so colors, fonts and spacing can differ slightly on a real one.

An earlier picture of the home screen while charging:

<img width="480" height="480" alt="Charging watchface" src="https://github.com/user-attachments/assets/40b2ade0-99f6-48df-b12b-b1c6a251c490" />

## Disclaimer

Lucid Access is an independent, unofficial, open-source project.

**Not affiliated with Lucid.** This project is not affiliated with, authorized, endorsed, sponsored or supported by Lucid Group, Inc., Lucid Motors or any of their affiliates. "Lucid", "Lucid Air", "Lucid Gravity" and related names and logos are trademarks of their owners. They are used here only to say which cars the app works with.

**Unofficial interface.** The app talks to Lucid's cloud through an interface that Lucid has not published or approved for use by others. Lucid can change or block it at any time, and using it may be against the terms of your Lucid account. Checking that is your responsibility, and so is any consequence for your account, your vehicle, its warranty or its connected services.

**No warranty.** The software is provided "as is" and "as available", without warranty of any kind, express or implied. That includes warranties of merchantability, fitness for a particular purpose, accuracy, reliability and non-infringement. Nobody promises that it works, that it keeps working, or that it shows the true state of your car.

**No liability.** To the fullest extent the law allows, the authors, maintainers and contributors are not liable for any claim, loss, damage, cost or expense arising from or connected with the software, its use, or the inability to use it. This applies whether the loss is direct, indirect, incidental, special, consequential or punitive, and whether the claim is based on contract, tort (including negligence), product liability or any other legal theory. It includes, without limitation:

- a vehicle that is unlocked, opened, woken or left that way, whether by mistake, by a fault in the software or by someone else using your watch
- theft of a vehicle or of anything in it
- damage to a vehicle, its battery or other property, and injury to people or animals, including from a frunk, trunk or window that moves, from climate control and from charging commands
- battery drain, and charging that did not start, stopped or was limited
- credentials or data that are lost, exposed or misused, and a Lucid account that is restricted or closed
- any cost, fine, lost time or lost use

**Your responsibility.** You use the software at your own risk, and you are responsible for every command sent from your watch and your account. Commands can fail, arrive late, or be carried out without the app showing it, and the state the app shows can be out of date. Check the car yourself. Do not rely on the app as your only key, to secure the car, or for anything that affects safety. Make sure nobody and nothing is in the way before you open or close a lid or a window from a distance. Do not use the app while driving. Keep the official app and your key available.

**Your watch and account.** You are responsible for keeping your watch, its screen lock and your Lucid account secure. Anyone who can use your unlocked watch can control your car.

**No support.** Nobody owes you support, maintenance, updates or fixes. Features can change or be removed without notice.

**Acceptance.** By building, installing or using the software you accept these terms. If you do not accept them, or if the law where you live does not allow them to apply to you, do not use the software.

This disclaimer adds to the [MIT License](LICENSE) and does not replace or limit it. If any part of it cannot be enforced, the rest still applies. Nothing in it excludes liability that the law does not allow to be excluded.

## License

MIT. See [LICENSE](LICENSE). The license's own warranty and liability terms apply to the software and to everything in this repository.

## Release validation

The watch follows the system locale with English, Spanish, French and German resources.
See the [release worksheet](docs/readiness.md) for small-screen previews, read-only watch measurements, vehicle observations and reviewer sign-off.
