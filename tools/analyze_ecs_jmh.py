#!/usr/bin/env python3
"""Summarize population ECS benchmarks without imposing noisy smoke timing gates."""
import argparse
import json
from pathlib import Path

from analyze_partition_jmh import metric

SIZES = (100, 1000, 10000, 100000)
BACKENDS = ("HEAP", "NATIVE")
METHODS = {
    "EcsScaleBenchmark": ("localReadSweep",),
    "EcsStorageScalingBenchmark": ("randomComponentRead", "warmLifecycle", "coldLifecycle", "structuralRoundTrip"),
    "EcsQueryBenchmark": ("directoryCount", "preparedCount", "preparedCopy", "traverse"),
    "EcsSystemBenchmark": ("directUpdate", "systemTick"),
    "EcsMigrationBenchmark": ("warmMigration", "coldMigration"),
    "EcsParallelWorkloadBenchmark": ("serialReduction", "parallelReduction", "publishAndReduce"),
}


def expected_cases():
    return {
        (f"{cls}.{method}", backend, size, workers)
        for cls, methods in METHODS.items() for method in methods
        for backend in BACKENDS for size in SIZES
        for workers in ((1, 4) if cls == "EcsParallelWorkloadBenchmark" else (0,))
    }


def summarize(rows, require_complete=False):
    expected = expected_cases()
    data = {}
    for row in rows:
        cls, method = row["benchmark"].split(".")[-2:]
        if cls not in METHODS:
            continue
        params = row["params"]
        key = (f"{cls}.{method}", params["backend"], int(params["entities"]), int(params.get("workers", 0)))
        if key not in expected or key in data:
            raise ValueError(f"Unknown or duplicate ECS benchmark: {key}")
        ns = metric(row["primaryMetric"], "ns/op")
        allocated = metric(row["secondaryMetrics"]["gc.alloc.rate.norm"], "B/op")
        if ns <= 0:
            raise ValueError(f"Nonpositive time: {key}")
        data[key] = (ns, allocated)
    if not data:
        raise ValueError("No ECS population benchmarks")
    if require_complete and data.keys() != expected:
        raise ValueError(f"Missing ECS benchmarks: {sorted(expected - data.keys())}")
    lines = [
        "# ECS population benchmark metrics", "",
        "Smoke results are diagnostic, not game ticks or sustained throughput.",
        "Allocation is JVM profiler output, not LRMS reservation or RSS.",
        "One operation covers the entire population; normalized values are not individual access latency.",
        "", "| Benchmark | Backend | Entities | Workers | ms/op | B/op | ns/population entity | B/population entity |",
        "|---|---|---:|---:|---:|---:|---:|---:|",
    ]
    for (name, backend, size, workers), (ns, allocated) in sorted(data.items()):
        lines.append(f"| {name} | {backend} | {size} | {workers or '-'} | {ns / 1e6:.6f} | {allocated:.2f} | {ns / size:.3f} | {allocated / size:.3f} |")
    lines += ["", f"Cases present: {len(data)}/{len(expected)}.", "",
              "Full-population count methods do not necessarily visit every entity.",
              "Parallel reductions include waits and merge; publishAndReduce additionally captures and copies input.",
              "Use controlled-host multi-fork measurements to confirm improvements.", ""]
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
