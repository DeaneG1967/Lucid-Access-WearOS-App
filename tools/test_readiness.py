import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from watch_benchmark import interfaces, metric, report


class ReadinessTest(unittest.TestCase):
    def test_resources(self):
        root = Path(__file__).resolve().parents[1] / "app/src/main/res"

        def formats(locale):
            strings = ET.parse(root / ("values" + locale) / "strings.xml").findall("string")
            values = {s.attrib["name"]: sorted(re.findall(r"%\d+\$\w", s.text)) for s in strings}
            self.assertEqual(len(strings), len(values))
            return values

        for lang in ["-es", "-fr", "-de"]:
            with self.subTest(locale=lang):
                self.assertEqual(formats(""), formats(lang))

    def test_sampling(self):
        self.assertEqual(12, metric("  Janky frames: 12 (2%)", "Janky frames"))
        net = interfaces(" wlan0: 10 0 0 0 0 0 0 0 20 0 0 0 0 0 0 0")
        a = dict(net=net, frames=3, janky=None, battery_pct=88, powered=False)
        b = dict(a, net={"wlan0": (20, 35)}, frames=9, battery_pct=87)
        result = report(a, b, 30)
        self.assertEqual(10, result["device_rx_bytes"])
        self.assertEqual(15, result["device_tx_bytes"])
        self.assertEqual(6, result["app_frames"])
        self.assertEqual(1, result["battery_drop_points"])
        self.assertNotIn("wlan0", str(result))
        for changed in [{}, {"new": (20, 35)}, {"wlan0": (0, 0)}]:
            result = report(a, dict(b, net=changed, frames=0), 30)
            for key in ["device_rx_bytes", "device_tx_bytes", "app_frames", "app_janky_frames"]:
                self.assertIsNone(result[key])
