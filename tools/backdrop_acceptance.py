"""Check logical backdrop LRMS balance in one complete client log, not physical VRAM."""
import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import sys

MAX_BYTES = 64 * 1024 * 1024
MAX_LINE = 64 * 1024
EVENT = re.compile(
    r"Backdrop targets (allocated|retired) \[LRMS reservedBytes=([0-9]{1,20}), "
    r"peakBytes=([0-9]{1,20}), activeReservations=([0-9]{1,20}), "
    r"rendererReservedBytes=([0-9]{1,20})\]$")
FAILURES = (
    "Backdrop disabled after render failure",
    "Backdrop shutdown fence timed out",
    "Backdrop shutdown could not confirm resource release",
)


@dataclass(frozen=True)
class Evidence:
    cycles: int
    peak_bytes: int


def analyze(lines, minimum_cycles=1):
    if minimum_cycles < 1:
        raise ValueError("minimum cycles must be positive")
    active = False
    cycles = 0
    peak = 0
    for number, line in enumerate(lines, 1):
        if len(line) > MAX_LINE:
            raise ValueError(f"line {number}: oversized log line")
        if any(marker in line for marker in FAILURES):
            raise ValueError(f"line {number}: backdrop GPU failure or uncertain shutdown")
        if "Backdrop targets allocated" not in line and "Backdrop targets retired" not in line:
            continue
        if not line.endswith("\n"):
            raise ValueError(f"line {number}: incomplete lifecycle record")
        match = EVENT.search(line.rstrip("\r\n"))
        if match is None:
            raise ValueError(f"line {number}: malformed lifecycle record")
        kind, reserved, observed_peak, count, renderer = match.groups()
        reserved, observed_peak, count, renderer = map(int, (reserved, observed_peak, count, renderer))
        if not (peak <= observed_peak <= MAX_BYTES and reserved <= observed_peak):
            raise ValueError(f"line {number}: invalid or decreasing aggregate peak")
        peak = observed_peak
        if kind == "allocated":
            if active or reserved == 0 or count != 1 or renderer != reserved:
                raise ValueError(f"line {number}: overlapping or invalid allocation")
            active = True
        else:
            if not active or reserved != 0 or count != 0 or renderer != 0:
                raise ValueError(f"line {number}: unmatched or unbalanced retirement")
            active = False
            cycles += 1
    if active:
        raise ValueError("log ends with outstanding allocation")
    if cycles < minimum_cycles:
        raise ValueError(f"expected at least {minimum_cycles} complete cycles, observed {cycles}")
    return Evidence(cycles, peak)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path, help="complete log of one client process")
    parser.add_argument("--minimum-cycles", type=int, default=1)
    args = parser.parse_args(argv)
    try:
        # Bounded reads, including malformed files without line separators.
        with args.log.open(encoding="utf-8", errors="strict", newline="") as stream:
            evidence = analyze(iter(lambda: stream.readline(MAX_LINE + 1), ""), args.minimum_cycles)
    except (OSError, ValueError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print(f"PASS logical backdrop balance: cycles={evidence.cycles}, peakBytes={evidence.peak_bytes}")
    print("Physical VRAM, actual rendering, backend identity and scenario completion are not verified.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
