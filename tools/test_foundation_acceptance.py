"""Regression tests for the SIMD report and binary artifact checks."""
import copy
import math
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from analyze_vector_jmh import EXPECTED, summarize
from verify_foundation_artifacts import INCUBATOR, RUNTIME, SCALAR, VECTOR, verify


def rows():
    return [{
        "benchmark": f"example.VectorFloatBenchmark.{method}",
        "params": {"backend": backend, "entities": str(size), "kernel": kernel},
        "primaryMetric": {"score": 200.0 if kernel == "SCALAR" else 50.0, "scoreUnit": "ns/op"},
        "secondaryMetrics": {"gc.alloc.rate.norm": {"score": 0.0, "scoreUnit": "B/op"}},
    } for method, backend, size, kernel in sorted(EXPECTED)]


class VectorReportTest(unittest.TestCase):
    def test_complete_comparison(self):
        report = summarize(rows(), require_complete=True)
        self.assertIn("32/32", report)
        self.assertEqual(16, report.count("4.00x"))

    def test_partial_and_empty(self):
        self.assertIn("n/a", summarize(rows()[:1]))
        with self.assertRaises(ValueError):
            summarize(rows()[:-1], require_complete=True)
        with self.assertRaises(ValueError):
            summarize([])

    def test_rejects_duplicate_unknown_and_invalid_metrics(self):
        valid = rows()
        with self.assertRaises(ValueError):
            summarize(valid + valid[:1])
        for parameter, invalid in (("kernel", "AUTO"), ("backend", "OTHER"), ("entities", "99")):
            item = copy.deepcopy(valid[0])
            item["params"][parameter] = invalid
            with self.assertRaises(ValueError):
                summarize([item])
        for value in (0, -1, math.inf, math.nan):
            item = copy.deepcopy(valid[0])
            item["primaryMetric"]["score"] = value
            with self.assertRaises(ValueError):
                summarize([item])
        item = copy.deepcopy(valid[0])
        item["secondaryMetrics"]["gc.alloc.rate.norm"]["scoreUnit"] = "MB/sec"
        with self.assertRaises(ValueError):
            summarize([item])


class ArtifactTest(unittest.TestCase):
    def test_isolation(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "fixture.jar"

            def write(entries):
                with ZipFile(path, "w") as jar:
                    for name, value in entries.items():
                        jar.writestr(name, value)

            write({SCALAR: b"scalar", RUNTIME: b"runtime"})
            verify(path)
            write({VECTOR: INCUBATOR})
            verify(path, vector=True)
            with self.assertRaises(ValueError):
                verify(path)
            write({SCALAR: INCUBATOR, RUNTIME: b"runtime"})
            with self.assertRaises(ValueError):
                verify(path)
            write({VECTOR: b"not linked"})
            with self.assertRaises(ValueError):
                verify(path, vector=True)
            write({VECTOR: INCUBATOR, SCALAR: b"duplicate"})
            with self.assertRaises(ValueError):
                verify(path, vector=True)
            write({SCALAR: b"scalar"})
            with self.assertRaises(ValueError):
                verify(path)


if __name__ == "__main__":
    unittest.main()
