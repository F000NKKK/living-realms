"""Regression tests for the SIMD report and binary artifact checks."""
import copy
import math
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from analyze_vector_jmh import EXPECTED, summarize
from analyze_platform_spatial_jmh import EXPECTED as SPATIAL_EXPECTED, PARAMETERS, summarize as summarize_spatial
from analyze_knowledge_jmh import EXPECTED as KNOWLEDGE_EXPECTED, summarize as summarize_knowledge
from verify_foundation_artifacts import RUNTIME_HOST_CLASSES, HOST_PACKAGES, INCUBATOR, RUNTIME, SCALAR, VECTOR, verify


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


def spatial_rows():
    return [{
        "benchmark": f"example.{cls}.{method}",
        "params": {PARAMETERS[cls]: str(size)},
        "primaryMetric": {"score": 200.0 if "Ordered" in method else 100.0, "scoreUnit": "ns/op"},
        "secondaryMetrics": {"gc.alloc.rate.norm": {"score": 0.0, "scoreUnit": "B/op"}},
    } for cls, method, size in sorted(SPATIAL_EXPECTED)]


class PlatformSpatialReportTest(unittest.TestCase):
    def test_complete_comparison_and_ignored_other_benchmarks(self):
        report = summarize_spatial(spatial_rows() + [{"benchmark": "example.Other.run"}])
        self.assertIn("42/42", report)
        self.assertEqual(6, report.count("2.00x"))
        self.assertIn("| 1024 | 3072 |", report)
        self.assertIn("| nativeProjectionPartial | 5 |", report)

    def test_missing_duplicate_unknown_and_invalid_metrics(self):
        valid = spatial_rows()
        for rows in ([], valid[:-1], valid + valid[:1]):
            with self.assertRaises(ValueError):
                summarize_spatial(rows)
        for field in ("method", "size", "unit", "zero", "nan", "negative", "allocationUnit"):
            rows = copy.deepcopy(valid)
            item = rows[0]
            if field == "method":
                item["benchmark"] = item["benchmark"].rsplit(".", 1)[0] + ".unknown"
            elif field == "size":
                item["params"][next(iter(item["params"]))] = "99"
            elif field == "unit":
                item["primaryMetric"]["scoreUnit"] = "ms/op"
            elif field == "zero":
                item["primaryMetric"]["score"] = 0
            elif field == "nan":
                item["primaryMetric"]["score"] = math.nan
            elif field == "negative":
                item["secondaryMetrics"]["gc.alloc.rate.norm"]["score"] = -1
            else:
                item["secondaryMetrics"]["gc.alloc.rate.norm"]["scoreUnit"] = "MB/sec"
            with self.subTest(field=field), self.assertRaises(ValueError):
                summarize_spatial(rows)


class KnowledgeReportTest(unittest.TestCase):
    def test_strict_matrix_and_invalid_metrics(self):
        rows = [{
            "benchmark": f"example.KnowledgeCaptureBenchmark.{method}",
            "params": {"blocks": str(blocks), "paletteSize": str(palette)},
            "primaryMetric": {"score": 100.0, "scoreUnit": "ns/op"},
            "secondaryMetrics": {"gc.alloc.rate.norm": {"score": 0.0, "scoreUnit": "B/op"}},
        } for method, blocks, palette in sorted(KNOWLEDGE_EXPECTED)]
        report = summarize_knowledge(rows + [{"benchmark": "example.Other.run"}])
        self.assertIn("24/24", report)
        self.assertIn("| duplicateCycle | 4096 | 16 |", report)
        for incomplete in ([], rows[:-1], rows + rows[:1]):
            with self.assertRaises(ValueError):
                summarize_knowledge(incomplete)
        for field in ("method", "blocks", "palette", "zero", "nan", "unit", "allocation"):
            broken = copy.deepcopy(rows)
            item = broken[0]
            if field == "method":
                item["benchmark"] = "example.KnowledgeCaptureBenchmark.unknown"
            elif field == "blocks":
                item["params"]["blocks"] = "99"
            elif field == "palette":
                item["params"]["paletteSize"] = "99"
            elif field == "zero":
                item["primaryMetric"]["score"] = 0
            elif field == "nan":
                item["primaryMetric"]["score"] = math.nan
            elif field == "unit":
                item["primaryMetric"]["scoreUnit"] = "ms/op"
            else:
                item["secondaryMetrics"]["gc.alloc.rate.norm"]["score"] = -1
            with self.subTest(field=field), self.assertRaises(ValueError):
                summarize_knowledge(broken)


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


    def test_host_adapters_cannot_leak_into_core_or_loader_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "fixture.jar"
            for package in HOST_PACKAGES:
                for entries, vector in (
                    ({SCALAR: b"scalar", RUNTIME: b"runtime", package + "Adapter.class": b"adapter"}, False),
                    ({SCALAR: package.encode() + b"Adapter", RUNTIME: b"runtime"}, False),
                    ({VECTOR: INCUBATOR + package.encode() + b"Adapter"}, True),
                ):
                    with self.subTest(package=package, vector=vector):
                        with ZipFile(path, "w") as jar:
                            for name, value in entries.items():
                                jar.writestr(name, value)
                        with self.assertRaisesRegex(ValueError, "Unexpected host adapter"):
                            verify(path, vector=vector)


    def test_game_resources_only_allowed_in_loader_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "fixture.jar"
            for resource in ("assets/livingrealms/lang/en_us.json",
                             "data/livingrealms/recipe/realm_wand.json",
                             "livingrealms.client.mixins.json"):
                with ZipFile(path, "w") as jar:
                    jar.writestr(SCALAR, b"scalar")
                    jar.writestr(RUNTIME, b"runtime")
                    jar.writestr(resource, b"{}")
                verify(path)
                with self.assertRaisesRegex(ValueError, "Minecraft resources"):
                    verify(path, core=True)
                with ZipFile(path, "w") as jar:
                    jar.writestr(VECTOR, INCUBATOR)
                    jar.writestr(resource, b"{}")
                with self.assertRaisesRegex(ValueError, "Minecraft resources"):
                    verify(path, vector=True)


    def test_runtime_host_allowlist_does_not_admit_diagnostics(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "fixture.jar"
            entries = {SCALAR: b"scalar", RUNTIME: b"runtime"}
            entries.update({name + ".class": name.encode() for name in RUNTIME_HOST_CLASSES})
            with ZipFile(path, "w") as jar:
                for name, value in entries.items():
                    jar.writestr(name, value)
            verify(path, runtime_host=True)
            with self.assertRaises(ValueError):
                verify(path, core=True)
            with ZipFile(path, "a") as jar:
                jar.writestr(HOST_PACKAGES[0] + "Diagnostic.class", b"diagnostic")
            with self.assertRaisesRegex(ValueError, "Unexpected host adapter"):
                verify(path, runtime_host=True)


if __name__ == "__main__":
    unittest.main()
