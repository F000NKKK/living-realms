"""Synthetic six-case matrix fixtures; no GPU or Minecraft execution."""
import contextlib
import hashlib
import io
import json
from pathlib import Path
import tempfile
import unittest

from backdrop_matrix import BACKENDS, LOADERS, MAX_MANIFEST_BYTES, inspect_matrix, main
from test_backdrop_acceptance import ALLOC, RETIRE

SHA = "a" * 40


class BackdropMatrixTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.path = self.root / "manifest.json"
        self.runs = []
        for loader in LOADERS:
            for backend in BACKENDS:
                name = f"{loader}-{backend}.log"
                (self.root / name).write_text(
                    f"fixture {loader}/{backend}\n" + (ALLOC + RETIRE) * 5, encoding="utf-8")
                self.runs.append({"loader": loader, "backend": backend, "log": name})

    def write(self, commit=SHA):
        self.path.write_text(json.dumps({"commit": commit, "runs": self.runs}), encoding="utf-8")

    def test_complete_matrix_reports_hashes_and_limits(self):
        self.write()
        result = inspect_matrix(self.path, SHA)
        self.assertEqual("pass", result["logicalEvidence"])
        self.assertEqual("not_verified", result["gameplayAcceptance"])
        self.assertEqual("not_verified", result["physicalVram"])
        self.assertEqual("not_verified", result["runtimeProvenance"])
        self.assertEqual(6, len(result["runs"]))
        for row in result["runs"]:
            self.assertEqual(5, row["cycles"])
            self.assertEqual(108, row["peakBytes"])
            self.assertEqual(hashlib.sha256((self.root / row["log"]).read_bytes()).hexdigest(),
                             row["sha256"])

    def test_wrong_commit_and_missing_or_duplicate_case_fail(self):
        self.write("b" * 40)
        with self.assertRaisesRegex(ValueError, "commit does not match"):
            inspect_matrix(self.path, SHA)
        self.write()
        with self.assertRaisesRegex(ValueError, "full lowercase"):
            inspect_matrix(self.path, "abc")
        self.runs[-1]["loader"] = "fabric"
        self.write()
        with self.assertRaisesRegex(ValueError, "duplicate matrix"):
            inspect_matrix(self.path, SHA)
        self.runs.pop()
        self.write()
        with self.assertRaisesRegex(ValueError, "six"):
            inspect_matrix(self.path, SHA)

    def test_duplicate_path_and_duplicate_content_fail(self):
        name = self.runs[1]["log"]
        self.runs[1]["log"] = self.runs[0]["log"]
        self.write()
        with self.assertRaisesRegex(ValueError, "distinct paths"):
            inspect_matrix(self.path, SHA)
        self.runs[1]["log"] = name
        (self.root / name).write_bytes((self.root / self.runs[0]["log"]).read_bytes())
        self.write()
        with self.assertRaisesRegex(ValueError, "identical log"):
            inspect_matrix(self.path, SHA)

    def test_short_or_failed_log_blocks_whole_matrix(self):
        log = self.root / self.runs[-1]["log"]
        self.write()
        log.write_text(ALLOC + RETIRE, encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "forge/vulkan.*complete cycles"):
            inspect_matrix(self.path, SHA)
        log.write_text((ALLOC + RETIRE) * 5 + "Backdrop shutdown fence timed out\n",
                       encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "uncertain shutdown"):
            inspect_matrix(self.path, SHA)

    def test_manifest_boundary_and_cli_failure(self):
        self.write()
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, main([str(self.path), "--commit", SHA]))
        self.assertEqual(SHA, json.loads(output.getvalue())["declaredCommit"])
        self.path.write_bytes(b"x" * (MAX_MANIFEST_BYTES + 1))
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(1, main([str(self.path), "--commit", SHA]))
        self.runs[0]["log"] = "../outside.log"
        self.write()
        with self.assertRaisesRegex(ValueError, "inside"):
            inspect_matrix(self.path, SHA)


if __name__ == "__main__":
    unittest.main()
