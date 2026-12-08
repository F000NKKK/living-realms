"""Validate one spatial lifecycle process log; not a physical memory leak test."""
import argparse
from pathlib import Path
import re
import sys

MAX_LINE = 65536
MAX_ZONES = 100000
MAX_CYCLES = 100
PHASES = ("empty-registry", "populated", "after-workload", "closed-reachable", "released")
HEADER = re.compile(r"pid=([0-9]{1,20}) java=(\S{1,128}) zones=([0-9]{1,6}) cycles=([0-9]{1,3})")
ROW = re.compile(
    r"cycle=([0-9]{1,3}) phase=([a-z-]+) reserved=([0-9]{1,20}) "
    r"tokens=([0-9]{1,20}) peak=([0-9]{1,20}) heapUsed=([0-9]{1,20}) "
    r"heapCommitted=([0-9]{1,20}) nonHeapUsed=([0-9]{1,20})")


def analyze(lines, zones, cycles):
    if not (1 <= zones <= MAX_ZONES and 1 <= cycles <= MAX_CYCLES):
        raise ValueError("requested workload outside profile bounds")
    expected = [(0, "baseline")] + [
        (cycle, phase) for cycle in range(1, cycles + 1) for phase in PHASES
    ]
    header = False
    position = 0
    peak = 0
    capacity = None
    released_heap = []
    for number, line in enumerate(lines, 1):
        if len(line) > MAX_LINE:
            raise ValueError(f"line {number}: oversized line")
        if not line.startswith(("pid=", "cycle=")):
            continue
        if not line.endswith("\n"):
            raise ValueError(f"line {number}: incomplete evidence")
        record = line.rstrip("\r\n")
        if record.startswith("pid="):
            match = HEADER.fullmatch(record)
            if header or match is None:
                raise ValueError(f"line {number}: duplicate or malformed profile header")
            pid, _, actual_zones, actual_cycles = match.groups()
            if int(pid) <= 0 or (int(actual_zones), int(actual_cycles)) != (zones, cycles):
                raise ValueError(f"line {number}: workload mismatch")
            header = True
            continue
        match = ROW.fullmatch(record)
        if not header or match is None or position >= len(expected):
            raise ValueError(f"line {number}: unexpected profile record")
        cycle, phase, *numbers = match.groups()
        if (int(cycle), phase) != expected[position]:
            raise ValueError(f"line {number}: missing, duplicate or out-of-order phase")
        reserved, tokens, observed_peak, heap, committed, _ = map(int, numbers)
        if not (peak <= observed_peak and reserved <= observed_peak and heap <= committed):
            raise ValueError(f"line {number}: inconsistent accounting")
        if phase in ("baseline", "closed-reachable", "released"):
            if reserved != 0 or tokens != 0 or (phase == "baseline" and observed_peak != 0):
                raise ValueError(f"line {number}: nonzero logical baseline")
        else:
            if reserved <= 0 or tokens != 2:
                raise ValueError(f"line {number}: expected live index reservations")
            if capacity is None:
                capacity = reserved
            if reserved != capacity:
                raise ValueError(f"line {number}: changed index reservation")
        if capacity is not None and observed_peak != capacity:
            raise ValueError(f"line {number}: unexpected isolated peak")
        peak = observed_peak
        if phase == "released":
            released_heap.append(heap)
        position += 1
    if not header or position != len(expected):
        raise ValueError("missing complete spatial profile lifecycle")
    return {"zones": zones, "cycles": cycles, "peakLogicalBytes": peak,
            "releasedHeapUsedBytes": released_heap}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("--zones", type=int, required=True)
    parser.add_argument("--cycles", type=int, required=True)
    args = parser.parse_args(argv)
    try:
        with args.log.open(encoding="utf-8", errors="strict", newline="") as stream:
            result = analyze(iter(lambda: stream.readline(MAX_LINE + 1), ""), args.zones, args.cycles)
    except (OSError, ValueError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print(f"PASS logical spatial lifecycle: {result}")
    print("Heap samples are observations only; physical leak freedom and citizen scale are not verified.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
