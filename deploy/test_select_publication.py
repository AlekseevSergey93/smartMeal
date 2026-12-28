import json
from pathlib import Path
import tempfile
import unittest

from select_publication import select
from verify_publication import activate


class SelectionTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name).resolve()
        self.source = root / "export"
        self.output = root / "selected"
        self.current = root / "current"
        self.current.mkdir()
        self.earlier = "10000000-0000-0000-0000-000000000001"
        self.existing = "20000000-0000-0000-0000-000000000002"
        paths = {f"/{lang}/recipes/old-{self.existing}": "hash" for lang in ("ru", "en")}
        (self.current / "hashes.json").write_text(json.dumps(paths))
        self.pair = [(self.existing, "ru"), (self.existing, "en")]
        self.new = [(self.earlier, "ru"), (self.earlier, "en")]

    def run_selection(self, rows, limit, excluded=()):
        self.source.write_text("\n".join(json.dumps(dict(id=uid, locale=lang)) for uid, lang in rows))
        select(self.source, self.output, self.current, limit, excluded)
        return [(r["id"], r["locale"]) for r in map(json.loads, self.output.read_bytes().splitlines())]

    def test_retains_pairs_before_new_lower_ids_and_adds_languages(self):
        rows = self.new + self.pair
        self.assertEqual(self.run_selection(rows, 1), self.pair)
        self.assertEqual(self.run_selection(rows, 2), self.pair + self.new)
        extra = [(self.existing, "el")]
        self.assertEqual(self.run_selection(rows + extra, 2), self.pair + extra + self.new)

    def test_refuses_loss_exclusions_duplicates_and_short_batches(self):
        self.output.write_text("unchanged")
        for rows, limit, excluded in [
            (self.pair, 2, ()), (self.new, 1, ()), (self.pair + self.new, 1, {self.existing}),
            (self.pair + self.new, 2, {self.earlier}), (self.pair * 2, 1, ()),
            (self.pair[:1] + self.new, 0, ()), (self.pair + self.new[:1], 2, ()),
        ]:
            with self.assertRaises(ValueError):
                self.run_selection(rows, limit, excluded)
            self.assertEqual(self.output.read_text(), "unchanged")

    def test_first_release_and_unpaired_mode(self):
        (self.current / "privacy-only").touch()
        (self.current / "hashes.json").write_text('{"/ru/privacy": "hash"}')
        rows = self.new[:1] + self.pair
        self.assertEqual(self.run_selection(rows, 1), self.pair)
        self.assertEqual(self.run_selection(rows, 0), rows)

    def test_activation_rejects_slug_change_and_keeps_previous_release(self):
        baseline = self.current.with_name("release-" + self.existing)
        self.current.rename(baseline)
        self.current.symlink_to(baseline.name)
        stage = baseline.with_name("release-" + self.earlier)
        stage.mkdir()
        original = (baseline / "hashes.json").read_text()
        (stage / "hashes.json").write_text(original.replace("old-", "new-"))
        with self.assertRaisesRegex(ValueError, "Lost URL"):
            activate(stage)
        self.assertEqual(self.current.resolve(), baseline)
        (stage / "hashes.json").write_text(original)
        activate(stage)
        self.assertEqual(self.current.resolve(), stage)
        self.assertEqual(self.current.with_name("previous").resolve(), baseline)
