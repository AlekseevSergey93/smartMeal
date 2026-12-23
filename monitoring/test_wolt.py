"""Offline checks for the pilot tools. No database or running containers needed."""
import io
import json
from contextlib import redirect_stdout
from datetime import date
from decimal import Decimal
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import wolt_check
import wolt_measure


class CardTests(unittest.TestCase):
    card = dict(id="a", decision="SELECTED", price="185", original_price="250",
                price_per_kg="185", grams_per_step="1500", disabled=False,
                is_wolt_plus_only="false", purchasable_balance=None, end_date="2026-07-01T22:30:00Z")

    def test_rounding_discount_end_and_public_availability(self):
        self.assertEqual(wolt_check.prices(self.card),
                         (Decimal("3.75"), Decimal("2.78"), "2026-07-02", True))
        for change in (dict(disabled=True), dict(is_wolt_plus_only="true"), dict(purchasable_balance="0")):
            self.assertFalse(wolt_check.prices(self.card | change)[-1])
        pack = self.card | dict(grams_per_step=None, price_per_kg=None, original_price="170")
        self.assertEqual(wolt_check.prices(pack), (Decimal("1.85"), None, "", True))

    def test_never_use_a_different_run_or_duplicate_to_explain_a_snapshot(self):
        base = dict(run="ok", slug="venue", id="a", regular_price="3.75", promo_price="2.78",
                    promo_until="2026-07-02", available="t")
        with TemporaryDirectory() as tmp, patch.object(wolt_check, "CARDS", Path(tmp)):
            rows = [base, base | dict(run="retry"), base | dict(run=None), base | dict(id="b", regular_price="")]
            Path(tmp, "targets.json").write_text('{"cards":{"venue":["a","b"]}}')
            duplicate = self.card | dict(decision="DUPLICATE", disabled=True)
            Path(tmp, "ok.jsonl").write_text(json.dumps(self.card) + "\n" + json.dumps(duplicate))
            out = io.StringIO()
            with patch.object(wolt_check, "query", return_value=rows), redirect_stdout(out):
                wolt_check.compare_cards(date(2026, 7, 1))
            for state in ("MATCH", "DIFFERENT_DUPLICATE", "NO_SAMPLE", "NO_SUCCESS", "NOT_OBSERVED"):
                self.assertIn(f"'{state}': 1", out.getvalue())


class MetricTests(unittest.TestCase):
    def test_scientific_notation_and_missing_counter_do_not_break_collection(self):
        row = dict(Name="prometheus", ID="a", CPUPerc="1.5%", MemUsage="130MiB / 8GiB",
                   NetIO="1e+03MB / 2kB", BlockIO="0B / 12MB")
        raw = "\n".join(map(json.dumps, [row | dict(Name="invalid", NetIO="-- / --"), row]))
        with TemporaryDirectory() as tmp, patch.object(wolt_measure, "command", return_value=raw):
            path = Path(tmp) / "samples.csv"
            out = io.StringIO()
            with redirect_stdout(out):
                wolt_measure.sample(path)
            self.assertIn("skipping invalid stats for invalid", out.getvalue())
            header, recorded = path.read_text().splitlines()
            self.assertEqual(len(header.split(",")), len(recorded.split(",")))
            self.assertTrue(recorded.endswith(",prometheus,a,1.5,136314880,1000000000,2000,0,12000000"))

    def test_binary_memory_decimal_io_and_restart(self):
        self.assertEqual(wolt_measure.size(" 1.5MiB"), 1572864)
        self.assertEqual(wolt_measure.size("1.5MB"), 1500000)
        self.assertEqual(wolt_measure.size("1kB"), 1000)
        self.assertEqual(wolt_measure.size("35B"), 35)
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "samples.csv"
            path.write_text("""time,container,id,cpu_pct,memory,rx,tx,read,write
2026-12-20T00:00:00+02:00,app,a,80,900,100,10,20,0
2026-12-20T00:00:15+02:00,app,a,15,980,400,40,65,0
2026-12-20T00:01:00+02:00,app,b,40,500,7000,0,20,0
""")
            self.assertEqual(wolt_measure.peaks(path)["app"],
                             dict(samples=3, resets=1, max_gap_s=45, cpu_pct=80, memory=980,
                                  rx_per_s=20, tx_per_s=2, read_per_s=3, write_per_s=0))
