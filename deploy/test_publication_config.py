import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).parent


class PublicationSettingsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.site = Path(directory.name)
        self.output = self.site / "publication.json"
        self.ads_txt = self.site / "ads.txt"
        self.settings = json.loads((ROOT / "publication-settings.example.json").read_text())

    def publish(self, valid=True):
        source = self.site / "settings.json"
        source.write_text(json.dumps(self.settings))
        result = subprocess.run([sys.executable, ROOT / "publication-config.py", source, "--directory", self.site],
                                capture_output=True, text=True)
        self.assertEqual(result.returncode, 0 if valid else 2, result.stderr)
        return json.loads(self.output.read_text())

    def test_publisher_verification_without_ads_or_tracking(self):
        disabled = self.publish()
        self.assertEqual(disabled, {"cmp": "", "analytics": "",
                                    "ads": {"enabled": False, "client": "ca-pub-5055407921979579", "slots": {}}})
        expected = "google.com, pub-5055407921979579, DIRECT, f08c47fec0942fa0\n"
        self.assertEqual(self.ads_txt.read_text(), expected)
        self.settings["ads"]["client"] = "pub-5055407921979579"
        self.assertEqual(self.publish(valid=False), disabled)
        self.assertEqual(self.ads_txt.read_text(), expected)
        self.settings["ads"]["client"] = ""
        self.assertEqual(self.publish()["ads"]["client"], "")
        self.assertFalse(self.ads_txt.exists())

    def test_explicit_opt_in_and_switch_off(self):
        disabled = self.publish()
        self.settings.update(cmp="local", private="must never be published")
        enabled = self.publish()
        self.assertEqual(enabled["analytics"], "G-ZBBCR70KVF")
        self.assertEqual(enabled["ads"], disabled["ads"])
        self.assertNotIn("private", enabled)
        self.settings["cmp"] = ""
        self.assertEqual(self.publish(), disabled)

    def test_only_google_cmp_can_enable_slots(self):
        self.settings["ads"] = {"enabled": False, "client": "ca-pub-1234567890123456", "slots": {"recipe": "42"}}
        self.settings["cmp"] = "local"
        previous = self.publish()
        self.assertIn("pub-1234567890123456", self.ads_txt.read_text())
        self.settings["ads"]["enabled"] = True
        self.assertEqual(self.publish(valid=False), previous)
        self.settings["cmp"] = "google"
        self.assertTrue(self.publish()["ads"]["enabled"])

    def test_invalid_settings_preserve_last_good_output(self):
        original = self.publish()
        for update in ({"cmp": "obsolete"}, {"analytics": "GTM-TEST"}, {"ads": {"slots": {"other": "1"}}}):
            with self.subTest(update=update):
                self.settings.update(update)
                self.assertEqual(self.publish(valid=False), original)
                self.settings.update({"cmp": "", "analytics": ""})
