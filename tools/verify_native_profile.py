"""Validate phase-aligned OS resident-memory and HotSpot NMT files; no leak conclusion."""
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


def resident(read, host, prefix):
    if host == "linux":
        smaps = read(".smaps.txt")
        rss = re.findall(r"^Rss:\s+([0-9]+) kB\s*$", smaps, re.MULTILINE)
        pss = re.findall(r"^Pss:\s+([0-9]+) kB\s*$", smaps, re.MULTILINE)
        if len(rss) != 1 or len(pss) != 1 or not 0 <= int(pss[0]) <= int(rss[0]):
            raise ValueError(f"invalid RSS/PSS: {prefix}")
        return int(rss[0]), int(pss[0])
    suffix = ".rss-kib.txt" if host == "macos" else ".working-set-bytes.txt"
    raw = read(suffix).strip()
    if not re.fullmatch(r"[0-9]{1,20}", raw) or int(raw) <= 0:
        raise ValueError(f"invalid resident memory: {prefix}")
    value = int(raw)
    if host == "windows":
        # WorkingSet64 is bytes; round up to KiB, do not report PSS.
        value = (value + 1023) // 1024
    return value, None


def verify(directory, cycles, host="linux"):
    if host not in ("linux", "windows", "macos"):
        raise ValueError("unsupported profiling host")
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

        rss, pss = resident(read, host, prefix)
        summary = TOTAL.findall(read(".nmt.txt"))
        if len(summary) != 1 or not 0 <= int(summary[0][1]) <= int(summary[0][0]):
            raise ValueError(f"invalid NMT summary: {prefix}")
        if cycle == 0:
            if not {"Baseline taken", "Baseline succeeded"}.intersection(read(".baseline.txt").splitlines()):
                raise ValueError("NMT baseline not confirmed")
        elif len(TOTAL.findall(read(".diff.txt"))) != 1:
            raise ValueError(f"invalid NMT diff: {prefix}")
        observations.append((prefix, rss, pss, *map(int, summary[0])))
    if {path.name for path in directory.iterdir()} != expected:
        raise ValueError("unexpected files in native evidence directory")
    return observations


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--cycles", type=int, required=True)
    parser.add_argument("--os", choices=("linux", "windows", "macos"), default="linux")
    args = parser.parse_args(argv)
    try:
        observations = verify(args.directory, args.cycles, args.os)
    except (OSError, ValueError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    metric = "working_set" if args.os == "windows" else "RSS"
    print(f"phase {metric}_KiB PSS_KiB NMT_reserved_KiB NMT_committed_KiB")
    for row in observations:
        print(*(value if value is not None else "N/A" for value in row))
    print("PASS phase-aligned native evidence completeness; physical leak freedom is not verified.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
