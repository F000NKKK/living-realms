#!/usr/bin/env python3
"""Check spatial query matrix and compare the indexed path against a linear reference."""
import argparse
import json
from pathlib import Path

from analyze_partition_jmh import metric

EXPECTED = {(method, area, size) for method in ("indexed", "bruteForce")
            for area in ("LOCAL", "WIDE") for size in (100, 1000, 10000)}


def summarize(rows):
    data = {}
    for row in rows:
        cls, method = row["benchmark"].split(".")[-2:]
        if cls != "SpatialQueryBenchmark":
            continue
        key = (method, row["params"]["area"], int(row["params"]["zones"]))
        if key not in EXPECTED or key in data:
            raise ValueError(f"Unknown or duplicate spatial case: {key}")
        ns = metric(row["primaryMetric"], "ns/op")
        if ns <= 0:
            raise ValueError(f"Nonpositive elapsed time: {key}")
        data[key] = (ns, metric(row["secondaryMetrics"]["gc.alloc.rate.norm"], "B/op"))
    if data.keys() != EXPECTED:
        raise ValueError(f"Missing spatial cases: {sorted(EXPECTED - data.keys())}")
    lines = ["# Spatial query metrics", "",
             "Local queries use the chunk index; wide queries use the bounded scan fallback.",
             "Smoke ratios are diagnostic, not latency guarantees.", "",
             "| Area | Zones | Indexed ns/op | Scan ns/op | Indexed B/op | Scan B/op | Scan/index |",
             "|---|---:|---:|---:|---:|---:|---:|"]
    for area in ("LOCAL", "WIDE"):
        for size in (100, 1000, 10000):
            indexed = data[("indexed", area, size)]
            scan = data[("bruteForce", area, size)]
            lines.append(f"| {area} | {size} | {indexed[0]:.2f} | {scan[0]:.2f} | "
                         f"{indexed[1]:.2f} | {scan[1]:.2f} | {scan[0] / indexed[0]:.2f}x |")
    return "\n".join(lines + ["", f"Cases present: {len(data)}/{len(EXPECTED)}.", ""])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    report = summarize(json.loads(args.input.read_text()))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(report)
    print(report)


if __name__ == "__main__":
    main()
