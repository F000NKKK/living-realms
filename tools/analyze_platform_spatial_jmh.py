#!/usr/bin/env python3
"""Validate the platform spatial JMH matrix and report comparable operation costs."""
import argparse
import json
from pathlib import Path

from analyze_partition_jmh import metric

QUERY = "SpatialIndexBenchmark"
CAPTURE = "OverlayCaptureBenchmark"
PIPELINE = "OverlayPipelineBenchmark"
AREAS = ("local", "empty", "broad")
QUERY_SIZES = (256, 1024)
CAPTURE_SIZES = (4, 64, 256, 1024)
OUTLINE_SIZES = (1, 5)
PIPELINE_METHODS = ("encode", "decode", "rebuildGeometry", "unchangedFrame",
                    "changedFrame", "partialFrame", "nativeProjectionPartial",
                    "particleFallbackGeometry")
EXPECTED = (
    {(QUERY, area + kind + "Checksum", size)
     for area in AREAS for kind in ("Ordered", "Visitor") for size in QUERY_SIZES}
    | {(QUERY, area + "Query", size) for area in AREAS for size in QUERY_SIZES}
    | {(CAPTURE, method, size) for method in ("capture", "captureWithTarget")
       for size in CAPTURE_SIZES}
    | {(PIPELINE, method, size) for method in PIPELINE_METHODS for size in OUTLINE_SIZES}
)
PARAMETERS = {QUERY: "zones", CAPTURE: "ownedCandidates", PIPELINE: "outlines"}


def summarize(rows):
    data = {}
    for row in rows:
        cls, method = row["benchmark"].split(".")[-2:]
        if cls not in PARAMETERS:
            continue
        key = (cls, method, int(row["params"][PARAMETERS[cls]]))
        if key not in EXPECTED or key in data:
            raise ValueError(f"Unknown or duplicate spatial platform case: {key}")
        ns = metric(row["primaryMetric"], "ns/op")
        if ns <= 0:
            raise ValueError(f"Nonpositive elapsed time: {key}")
        data[key] = (ns, metric(row["secondaryMetrics"]["gc.alloc.rate.norm"], "B/op"))
    if data.keys() != EXPECTED:
        raise ValueError(f"Missing spatial platform cases: {sorted(EXPECTED - data.keys())}")

    lines = ["# Platform spatial metrics", "",
             "Allocation is JVM allocation traffic, not retained heap or LRMS capacity.",
             "Compare controlled same-host runs; smoke timings are diagnostic only.",
             "Broad checksum queries use the bounded scan fallback.",
             "Native projection uses a synthetic wrapper, not Minecraft native objects.",
             "",
             "| Area | Zones | Ordered ns/op | Visitor ns/op | Ordered B/op | Visitor B/op | Ordered/visitor time |",
             "|---|---:|---:|---:|---:|---:|---:|"]
    for area in AREAS:
        for size in QUERY_SIZES:
            ordered = data[(QUERY, area + "OrderedChecksum", size)]
            visitor = data[(QUERY, area + "VisitorChecksum", size)]
            lines.append(f"| {area} | {size} | {ordered[0]:.2f} | {visitor[0]:.2f} | "
                         f"{ordered[1]:.2f} | {visitor[1]:.2f} | {ordered[0] / visitor[0]:.2f}x |")
    lines += ["", "| Area | Zones | List query ns/op | List query B/op |",
              "|---|---:|---:|---:|"]
    for area in AREAS:
        for size in QUERY_SIZES:
            ns, allocated = data[(QUERY, area + "Query", size)]
            lines.append(f"| {area} | {size} | {ns:.2f} | {allocated:.2f} |")
    lines += ["", "| Owned visible candidates | Total zones | Capture ns/op | Target ns/op | Capture B/op | Target B/op |",
              "|---:|---:|---:|---:|---:|---:|"]
    for size in CAPTURE_SIZES:
        capture = data[(CAPTURE, "capture", size)]
        target = data[(CAPTURE, "captureWithTarget", size)]
        lines.append(f"| {size} | {size * 3} | {capture[0]:.2f} | {target[0]:.2f} | "
                     f"{capture[1]:.2f} | {target[1]:.2f} |")
    lines += ["", "| Pipeline | Outlines | ns/op | B/op |", "|---|---:|---:|---:|"]
    for method in PIPELINE_METHODS:
        for size in OUTLINE_SIZES:
            ns, allocated = data[(PIPELINE, method, size)]
            lines.append(f"| {method} | {size} | {ns:.2f} | {allocated:.2f} |")
    return "\n".join(lines + ["", f"Cases present: {len(data)}/{len(EXPECTED)}.",
                              "No performance thresholds are imposed on shared CI runners.", ""])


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
