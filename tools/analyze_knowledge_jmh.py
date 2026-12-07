#!/usr/bin/env python3
"""Check the complete synthetic knowledge capture JMH matrix."""
import argparse
import json
from pathlib import Path

from analyze_partition_jmh import metric

METHODS = ("captureAndClose", "publishAndClose", "lateFailure", "duplicateCycle")
BLOCKS = (64, 512, 4096)
PALETTES = (1, 16)
EXPECTED = {(method, blocks, palette) for method in METHODS
            for blocks in BLOCKS for palette in PALETTES}


def summarize(rows):
    data = {}
    for row in rows:
        cls, method = row["benchmark"].split(".")[-2:]
        if cls != "KnowledgeCaptureBenchmark":
            continue
        key = (method, int(row["params"]["blocks"]), int(row["params"]["paletteSize"]))
        if key not in EXPECTED or key in data:
            raise ValueError(f"Unknown or duplicate knowledge case: {key}")
        ns = metric(row["primaryMetric"], "ns/op")
        if ns <= 0:
            raise ValueError(f"Nonpositive elapsed time: {key}")
        data[key] = (ns, metric(row["secondaryMetrics"]["gc.alloc.rate.norm"], "B/op"))
    if data.keys() != EXPECTED:
        raise ValueError(f"Missing knowledge cases: {sorted(EXPECTED - data.keys())}")
    lines = ["# Knowledge capture metrics", "",
             "Synthetic preconverted states; excludes Minecraft chunk access and UI/network.",
             "Each operation includes teardown and logical LRMS checks.",
             "duplicateCycle includes two attempts, not an isolated refusal.",
             "GC B/op is allocation traffic, not retained heap. Smoke is diagnostic only.",
             "", "| Scenario | Blocks | Palette | ns/op | B/op |",
             "|---|---:|---:|---:|---:|"]
    for method in METHODS:
        for blocks in BLOCKS:
            for palette in PALETTES:
                ns, allocated = data[(method, blocks, palette)]
                lines.append(f"| {method} | {blocks} | {palette} | {ns:.2f} | {allocated:.2f} |")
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
