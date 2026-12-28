"""Check the final APK manifest printed by Android SDK apkanalyzer."""

import sys
from xml.etree import ElementTree

ANDROID = "{http://schemas.android.com/apk/res/android}"
WEAR = "com.google.android.wearable.permission."
SERVICES = {
    "com.droid.lucidgravitywatch.tile.VehicleTileService": WEAR + "BIND_TILE_PROVIDER",
    "com.droid.lucidgravitywatch.complication.BatteryComplicationService":
        WEAR + "BIND_COMPLICATION_PROVIDER",
}


def verify(manifest):
    app = manifest.find("application")
    if app is None:
        raise SystemExit("No application in release manifest")

    for attribute in ("allowBackup", "usesCleartextTraffic", "debuggable"):
        # Android defaults debuggable to false. The other two must be explicit.
        default = "false" if attribute == "debuggable" else None
        if app.get(ANDROID + attribute, default) != "false":
            raise SystemExit(f"Expected android:{attribute} to be false")

    for attribute in ("fullBackupContent", "dataExtractionRules"):
        if not app.get(ANDROID + attribute, "").startswith("@"):
            raise SystemExit(f"Expected a resource reference for android:{attribute}")

    services = {s.get(ANDROID + "name"): s for s in app.findall("service")}
    for name, permission in SERVICES.items():
        service = services.get(name)
        if service is None or service.get(ANDROID + "exported") != "true":
            raise SystemExit(f"Missing or disabled Wear binding for {name}")
        if service.get(ANDROID + "permission") != permission:
            raise SystemExit(f"Expected {permission} on {name}")


if __name__ == "__main__":
    verify(ElementTree.parse(sys.stdin.buffer).getroot())
    print("Release manifest checks passed")
