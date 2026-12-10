"""Headless tests of the smoke harness; these fixtures are not Minecraft evidence."""
import contextlib
import io
import subprocess
import time
from pathlib import Path
import sys
import tempfile
import unittest

from smoke_process import isolated_process
from server_smoke import (exercise, main, START_MARKER, STOP_MARKER,
                          SEEDED_START_MARKER, archive_digest, verify_seeded_archive,
                          SHELTER_COMMANDS, SHELTER_FIXTURE_MARKER)


class ServerSmokeTest(unittest.TestCase):
    def exercise_fixture(self, script, startup_timeout=10, start_marker=START_MARKER, seed_shelter=False):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            log = root / "cycle.log"
            exercise([sys.executable, "-u", "-c", script], root, log, startup_timeout, 10,
                     start_marker, seed_shelter=seed_shelter)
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

    def test_shelter_fixture_commands_precede_save(self):
        script = f'''
print({START_MARKER!r})
print('Done (1s)! For help, type "help"')
for command in {SHELTER_COMMANDS!r}:
    assert input() == command
print({SHELTER_FIXTURE_MARKER!r})
assert input() == "save-all flush"
print("Saved the game")
assert input() == "stop"
print({STOP_MARKER!r})
'''
        self.assertIn(STOP_MARKER, self.exercise_fixture(script, seed_shelter=True))

    def test_shelter_fixture_missing_marker_is_not_a_pass(self):
        script = f'''
print({START_MARKER!r})
print('Done (1s)! For help, type "help"')
for command in {SHELTER_COMMANDS!r}:
    assert input() == command
'''
        with self.assertRaisesRegex(RuntimeError, "shelter fixture command sequence"):
            self.exercise_fixture(script, seed_shelter=True)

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

    def test_seeded_startup_requires_exact_restored_revision_and_count(self):
        script = f'''
print({SEEDED_START_MARKER!r})
print('Done (1s)! For help, type "help"')
assert input() == "save-all flush"
print("Saved the game")
assert input() == "stop"
print({STOP_MARKER!r})
'''
        self.assertIn(STOP_MARKER, self.exercise_fixture(script, start_marker=SEEDED_START_MARKER))
        wrong = f"print({(START_MARKER + ': zones=0, revision=0')!r})"
        with self.assertRaisesRegex(RuntimeError, "server and mod startup"):
            self.exercise_fixture(wrong, start_marker=SEEDED_START_MARKER)

    def test_revision_prefix_and_nonzero_reservation_suffix_are_rejected(self):
        wrong = f'''
print({(SEEDED_START_MARKER + "0")!r})
print('Done (1s)! For help, type "help"')
'''
        with self.assertRaisesRegex(RuntimeError, "server and mod startup"):
            self.exercise_fixture(wrong, start_marker=SEEDED_START_MARKER)
        script = f'''
print({START_MARKER!r})
print('Done (1s)! For help, type "help"')
assert input() == "save-all flush"
print("Saved the game")
assert input() == "stop"
print({(STOP_MARKER + "1")!r})
'''
        with self.assertRaisesRegex(RuntimeError, "balanced Living Realms shutdown"):
            self.exercise_fixture(script)

    def test_old_save_confirmation_cannot_pass_new_command(self):
        script = f'''
print("Saved the game")
print({START_MARKER!r})
print('Done (1s)! For help, type "help"')
assert input() == "save-all flush"
'''
        with self.assertRaisesRegex(RuntimeError, "save confirmation"):
            self.exercise_fixture(script)

    def test_partial_marker_is_not_a_complete_confirmation(self):
        script = f'''
import sys
print({START_MARKER!r})
print('Done (1s)! For help, type "help"')
assert input() == "save-all flush"
sys.stdout.write("Saved the game")
sys.stdout.flush()
'''
        with self.assertRaisesRegex(RuntimeError, "save confirmation"):
            self.exercise_fixture(script)

    def test_seeded_archive_must_remain_byte_identical(self):
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory) / "zones.lrzn"
            archive.write_bytes(b"fixture")
            expected = archive_digest(archive)
            verify_seeded_archive(archive, expected)
            archive.write_bytes(b"changed")
            with self.assertRaisesRegex(RuntimeError, "archive changed"):
                verify_seeded_archive(archive, expected)
            archive.unlink()
            with self.assertRaises(FileNotFoundError):
                verify_seeded_archive(archive, expected)

    def test_startup_timeout_terminates_process(self):
        with self.assertRaisesRegex(TimeoutError, "startup"):
            self.exercise_fixture("import time; time.sleep(60)", startup_timeout=0.2)

    def test_command_exit_status_is_not_supervisor_status(self):
        with tempfile.TemporaryDirectory() as directory:
            with isolated_process([sys.executable, "-c", "raise SystemExit(23)"],
                                  cwd=Path(directory), stdout=subprocess.DEVNULL,
                                  stderr=subprocess.DEVNULL) as process:
                self.assertEqual(23, process.wait(timeout=10))
                self.assertEqual(23, process.poll())
                self.assertEqual(23, process.returncode)

    def test_cleanup_includes_descendant_after_parent_exits(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            ready = root / "child-ready"
            escaped = root / "child-escaped"
            child = (
                "from pathlib import Path; import time; "
                f"Path({str(ready)!r}).touch(); time.sleep(8); "
                f"Path({str(escaped)!r}).touch()"
            )
            parent = (
                "import subprocess, sys, time; from pathlib import Path; "
                f"subprocess.Popen([sys.executable, '-c', {child!r}]); "
                f"p=Path({str(ready)!r}); "
                "exec('while not p.exists():\\n time.sleep(0.025)')"
            )
            with isolated_process([sys.executable, "-c", parent], cwd=root,
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) as process:
                self.assertEqual(0, process.wait(timeout=10))
                self.assertTrue(ready.exists())
            time.sleep(8.2)
            self.assertFalse(escaped.exists())

    def test_missing_eula_rejects_before_launch(self):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "not-created"
            with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                main(["fabric", "--report", str(report)])
            self.assertFalse(report.exists())


if __name__ == "__main__":
    unittest.main()
