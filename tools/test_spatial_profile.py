"""Synthetic parser fixtures; the CI JavaExec separately runs the real registry."""
import contextlib
import io
from pathlib import Path
import tempfile
import unittest

from analyze_spatial_profile import MAX_LINE, analyze, main


def fixture(cycles=2):
    records = [f"pid=123 java=25.0.1 zones=128 cycles={cycles}\n",
               "cycle=0 phase=baseline reserved=0 tokens=0 peak=0 heapUsed=10 heapCommitted=100 nonHeapUsed=7\n"]
    for cycle in range(1, cycles + 1):
        for phase in ("empty-registry", "populated", "after-workload", "closed-reachable", "released"):
            live = phase in ("empty-registry", "populated", "after-workload")
            records.append(f"cycle={cycle} phase={phase} reserved={108 if live else 0} "
                           f"tokens={2 if live else 0} peak=108 heapUsed={10 + cycle} "
                           "heapCommitted=100 nonHeapUsed=7\n")
    return records


class SpatialProfileTest(unittest.TestCase):
    def test_complete_ordered_cycles(self):
        self.assertEqual({"zones": 128, "cycles": 2, "peakLogicalBytes": 108,
                          "releasedHeapUsedBytes": [11, 12]},
                         analyze(["Gradle output\n", *fixture()], 128, 2))

    def test_missing_duplicate_reordered_and_partial_records(self):
        source = fixture()
        variants = [source[:-1], source[1:], [source[0], *source],
                    [*source, source[-1]], source[:3] + source[4:],
                    source[:2] + [source[3], source[2]] + source[4:],
                    source[:-1] + [source[-1].rstrip()]]
        for records in variants:
            with self.subTest(records=records), self.assertRaises(ValueError):
                analyze(records, 128, 2)

    def test_malformed_header_and_workload(self):
        for header in ("pid=0 java=25 zones=128 cycles=2\n",
                       "pid=1 java=25 zones=129 cycles=2\n",
                       "pid=1 java=25 zones=128 cycles=3\n",
                       "pid=1 java=25 zones=128 cycles=2 extra\n"):
            with self.subTest(header=header), self.assertRaises(ValueError):
                analyze([header, *fixture()[1:]], 128, 2)
        for zones, cycles in ((0, 2), (100001, 2), (128, 0), (128, 101)):
            with self.assertRaises(ValueError):
                analyze(fixture(), zones, cycles)

    def test_accounting_violations(self):
        for index, before, after in (
                (1, "peak=0", "peak=1"), (1, "tokens=0", "tokens=1"),
                (2, "tokens=2", "tokens=1"), (2, "reserved=108", "reserved=0"),
                (3, "reserved=108", "reserved=107"), (3, "peak=108", "peak=109"),
                (5, "reserved=0", "reserved=1"), (6, "tokens=0", "tokens=1"),
                (6, "peak=108", "peak=107"), (6, "heapCommitted=100", "heapCommitted=1")):
            records = fixture()
            records[index] = records[index].replace(before, after)
            with self.subTest(index=index, after=after), self.assertRaises(ValueError):
                analyze(records, 128, 2)

    def test_cli_and_bounded_reads(self):
        with tempfile.TemporaryDirectory() as directory:
            log = Path(directory) / "profile.log"
            log.write_text("".join(fixture()), encoding="utf-8")
            args = [str(log), "--zones", "128", "--cycles", "2"]
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                self.assertEqual(0, main(args))
            self.assertIn("physical leak freedom", output.getvalue())
            log.write_text("x" * (MAX_LINE + 1), encoding="utf-8")
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(1, main(args))


if __name__ == "__main__":
    unittest.main()
