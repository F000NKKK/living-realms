#!/usr/bin/env python3
"""Summarize partition JMH metrics; smoke numbers are diagnostic, not release gates."""
import argparse
import json
import math
from pathlib import Path

SIZES = (1, 16, 64, 256, 1024)
BACKENDS = ("HEAP", "NATIVE")
CASES = (
    ("PartitionDistributionBenchmark.singleAttempt", ""),
    ("PartitionDistributionBenchmark.fullSweep", ""),
    ("PartitionBackpressureBenchmark.dispatchCycle", "GLOBAL_FULL"),
    ("PartitionBackpressureBenchmark.dispatchCycle", "WORKER_FULL"),
    ("PartitionBackpressureBenchmark.dispatchCycle", "ADMITTED_CYCLE"),
)


def metric(item, unit):
    value = item["score"]
    if item["scoreUnit"] != unit or not math.isfinite(value) or value < 0:
        raise ValueError(f"Invalid metric: {item}")
    return value


def summarize(rows, require_complete=False):
    data = {}
    for row in rows:
        name = ".".join(row["benchmark"].split(".")[-2:])
        if name not in {case[0] for case in CASES}:
            continue
        params = row["params"]
        case = (name, params.get("scenario", ""))
        backend, size = params["backend"], int(params["partitions"])
        key = (case, backend, size)
        if case not in CASES or backend not in BACKENDS or size not in SIZES or key in data:
            raise ValueError(f"Invalid or duplicate benchmark case: {key}")
        ns = metric(row["primaryMetric"], "ns/op")
        allocated = metric(row["secondaryMetrics"]["gc.alloc.rate.norm"], "B/op")
        if ns <= 0:
            raise ValueError(f"Nonpositive elapsed time: {key}")
        data[key] = (ns, allocated)
    expected = {(case, backend, size) for case in CASES for backend in BACKENDS for size in SIZES}
    if require_complete and data.keys() != expected:
        raise ValueError(f"Missing benchmark cases: {sorted(expected - data.keys())}")
    if not data:
        raise ValueError("No partition benchmark rows found")

    lines = [
        "# Partition workload distribution metrics",
        "",
        "Smoke results are diagnostic only. Use focused multi-fork measurements for comparisons.",
        "ADMITTED_CYCLE includes worker handoff, waiting, validation and reaping; other modes do not.",
        "Allocation is JVM GC-profiler B/op, not total LRMS/native allocation.",
        "",
        "| Case | Backend | Partitions | ns/op | B/op | ns/op vs 1 | B/op vs 1 |",
        "|---|---|---:|---:|---:|---:|---:|",
    ]
    for (case, backend, size), (ns, allocated) in sorted(data.items()):
        baseline = data.get((case, backend, 1))
        ns_ratio = f"{ns / baseline[0]:.2f}x" if baseline else "n/a"
        bytes_ratio = f"{allocated / baseline[1]:.2f}x" if baseline and baseline[1] > 0 else "n/a"
        name = case[0].split(".")[-1] + (f"/{case[1]}" if case[1] else "")
        lines.append(f"| {name} | {backend} | {size} | {ns:.2f} | {allocated:.2f} | {ns_ratio} | {bytes_ratio} |")
    lines += ["", f"Cases present: {len(data)}/{len(expected)}.", "",
              "Compare singleAttempt growth with fullSweep to isolate the additional traversal/output cost.",
              "GLOBAL_FULL measures the deferred cursor path; WORKER_FULL includes executor rejection and budget rollback.",
              "No timing thresholds are imposed on shared CI runners.", ""]
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--require-complete", action="store_true")
    args = parser.parse_args()
    report = summarize(json.loads(args.input.read_text()), args.require_complete)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(report)
    print(report)


if __name__ == "__main__":
    main()
