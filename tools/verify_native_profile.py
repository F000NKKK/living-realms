"""Validate phase-aligned Linux RSS/PSS and HotSpot NMT files; no leak conclusion."""
import argparse
from pathlib import Path
import re
import sys

from analyze_spatial_profile import MAX_CYCLES, PHASES

MAX_REPORT_BYTES = 1024 * 1024
TOTAL = re.compile(r"^[ \t]*Total: reserved=([0-9]+)KB(?:\s*[+-][0-9]+KB)?, committed=([0-9]+)KB(?:\s*[+-][0-9]+KB)?\s*$", re.MULTILINE)


def read_report(path):
    if not path.is_file() or path.is_symlink() or path.stat().st_size > MAX_REPORT_BYTES:
        raise ValueError(f"missing or invalid report: {path.name}")
    with path.open("rb") as stream:
        raw = stream.read(MAX_REPORT_BYTES + 1)
    if len(raw) > MAX_REPORT_BYTES:
        raise ValueError(f"oversized report: {path.name}")
    return raw.decode("utf-8")


def verify(directory, cycles):
    if not 1 <= cycles <= MAX_CYCLES:
        raise ValueError("invalid cycle count")
    phases = [(0, "baseline")] + [(cycle, phase) for cycle in range(1, cycles + 1) for phase in PHASES]
    expected = set()
    observations = []
    for cycle, phase in phases:
        prefix = f"cycle-{cycle}-{phase}"
        def read(suffix):
            name = prefix + suffix
            expected.add(name)
            return read_report(directory / name)

        smaps = read(".smaps.txt")
        rss = re.findall(r"^Rss:\s+([0-9]+) kB\s*$", smaps, re.MULTILINE)
        pss = re.findall(r"^Pss:\s+([0-9]+) kB\s*$", smaps, re.MULTILINE)
        if len(rss) != 1 or len(pss) != 1 or not 0 <= int(pss[0]) <= int(rss[0]):
            raise ValueError(f"invalid RSS/PSS: {prefix}")
        summary = TOTAL.findall(read(".nmt.txt"))
        if len(summary) != 1 or not 0 <= int(summary[0][1]) <= int(summary[0][0]):
            raise ValueError(f"invalid NMT summary: {prefix}")
        if cycle == 0:
            if not {"Baseline taken", "Baseline succeeded"}.intersection(read(".baseline.txt").splitlines()):
                raise ValueError("NMT baseline not confirmed")
        elif len(TOTAL.findall(read(".diff.txt"))) != 1:
            raise ValueError(f"invalid NMT diff: {prefix}")
        observations.append((prefix, int(rss[0]), int(pss[0]), *map(int, summary[0])))
    if {path.name for path in directory.iterdir()} != expected:
        raise ValueError("unexpected files in native evidence directory")
    return observations


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--cycles", type=int, required=True)
    args = parser.parse_args(argv)
    try:
        observations = verify(args.directory, args.cycles)
    except (OSError, ValueError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print("phase RSS_KiB PSS_KiB NMT_reserved_KiB NMT_committed_KiB")
    for row in observations:
        print(*row)
    print("PASS phase-aligned native evidence completeness; physical leak freedom is not verified.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
