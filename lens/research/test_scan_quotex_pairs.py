import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("scan_quotex_pairs.py")
SPEC = importlib.util.spec_from_file_location("scan_quotex_pairs", SCRIPT)
SCAN = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(SCAN)

class QuotexPairArchiveTests(unittest.TestCase):
    def test_ohlc_invariants_reject_invalid_bars(self):
        self.assertEqual(SCAN.valid_ohlc({
            "open": 1.0, "high": 1.2, "low": 0.9, "close": 1.1
        }), [1.0, 1.2, 0.9, 1.1])
        self.assertIsNone(SCAN.valid_ohlc({
            "open": 1.0, "high": 1.05, "low": 0.9, "close": 1.1
        }))
        self.assertIsNone(SCAN.valid_ohlc({
            "open": float("nan"), "high": 1.2, "low": 0.9, "close": 1.1
        }))

    def test_archive_roundtrip_is_sorted_and_deduplicated(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "EURUSD_otc_1m.csv"
            first = {120: [1.2, 1.3, 1.1, 1.25], 60: [1.1, 1.25, 1.0, 1.2]}
            SCAN.write_archive(path, first)
            loaded = SCAN.read_old_archive(path)
            self.assertEqual(list(loaded.keys()), [60, 120])
            loaded[120] = [1.2, 1.35, 1.1, 1.3]
            loaded[180] = [1.3, 1.4, 1.25, 1.35]
            SCAN.write_archive(path, loaded)
            reread = SCAN.read_old_archive(path)
            self.assertEqual(list(reread.keys()), [60, 120, 180])
            self.assertEqual(reread[120][1], 1.35)

    def test_archives_remain_separate_per_symbol(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            a = root / "EURUSD_otc_1m.csv"
            b = root / "GBPUSD_otc_1m.csv"
            SCAN.write_archive(a, {60: [1.0, 1.2, 0.9, 1.1]})
            SCAN.write_archive(b, {60: [1.3, 1.4, 1.2, 1.35]})
            self.assertNotEqual(SCAN.read_old_archive(a), SCAN.read_old_archive(b))

if __name__ == "__main__":
    unittest.main()
