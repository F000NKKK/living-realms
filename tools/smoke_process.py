"""Own an isolated diagnostic subprocess tree on each supported OS."""
import contextlib
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time

TERMINATE_SECONDS = 5
GATE_SECONDS = 30


def _cleanup_posix(process):
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(process.pid, sig)
        except ProcessLookupError:
            break
        if sig == signal.SIGTERM:
            try:
                process.wait(timeout=TERMINATE_SECONDS)
            except subprocess.TimeoutExpired:
                continue
            try:
                os.killpg(process.pid, 0)
            except ProcessLookupError:
                break
    process.wait(timeout=TERMINATE_SECONDS)


@contextlib.contextmanager
def isolated_process(command, **kwargs):
    if os.name == "posix":
        process = subprocess.Popen(command, start_new_session=True, **kwargs)
        try:
            yield process
        finally:
            _cleanup_posix(process)
        return
    if os.name != "nt":
        raise RuntimeError("Unsupported subprocess isolation host")
    from smoke_windows_job import WindowsJob

    # Start a gated Python launcher, not Gradle itself. It cannot spawn a JVM
    # until assigned to our non-inheritable kill-on-close Job Object.
    with tempfile.TemporaryDirectory(prefix="lr-smoke-gate-") as directory, WindowsJob() as job:
        gate = Path(directory) / "start"
        launcher = [sys.executable, "-u", str(Path(__file__).resolve()), str(gate), *command]
        process = subprocess.Popen(launcher, **kwargs)
        try:
            job.assign(process.pid)
            gate.touch()
            yield process
        finally:
            try:
                job.close()
            finally:
                # Also handle assignment failure before the gate opens.
                if process.poll() is None:
                    process.kill()
                process.wait(timeout=TERMINATE_SECONDS)


def _launch(gate, command):
    deadline = time.monotonic() + GATE_SECONDS
    while not Path(gate).exists():
        if time.monotonic() >= deadline:
            return 125
        time.sleep(0.025)
    return subprocess.call(command)


if __name__ == "__main__":
    sys.exit(_launch(sys.argv[1], sys.argv[2:]))
