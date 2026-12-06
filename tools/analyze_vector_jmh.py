#!/usr/bin/env python3
"""Compare optional Vector API kernels with the scalar reference."""
import argparse
import json
from pathlib import Path

from analyze_partition_jmh import metric

METHODS = ("add", "integrate")
BACKENDS = ("HEAP", "NATIVE")
SIZES = (100, 1000, 10000, 100000)
KERNELS = ("SCALAR", "VECTOR")
EXPECTED = {(method, backend, size, kernel)
            for method in METHODS for backend in BACKENDS
            for size in SIZES for kernel in KERNELS}


def summarize(rows, require_complete=False):
    data = {}
    for row in rows:
        cls, method = row["benchmark"].split(".")[-2:]
        if cls != "VectorFloatBenchmark":
            continue
        params = row["params"]
        key = (method, params["backend"], int(params["entities"]), params["kernel"])
        if key not in EXPECTED or key in data:
            raise ValueError(f"Unknown or duplicate SIMD case: {key}")
        elapsed = metric(row["primaryMetric"], "ns/op")
        allocated = metric(row["secondaryMetrics"]["gc.alloc.rate.norm"], "B/op")
        if elapsed <= 0:
            raise ValueError(f"Nonpositive elapsed time: {key}")
        data[key] = (elapsed, allocated)
    if not data:
        raise ValueError("No SIMD benchmark rows")
    if require_complete and data.keys() != EXPECTED:
        raise ValueError(f"Missing SIMD cases: {sorted(EXPECTED - data.keys())}")
    lines = [
        "# Scalar and optional SIMD float kernels", "",
        "One operation updates the whole live population. Allocation is JVM profiler B/op.",
        "Speedup = scalar ns/op divided by vector ns/op; above 1 favors vector.",
        "Smoke results are diagnostic, not release thresholds or a gameplay TPS claim.", "",
        "| Method | Backend | Entities | Scalar ns/op | Vector ns/op | Scalar B/op | Vector B/op | Speedup |",
        "|---|---|---:|---:|---:|---:|---:|---:|",
    ]

    def fmt(value, index):
        return f"{value[index]:.2f}" if value else "n/a"

    for method, backend, size in sorted({key[:3] for key in data}):
        scalar = data.get((method, backend, size, "SCALAR"))
        vector = data.get((method, backend, size, "VECTOR"))
        speedup = f"{scalar[0] / vector[0]:.2f}x" if scalar and vector else "n/a"
        lines.append(f"| {method} | {backend} | {size} | {fmt(scalar, 0)} | {fmt(vector, 0)} | "
                     f"{fmt(scalar, 1)} | {fmt(vector, 1)} | {speedup} |")
    lines += ["", f"Cases present: {len(data)}/{len(EXPECTED)}.", "",
              "Use jmhVector with matched hardware, JVM flags and multi-fork measurements before opting in.",
              "Vector species and actual machine instructions depend on the JVM and CPU.", ""]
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
