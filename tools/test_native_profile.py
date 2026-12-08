import tempfile
import unittest
from pathlib import Path

from analyze_spatial_profile import PHASES
from verify_native_profile import verify, MAX_REPORT_BYTES


def fixture(root, host="linux"):
    for cycle, phase in [(0, "baseline")] + [(1, p) for p in PHASES]:
        prefix = root / f"cycle-{cycle}-{phase}"
        if host == "linux":
            Path(str(prefix) + ".smaps.txt").write_text("Rss: 100 kB\nPss: 80 kB\n")
        elif host == "macos":
            Path(str(prefix) + ".rss-kib.txt").write_text(" 100\n")
        else:
            Path(str(prefix) + ".working-set-bytes.txt").write_text("102399\n")
        Path(str(prefix) + ".nmt.txt").write_text("Total: reserved=1000KB, committed=100KB\n")
        if cycle == 0:
            Path(str(prefix) + ".baseline.txt").write_text("4471:\nBaseline taken\n")
        else:
            Path(str(prefix) + ".diff.txt").write_text("Total: reserved=1000KB +1KB, committed=100KB -1KB\n".replace("KB +", "KB+").replace("KB -", "KB-"))


class NativeProfileTest(unittest.TestCase):
    def test_complete_phase_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fixture(root)
            rows = verify(root, 1)
            self.assertEqual(6, len(rows))
            self.assertEqual(("cycle-1-released", 100, 80, 1000, 100), rows[-1])

    def test_windows_and_macos_resident_metrics(self):
        for host, suffix in (("macos", ".rss-kib.txt"), ("windows", ".working-set-bytes.txt")):
            with self.subTest(host=host), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                fixture(root, host)
                self.assertEqual(("cycle-1-released", 100, None, 1000, 100), verify(root, 1, host)[-1])
                with self.assertRaises(ValueError):
                    verify(root, 1, "linux")
                path = root / ("cycle-1-released" + suffix)
                for value in ("0", "-1", "unknown", "100\n200"):
                    path.write_text(value)
                    with self.assertRaises(ValueError):
                        verify(root, 1, host)
                with self.assertRaises(ValueError):
                    verify(root, 1, "unsupported")

    def test_baseline_variants_and_exact_line(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fixture(root)
            path = root / "cycle-0-baseline.baseline.txt"
            path.write_text("4471:\nBaseline succeeded\n")
            self.assertEqual(6, len(verify(root, 1)))
            for invalid in ("not Baseline taken\n", "Baseline taken unexpectedly\n", "Baseline succeeded?\n"):
                path.write_text(invalid)
                with self.assertRaises(ValueError):
                    verify(root, 1)

    def test_missing_extra_and_invalid_reports(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fixture(root)
            path = root / "cycle-1-released.nmt.txt"
            path.unlink()
            with self.assertRaises(ValueError):
                verify(root, 1)
            fixture(root)
            (root / "unexpected.txt").touch()
            with self.assertRaises(ValueError):
                verify(root, 1)
            (root / "unexpected.txt").unlink()
            for value in ("Native memory tracking is not enabled", "Total: reserved=1KB, committed=2KB\n",
                          "x" * (MAX_REPORT_BYTES + 1)):
                path.write_text(value)
                with self.assertRaises(ValueError):
                    verify(root, 1)

    def test_bad_rss_or_baseline(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fixture(root)
            (root / "cycle-0-baseline.smaps.txt").write_text("Rss: 1 kB\nPss: 2 kB\n")
            with self.assertRaises(ValueError):
                verify(root, 1)
            fixture(root)
            (root / "cycle-0-baseline.baseline.txt").write_text("not available")
            with self.assertRaises(ValueError):
                verify(root, 1)
            with self.assertRaises(ValueError):
                verify(root, 0)
