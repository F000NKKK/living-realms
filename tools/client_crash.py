#!/usr/bin/env python3
"""Read-only, bounded collection of development client crash evidence."""
import argparse
from datetime import datetime, timezone
from pathlib import Path
import subprocess

LOADERS = ("fabric", "neoforge", "forge")
MAX_LOG_BYTES = 192 * 1024
MAX_CRASH_BYTES = 128 * 1024


def timestamp(path):
    return datetime.fromtimestamp(path.stat().st_mtime, timezone.utc).isoformat()


def excerpt(path, limit, tail):
    with path.open("rb") as stream:
        size = path.stat().st_size
        if tail and size > limit:
            stream.seek(size - limit)
        data = stream.read(limit)
    text = data.decode("utf-8", errors="replace")
    if size <= limit:
        return text
    if tail:
        _, separator, rest = text.partition("\n")
        return "[earlier bytes omitted]\n" + (rest if separator else text)
    return text + "\n[later bytes omitted]\n"


def collect(run, loader, revision):
    log = run / "logs" / "latest.log"
    crashes = run / "crash-reports"
    candidates = sorted(
        (path for path in crashes.glob("crash-*.txt") if path.is_file()),
        key=lambda path: (path.stat().st_mtime_ns, path.name),
        reverse=True,
    )
    lines = ["Living Realms client crash evidence", "Loader: " + loader,
             "Checkout HEAD (not proof of running build): " + revision]
    if log.is_file():
        lines.extend(["Latest log modified (UTC): " + timestamp(log),
                      "\n=== latest.log (tail) ===", excerpt(log, MAX_LOG_BYTES, True)])
    else:
        lines.append("No logs/latest.log found.")
    if candidates:
        crash = candidates[0]
        lines.extend(["\nNewest crash report: " + crash.name,
                      "Crash report modified (UTC): " + timestamp(crash)])
        if log.is_file() and crash.stat().st_mtime_ns < log.stat().st_mtime_ns:
            lines.append("The report predates the last log write; it may belong to another run.")
        lines.extend(["=== crash report (head) ===", excerpt(crash, MAX_CRASH_BYTES, False)])
    else:
        lines.append("No crash report found.")
    return "\n".join(lines) + "\n", log.is_file() or bool(candidates)


def checkout_revision(root):
    try:
        result = subprocess.run(["git", "rev-parse", "HEAD"], cwd=root,
                                capture_output=True, text=True, timeout=5, check=True)
        return result.stdout.strip()
    except (OSError, subprocess.SubprocessError):
        return "unknown"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("loader", choices=LOADERS)
    parser.add_argument("--run-dir", type=Path, help="Override the loader development run directory.")
    parser.add_argument("--output", type=Path, required=True, help="New report file (will not overwrite).")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    run = args.run_dir if args.run_dir is not None else root / "platform" / "launchers" / args.loader / "run"
    report, found = collect(run, args.loader, checkout_revision(root))
    if not found:
        parser.exit(1, "No client evidence found; check --run-dir and launch the game first.\n")
    try:
        with args.output.open("x", encoding="utf-8") as output:
            output.write(report)
    except OSError as failure:
        parser.exit(1, str(failure) + "\n")
    print("Report written locally. Review private paths, usernames, addresses and tokens before sharing.")


if __name__ == "__main__":
    main()
