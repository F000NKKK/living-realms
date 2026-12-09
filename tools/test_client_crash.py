import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from client_crash import collect, excerpt


class ClientCrashTest(unittest.TestCase):
    def test_missing_and_newest_crash_with_log(self):
        with TemporaryDirectory() as directory:
            run = Path(directory)
            report, found = collect(run, "fabric", "abc")
            self.assertFalse(found)
            self.assertIn("No logs/latest.log", report)
            self.assertIn("No crash report", report)
            (run / "logs").mkdir()
            (run / "crash-reports").mkdir()
            log = run / "logs" / "latest.log"
            log.write_text("command registration begin\nCaused by: sample\n", encoding="utf-8")
            old = run / "crash-reports" / "crash-old.txt"
            new = run / "crash-reports" / "crash-new.txt"
            old.write_text("old failure", encoding="utf-8")
            new.write_text("new failure", encoding="utf-8")
            os.utime(old, (10, 10))
            os.utime(new, (20, 20))
            os.utime(log, (30, 30))
            report, found = collect(run, "fabric", "abc")
            self.assertTrue(found)
            self.assertIn("Caused by: sample", report)
            self.assertIn("new failure", report)
            self.assertNotIn("old failure", report)
            self.assertIn("may belong to another run", report)
            self.assertEqual("new failure", new.read_text(encoding="utf-8"))

    def test_log_only_and_bounded_excerpts(self):
        with TemporaryDirectory() as directory:
            run = Path(directory)
            (run / "logs").mkdir()
            log = run / "logs" / "latest.log"
            log.write_bytes(b"first line\n" + b"x" * 100 + b"\nlast line\n")
            self.assertTrue(collect(run, "forge", "abc")[1])
            tail = excerpt(log, 20, True)
            self.assertIn("last line", tail)
            self.assertNotIn("first line", tail)
            self.assertIn("earlier bytes omitted", tail)
            head = excerpt(log, 20, False)
            self.assertIn("first line", head)
            self.assertNotIn("last line", head)
            self.assertIn("later bytes omitted", head)
            log.write_bytes(b"short \xff")
            self.assertEqual("short \ufffd", excerpt(log, 20, True))


if __name__ == "__main__":
    unittest.main()
