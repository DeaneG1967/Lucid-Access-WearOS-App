"""Read-only Wear OS sampling. No app launch, radio changes or counter resets."""
import argparse
import json
import re
import subprocess
import time

PACKAGE = "com.droid.wearoslucidwatch"


def metric(raw, name):
    match = re.search(r"(?m)^\s*" + re.escape(name) + r":\s*(-?\d+)", raw)
    return int(match[1]) if match else None


def interfaces(raw):
    result = {}
    for line in raw.splitlines():
        name, _, fields = line.strip().partition(":")
        data = fields.split()
        if name != "lo" and len(data) >= 16 and all(x.isdecimal() for x in data):
            result[name] = (int(data[0]), int(data[8]))
    return result


def sample(adb):
    def shell(*args):
        p = subprocess.run(adb + ["shell", *args], capture_output=True,
                           text=True, timeout=20, check=False)
        return p.stdout if p.returncode == 0 else ""

    battery = shell("dumpsys", "battery")
    level, scale = metric(battery, "level"), metric(battery, "scale")
    if level is None or not scale or not 0 <= level <= scale:
        raise RuntimeError("Battery unavailable. Check the selected watch and ADB connection.")
    frames = shell("dumpsys", "gfxinfo", PACKAGE)
    return dict(battery_pct=100 * level / scale,
                powered=bool(re.search(r"powered:\s*true", battery)),
                frames=metric(frames, "Total frames rendered"),
                janky=metric(frames, "Janky frames"),
                net=interfaces(shell("cat", "/proc/net/dev")))


def delta(a, b):
    return None if a is None or b is None or b < a else b - a


def report(start, end, elapsed):
    a, b = start["net"], end["net"]
    totals = [None, None]
    if a and a.keys() == b.keys():
        for i in range(2):
            changes = [delta(a[k][i], b[k][i]) for k in a]
            if None not in changes:
                totals[i] = sum(changes)
    return dict(elapsed_seconds=round(elapsed, 2),
                powered_at_either_sample=start["powered"] or end["powered"],
                battery_drop_points=start["battery_pct"] - end["battery_pct"],
                device_rx_bytes=totals[0], device_tx_bytes=totals[1],
                app_frames=delta(start["frames"], end["frames"]),
                app_janky_frames=delta(start["janky"], end["janky"]))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial")
    parser.add_argument("--duration", type=int, default=900, help="Seconds between samples")
    args = parser.parse_args()
    if args.duration < 1:
        parser.error("Duration must be positive")
    adb = ["adb"] + (["-s", args.serial] if args.serial else [])
    try:
        first = sample(adb)
        started = time.monotonic()
        time.sleep(args.duration)
        last = sample(adb)
    except (OSError, subprocess.TimeoutExpired, RuntimeError):
        parser.error("Sampling failed. Check ADB and the selected watch.")
    print(json.dumps(report(first, last, time.monotonic() - started), indent=2))


if __name__ == "__main__":
    main()
