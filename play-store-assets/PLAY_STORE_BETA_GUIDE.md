# Google Play Store Beta Release Guide — Lucid Cars (Wear OS)

## 1. Release Bundle & Signing Files
- **Signed Release Android App Bundle (`.aab`)**:
  `/storage/emulated/10/Documents/LucidGravityWatch/LucidCars-release.aab` (also copied to `/storage/emulated/10/Documents/LucidCars-release.aab`)
- **Signed Release APK (`.apk`)**:
  `/storage/emulated/10/Documents/LucidGravityWatch/Lucid Cars.apk` (also copied to `/storage/emulated/10/Documents/Lucid Cars.apk`)
- **Application ID**: `com.droid.wearoslucidwatch`
- **Version**: `1.0.20` (`versionCode = 21`)

---

## 2. Store Listing Graphics (in `play-store-assets/`)
- **Hi-Res App Icon (`512 × 512 px` PNG)**: `play-store-assets/app-icon-512x512.png`
- **Feature Graphic (`1024 × 500 px` 24-bit PNG, no alpha)**: `play-store-assets/feature-graphic-1024x500.png`
- **Wear OS 1:1 Screenshots (`454 × 454 px` 24-bit PNG, frameless)**:
  1. `play-store-assets/wear-screenshot-1-dashboard-454x454.png` (Dashboard & Controls)
  2. `play-store-assets/wear-screenshot-2-charging-454x454.png` (Active Charging Power in kW)
  3. `play-store-assets/wear-screenshot-3-confirm-454x454.png` (Intentional Press Confirmation Pop-up)

---

## 3. Store Listing Copy (Ready to Paste)
- **App Name**: `Lucid Cars` *(Note: For Closed/Open Beta review under Google Play's third-party companion policy, if prompted by Google Play reviewers, use `Watch for Lucid (Unofficial)`)*
- **Short Description (73 / 80 chars)**:
  `Standalone Wear OS watch control & live battery telemetry for Lucid cars.`
- **Full Description**:
  ```
  Control and monitor your Lucid vehicle directly from your wrist on Wear OS.

  Key Features:
  • Live Battery State of Charge (%) and active charging power (kW) or Plugged In status
  • Automatic 3-second telemetry polling while the app is on screen, with accelerated 1-second polling after command actions
  • Quick-access circular controls for Frunk, Door Lock/Unlock, Rear Trunk, Horn, and Headlight Flash
  • Intentional-press confirmation prompts for Frunk, Door Unlock, and Trunk commands to prevent accidental activation
  • Standalone Wear OS operation over HTTPS/gRPC with support for US, EU, SA, and ME regions
  ```
- **Disclaimer (paste at the end of the Full Description)**:
  ```
  IMPORTANT - PLEASE READ BEFORE INSTALLING

  This is an independent, unofficial app. It is not affiliated with, authorized, endorsed, sponsored or supported by Lucid Group, Inc. or Lucid Motors. "Lucid", "Lucid Air" and "Lucid Gravity" are trademarks of their owners and are used only to say which cars the app works with.

  The app talks to Lucid's cloud through an interface that Lucid has not published or approved for use by others. Lucid can change or block it at any time, and using it may be against the terms of your Lucid account. Checking that is your responsibility.

  The app is provided "as is", without warranty of any kind. To the fullest extent the law allows, the developers and contributors are not liable for any loss or damage connected with the app or its use. That includes a car that is unlocked, opened or left that way, theft, damage or injury, battery drain, charging that did not start or stopped, lost or exposed account data, and a restricted Lucid account.

  You use the app at your own risk and are responsible for every command sent from your watch. Commands can fail or arrive late, and the state shown can be out of date: check the car yourself. Do not rely on the app as your only key or for anything that affects safety. Keep a screen lock on your watch; anyone who can use your unlocked watch can control your car.

  By installing or using the app you accept these terms. Full text: https://github.com/DeaneG1967/Lucid-Access-WearOS-App#disclaimer
  ```
  - It is 1,478 characters; Google Play allows 4,000 for the full description. The listing shows plain text, so it has no formatting.
  - It is a shorter form of the Disclaimer section of the README. Keep the two in step, and keep the link: the README has the full text.
  - A short form also fits the short description when there is room, for example `Unofficial. Not affiliated with Lucid.`

---

## 4. Google Play Reviewer Credentials (`Policy → App content → App access`)
Select **"All or some functionality in my app is restricted"** and add these built-in reviewer demo credentials so Google Play reviewers can test all dashboard controls without a physical vehicle:
- **Username / Email**: `demo@lucidcars.app`
- **Password**: `GooglePlayReview2026`
- **Instructions for Reviewer**:
  `Enter email demo@lucidcars.app and password GooglePlayReview2026 on the sign-in screen: type the email, confirm it on the keyboard, then type the password and confirm it. There is no separate sign-in button. This loads an interactive demo Lucid Gravity GT vehicle allowing full testing of Frunk, Door Unlock and Trunk (with confirmation dialogs), Door Lock, and Horn and Lights (on the page behind the bottom right button).`
