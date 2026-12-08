"""Headless tests of the smoke harness; these fixtures are not Minecraft evidence."""
import contextlib
import io
from pathlib import Path
import sys
import tempfile
import unittest

from server_smoke import exercise, main, START_MARKER, STOP_MARKER


class ServerSmokeTest(unittest.TestCase):
    def exercise_fixture(self, script, startup_timeout=3):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            log = root / "cycle.log"
            exercise([sys.executable, "-u", "-c", script], root, log, startup_timeout, 3)
            return log.read_text(encoding="utf-8")

    def test_ready_save_stop(self):
        script = f'''
print({START_MARKER!r})
print('Done (1.234s)! For help, type "help"')
assert input() == "save-all flush"
print("Saved the game")
assert input() == "stop"
print({STOP_MARKER!r})
'''
        self.assertIn(STOP_MARKER, self.exercise_fixture(script))

    def test_vanilla_ready_without_mod_is_not_a_pass(self):
        with self.assertRaisesRegex(RuntimeError, "server and mod startup"):
            self.exercise_fixture('print(\'Done (1s)! For help, type "help"\')')

    def test_nonzero_reservation_is_not_a_pass(self):
        script = f'''
print({START_MARKER!r})
print('Done (1s)! For help, type "help"')
assert input() == "save-all flush"
print("Saved the game")
assert input() == "stop"
print("Living Realms world session stopped: reservedBytes=1, activeReservations=1")
'''
        with self.assertRaisesRegex(RuntimeError, "balanced Living Realms shutdown"):
            self.exercise_fixture(script)

    def test_startup_timeout_terminates_process(self):
        with self.assertRaisesRegex(TimeoutError, "startup"):
            self.exercise_fixture("import time; time.sleep(60)", startup_timeout=0.2)

    def test_missing_eula_rejects_before_launch(self):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "not-created"
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                main(["fabric", "--report", str(report)])
            self.assertFalse(report.exists())


if __name__ == "__main__":
    unittest.main()
