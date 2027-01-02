# Lucid Access for Wear OS • Beta release checklist

## Identify the build

Start from a clean, reviewed commit and record its SHA, application ID, version name and version code with the upload. Check [app/build.gradle.kts](../app/build.gradle.kts) for the current values. At this revision the package is `com.droid.wearoslucidwatch`, version **2.0.3** (code **32**). Compare the version code with the last uploaded build before packaging. If a new code is needed, update the Gradle file, review the change and rebuild.

Use JDK 21 and Android SDK Platform 37.1. The current target is API 36 and the minimum is API 26. Configure `ANDROID_HOME` or `local.properties`. Run the commands below from the repository root. On Windows use `.\gradlew.bat` instead of `./gradlew`.

## Verify before signing

```sh
git status -sb
git rev-parse HEAD
python -B -m unittest discover -s tools
./gradlew testDebugUnitTest lintDebug lintRelease assembleDebug assembleRelease bundleRelease
```

Keep live API probes disabled for routine checks. Review test and lint reports under `app/build/reports/` and the packaged manifest check in [CI](../.github/workflows/ci.yml). Review the [device validation worksheet](../docs/readiness.md), including Air and Gravity behavior, network transitions, screen reader output and privacy mode. Record pending checks alongside the beta notes.

## Prepare the upload

The release build uses `app/keystore/release.jks` when present together with the environment variables `KEYSTORE_PASSWORD` and `KEY_PASSWORD`. The optional `KEY_ALIAS` defaults to `releaseKey`. Use the designated upload key in the authorized signing environment. Keep keys, passwords and signing logs out of Git and PRs.

Run `./gradlew clean bundleRelease assembleRelease` in that environment. The app can build successfully without signing material. Check the signature and compare the signer with the expected upload certificate before distributing anything.

| Output | Purpose |
| --- | --- |
| `app/build/outputs/bundle/release/LucidAccess-release.aab` | Upload candidate after signing verification |
| `app/build/outputs/apk/release/LucidAccess-release-unsigned.apk` | Local packaging check when signing is absent |
| `app/build/outputs/apk/debug/LucidAccess-debug.apk` | Development only |

```sh
jarsigner -verify -verbose -certs app/build/outputs/bundle/release/LucidAccess-release.aab
```

Check the verification output for an actual signature and the intended signer. An unsigned bundle can have the same filename. Check the package and version shown for the uploaded artifact before starting a rollout. Retain the exact build, mapping file and commit for support.

## Store assets and reviewer access

- Prepare the listing icon, feature graphic and watch captures separately. The [screenshots directory](../docs/screenshots/) contains synthetic development examples. Verify dimensions, translations and appearance against the candidate. Use demo data and remove personal information.
- Test English, Spanish, French and German, including a small round screen, long labels, missing readings, privacy mode and temporary sign-in recovery.
- Test the local reviewer experience on a clean install. Follow the demo path in [LucidVehicleRepository.kt](../app/src/main/java/com/droid/lucidgravitywatch/repository/LucidVehicleRepository.kt). Supply current demo instructions through the reviewer access form. Never supply a real owner account or use a real car for reviewer access. The demo account signs in on a watch or emulator that has no screen lock; every other sign-in is refused there with "Set a watch screen lock to sign in", so include a run on a device without a lock.
- Check the privacy statement and store disclosures against the actual session, background refresh and cached vehicle behavior. Confirm the reviewer can sign out and see the signed-out watch surfaces.

## Suggested listing

**Lucid Access**

Control and check a supported Lucid Air or Gravity from a Wear OS watch. See battery and charging information, adjust climate settings and access vehicle controls. A Tile and battery complication offer quick access. Availability varies by vehicle and connectivity. The watch uses Lucid’s cloud and may show delayed or incomplete readings. Confirm important outcomes at the vehicle.

**Disclaimer**

IMPORTANT - PLEASE READ BEFORE INSTALLING

This is an independent, unofficial app. It is not affiliated with, authorized, endorsed, sponsored or supported by Lucid Group, Inc. or Lucid Motors. "Lucid", "Lucid Air" and "Lucid Gravity" are trademarks of their owners and are used only to say which cars the app works with.

The app talks to Lucid's cloud through an interface that Lucid has not published or approved for use by others. Lucid can change or block it at any time, and using it may be against the terms of your Lucid account. Checking that is your responsibility.

The app is provided "as is", without warranty of any kind. To the fullest extent the law allows, the developers and contributors are not liable for any loss or damage connected with the app or its use. That includes a car that is unlocked, opened or left that way, theft, damage or injury, battery drain, charging that did not start or stopped, lost or exposed account data, and a restricted Lucid account.

You use the app at your own risk and are responsible for every command sent from your watch. Commands can fail or arrive late, and the state shown can be out of date: check the car yourself. Do not rely on the app as your only key or for anything that affects safety. Keep a screen lock on your watch; anyone who can use your unlocked watch can control your car.

By installing or using the app you accept these terms. Full text: https://github.com/DeaneG1967/Lucid-Access-WearOS-App#disclaimer
