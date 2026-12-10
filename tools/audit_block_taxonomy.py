#!/usr/bin/env python3
"""Audit resolved block taxonomy against an exact Minecraft registry report.

Usage: python tools/audit_block_taxonomy.py reports/blocks.json resolved-tags.json
resolved-tags.json maps namespaced tag IDs to lists of resolved block IDs,
exported from the same running server/data pack generation as the block report.
Do not infer missing tag membership from names or treat unknown blocks as safe.
"""
import argparse
import json
from pathlib import Path


def audit(blocks, tags):
    classified = set(tags.get("livingrealms:category/classified", []))
    vanilla = {name for name in blocks if name.startswith("minecraft:")}
    missing = sorted(vanilla - classified)
    unknown = sorted(classified - set(blocks))
    dangerous = set(tags.get("livingrealms:hazard/damaging", []))
    conflicts = {}
    for name, members in tags.items():
        if name.startswith("livingrealms:construction/"):
            intersection = sorted(dangerous.intersection(members))
            if intersection:
                conflicts[name] = intersection
    # Structural palettes must identify one and only one material family per block.
    # A missing or ambiguous family cannot silently permit cross-family variation.
    structural = set()
    for role in ("foundation", "floor", "wall", "ceiling", "roof", "window", "door"):
        structural.update(tags.get("livingrealms:construction/" + role, []))
    families = {name: set(members) for name, members in tags.items()
                if name.startswith("livingrealms:material/")}
    family_issues = {}
    for block in sorted(structural):
        matches = sorted(name for name, members in families.items() if block in members)
        if len(matches) != 1:
            family_issues[block] = matches
    processed = set()
    for name, members in tags.items():
        if name.startswith("livingrealms:processing/"):
            processed.update(members)
    processing_issues = {}
    for block in sorted(processed):
        matches = sorted(name for name, members in families.items() if block in members)
        if len(matches) != 1:
            processing_issues[block] = matches
    return {"processing_material_issues": processing_issues, "structural_material_issues": family_issues, "vanilla_count": len(vanilla), "classified_vanilla_count": len(vanilla & classified),
            "missing": missing, "unknown": unknown, "dangerous_construction_members": conflicts}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("blocks", type=Path)
    parser.add_argument("tags", type=Path)
    args = parser.parse_args()
    report = audit(json.loads(args.blocks.read_text(encoding="utf-8")),
                   json.loads(args.tags.read_text(encoding="utf-8")))
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return int(bool(report["missing"] or report["unknown"] or report["dangerous_construction_members"] or report["structural_material_issues"] or report["processing_material_issues"]))


if __name__ == "__main__":
    raise SystemExit(main())
