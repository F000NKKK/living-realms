#!/usr/bin/env python3
"""POSIX isolated dedicated-server smoke; never changes the ordinary run directory."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time

LOADERS = ("fabric", "neoforge", "forge")
START_MARKER = "Living Realms world session started"
SEEDED_START_MARKER = START_MARKER + ": zones=2, revision=3"
EMPTY_START_MARKER = START_MARKER + ": zones=0, revision=0"
ARCHIVE_NAME = "livingrealms-zones.lrzn"
SEED_MARKER = "Living Realms zone fixture verified: zones=2, revision=3"
STOP_MARKER = "Living Realms world session stopped: reservedBytes=0, activeReservations=0"
READY = re.compile(r'Done \([0-9.]+s\)! For help, type "help"')
SAVE_MARKER = "Saved the game"
POLL_SECONDS = 0.1
TERMINATE_SECONDS = 5
PROPERTIES = (
    "server-ip=127.0.0.1\n"
    "server-port=0\n"
    "online-mode=true\n"
    "enable-rcon=false\n"
    "enable-query=false\n"
    "level-name=smoke-world\n"
    "level-type=minecraft:flat\n"
    "generate-structures=false\n"
    "view-distance=2\n"
    "simulation-distance=2\n"
)


def wait_for(process, transcript, predicate, timeout, description):
    """Read an append-only file, with a bounded retained tail and a monotonic deadline."""
    deadline = time.monotonic() + timeout
    with transcript.open("r", encoding="utf-8", errors="replace") as log:
        tail = ""
        while True:
            tail += log.read(65536)
            if predicate(tail):
                return
            tail = tail[-65536:]
            if process.poll() is not None:
                # The writer has exited; consume any remaining output before failing.
                while chunk := log.read(65536):
                    tail += chunk
                    if predicate(tail):
                        return
                    tail = tail[-65536:]
                raise RuntimeError(f"Exited before {description}: {process.returncode}")
            if time.monotonic() >= deadline:
                raise TimeoutError(f"Timed out waiting for {description}")
            time.sleep(POLL_SECONDS)


def cleanup(process):
    """Signal the private process group, including child JVMs, on every exit path."""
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
            # The Gradle parent may have exited while a child still owns the group.
            try:
                os.killpg(process.pid, 0)
            except ProcessLookupError:
                break
    process.wait(timeout=TERMINATE_SECONDS)


def send(process, command):
    process.stdin.write(command + "\n")
    process.stdin.flush()


def exercise(command, checkout, transcript, startup_timeout, shutdown_timeout, start_marker=START_MARKER):
    """Launch the real command (or a fixture in unit tests), save and stop."""
    with transcript.open("w", encoding="utf-8") as output:
        process = subprocess.Popen(command, cwd=checkout, stdin=subprocess.PIPE,
                                   stdout=output, stderr=subprocess.STDOUT,
                                   text=True, start_new_session=True)
        try:
            # Remember the two readiness markers independently even across log chunks.
            seen = set()

            def ready(text):
                if start_marker in text:
                    seen.add("mod")
                if READY.search(text):
                    seen.add("server")
                return len(seen) == 2

            wait_for(process, transcript, ready, startup_timeout, "server and mod startup")
            send(process, "save-all flush")
            wait_for(process, transcript, lambda text: SAVE_MARKER in text,
                     shutdown_timeout, "save confirmation")
            send(process, "stop")
            wait_for(process, transcript, lambda text: STOP_MARKER in text,
                     shutdown_timeout, "balanced Living Realms shutdown")
            if process.wait(timeout=shutdown_timeout) != 0:
                raise RuntimeError(f"Server command exited with {process.returncode}")
        finally:
            try:
                cleanup(process)
            finally:
                process.stdin.close()


def seed_archive(checkout, archive, transcript, timeout):
    archive.parent.mkdir(parents=True, exist_ok=True)
    command = ["./gradlew", "-Pplatforms=none",
               f"-PserverSmokeArchive={archive}",
               ":platform:minecraft-common:seedServerSmokeZones", "--no-daemon", "--console=plain"]
    with transcript.open("w", encoding="utf-8") as output:
        process = subprocess.Popen(command, cwd=checkout, stdout=output,
                                   stderr=subprocess.STDOUT, start_new_session=True)
        try:
            wait_for(process, transcript, lambda text: SEED_MARKER in text,
                     timeout, "nonempty zone fixture")
            if process.wait(timeout=timeout) != 0:
                raise RuntimeError(f"Fixture generator exited with {process.returncode}")
        finally:
            cleanup(process)
    return archive_digest(archive)


def archive_digest(archive):
    with archive.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_seeded_archive(archive, expected):
    if archive_digest(archive) != expected:
        raise RuntimeError("Seeded zone archive changed during read-only server smoke")


def run_smoke(repo, loader, experimental, report, startup_timeout, shutdown_timeout, seed_zones=False):
    """Clone only committed sources; the temporary clone owns every generated game file."""
    report.mkdir(parents=True, exist_ok=False)
    commit = subprocess.check_output(["git", "-C", str(repo), "rev-parse", "HEAD"],
                                     text=True).strip()
    (report / "run.txt").write_text(
        f"commit={commit}\nloader={loader}\nexperimental={str(experimental).lower()}\nseed_zones={str(seed_zones).lower()}\n",
        encoding="utf-8")
    with tempfile.TemporaryDirectory(prefix="livingrealms-server-smoke-") as directory:
        checkout = Path(directory) / "checkout"
        subprocess.run(["git", "clone", "--quiet", "--shared", "--no-checkout",
                        str(repo), str(checkout)], check=True)
        subprocess.run(["git", "-C", str(checkout), "checkout", "--quiet", "--detach",
                        commit], check=True)
        run = checkout / "platform" / loader / "run"
        run.mkdir(parents=True, exist_ok=False)
        (run / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (run / "server.properties").write_text(PROPERTIES, encoding="utf-8")
        command = ["./gradlew", f"-Pplatforms={loader}", "-Plivingrealms.serverSmoke=true",
                   f"-Plivingrealms.experimental={str(experimental).lower()}",
                   f":platform:{loader}:runServer", "--no-daemon", "--console=plain"]
        try:
            archive = run / "smoke-world" / ARCHIVE_NAME
            expected = seed_archive(checkout, archive, report / "seed.log", startup_timeout) if seed_zones else None
            if seed_zones:
                (report / "zone-sha256.txt").write_text(expected + "\n", encoding="utf-8")
            for cycle in (1, 2):
                exercise(command, checkout, report / f"cycle-{cycle}.log",
                         startup_timeout, shutdown_timeout,
                         SEEDED_START_MARKER if seed_zones else EMPTY_START_MARKER)
                if seed_zones:
                    verify_seeded_archive(archive, expected)
                if not (run / "smoke-world" / "level.dat").is_file():
                    raise RuntimeError("Expected world level.dat was not saved in isolated run directory")
                print(f"{loader}: cycle {cycle} passed", flush=True)
        finally:
            for name in ("logs", "crash-reports"):
                source = run / name
                if source.is_dir():
                    shutil.copytree(source, report / name)
        (report / "PASS").write_text("Both server startup/save/stop cycles completed.\n",
                                     encoding="utf-8")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("loader", choices=LOADERS)
    parser.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--report", type=Path, required=True, help="New directory for evidence")
    parser.add_argument("--accept-eula", action="store_true",
                        help="You have read and agree to https://www.minecraft.net/eula")
    parser.add_argument("--experimental", action="store_true")
    parser.add_argument("--seed-zones", action="store_true", help="Restore two real test-only seeded zones")
    parser.add_argument("--startup-timeout", type=int, default=900)
    parser.add_argument("--shutdown-timeout", type=int, default=120)
    args = parser.parse_args(argv)
    if os.name != "posix":
        parser.error("Smoke harness currently requires POSIX process groups")
    if not args.accept_eula:
        parser.error("Read the Minecraft EULA and explicitly pass --accept-eula")
    if min(args.startup_timeout, args.shutdown_timeout) <= 0:
        parser.error("Timeouts must be positive")
    run_smoke(args.repo.resolve(), args.loader, args.experimental, args.report.resolve(),
              args.startup_timeout, args.shutdown_timeout, args.seed_zones)


if __name__ == "__main__":
    main()
