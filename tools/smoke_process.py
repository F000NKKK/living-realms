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


class _PosixCommand:
    """Expose the command exit status without reaping its process-group leader."""

    def __init__(self, supervisor, status, command):
        self._supervisor = supervisor
        self._status = status
        self._command = command
        self.stdin = supervisor.stdin
        self.returncode = None

    def poll(self):
        if self.returncode is not None:
            return self.returncode
        if self._supervisor.poll() is not None:
            raise RuntimeError("POSIX supervisor exited before group cleanup")
        try:
            self.returncode = int(self._status.read_text(encoding="ascii"))
        except FileNotFoundError:
            pass
        return self.returncode

    def wait(self, timeout=None):
        deadline = None if timeout is None else time.monotonic() + timeout
        while self.poll() is None:
            if deadline is not None and time.monotonic() >= deadline:
                raise subprocess.TimeoutExpired(self._command, timeout)
            time.sleep(0.025)
        return self.returncode


@contextlib.contextmanager
def _isolated_posix(command, **kwargs):
    # Keep the group leader alive even after the command exits. In particular,
    # do not target a reaped leader's potentially recycled PID on macOS.
    with tempfile.TemporaryDirectory(prefix="lr-smoke-status-") as directory:
        status = Path(directory) / "exit"
        launcher = [sys.executable, "-u", str(Path(__file__).resolve()),
                    "--posix-supervisor", str(status), *command]
        supervisor = subprocess.Popen(launcher, start_new_session=True, **kwargs)
        process = _PosixCommand(supervisor, status, command)
        try:
            yield process
        finally:
            # The normal server path has already sent save and stop and checked
            # the command status. On failures discard the disposable process
            # tree immediately; never signal an already-reaped leader's PID.
            if supervisor.poll() is not None:
                raise RuntimeError("POSIX supervisor exited before group cleanup")
            os.killpg(supervisor.pid, signal.SIGKILL)
            supervisor.wait(timeout=TERMINATE_SECONDS)


@contextlib.contextmanager
def isolated_process(command, **kwargs):
    if os.name == "posix":
        with _isolated_posix(command, **kwargs) as process:
            yield process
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


def _supervise_posix(status, command):
    # Atomic publication ensures poll() cannot observe a partial exit code.
    path = Path(status)
    temporary = path.with_suffix(".tmp")
    try:
        result = subprocess.call(command)
    except OSError as error:
        print(f"Cannot launch smoke command: {error}", file=sys.stderr, flush=True)
        result = 127
    temporary.write_text(str(result), encoding="ascii")
    temporary.replace(path)
    # Remain the session/group leader until the harness terminates the group.
    while True:
        signal.pause()


if __name__ == "__main__":
    if sys.argv[1] == "--posix-supervisor":
        _supervise_posix(sys.argv[2], sys.argv[3:])
    else:
        sys.exit(_launch(sys.argv[1], sys.argv[2:]))
