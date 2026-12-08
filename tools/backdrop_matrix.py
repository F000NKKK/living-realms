"""Verify declared loader/backend coverage and logical backdrop logs; not runtime provenance."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

from backdrop_acceptance import MAX_LINE, analyze

LOADERS = ("fabric", "neoforge", "forge")
BACKENDS = ("opengl", "vulkan")
CASES = frozenset((loader, backend) for loader in LOADERS for backend in BACKENDS)
MINIMUM_CYCLES = 5
MAX_MANIFEST_BYTES = 64 * 1024
COMMIT = re.compile(r"[0-9a-f]{40}")


def inspect_log(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        def lines():
            while raw := stream.readline(MAX_LINE + 1):
                if len(raw) > MAX_LINE:
                    raise ValueError("oversized log line")
                digest.update(raw)
                yield raw.decode("utf-8", errors="strict")

        evidence = analyze(lines(), MINIMUM_CYCLES)
    return evidence, digest.hexdigest()


def inspect_matrix(manifest_path, expected_commit):
    if not COMMIT.fullmatch(expected_commit):
        raise ValueError("expected commit must be a full lowercase Git SHA")
    with manifest_path.open("rb") as stream:
        raw = stream.read(MAX_MANIFEST_BYTES + 1)
    if len(raw) > MAX_MANIFEST_BYTES:
        raise ValueError("manifest is oversized")
    manifest = json.loads(raw)
    if not isinstance(manifest, dict) or set(manifest) != {"commit", "runs"}:
        raise ValueError("manifest must contain exactly commit and runs")
    if manifest["commit"] != expected_commit:
        raise ValueError("manifest commit does not match expected commit")
    runs = manifest["runs"]
    if not isinstance(runs, list) or len(runs) != len(CASES):
        raise ValueError("manifest must contain all six loader/backend runs")
    root = manifest_path.resolve().parent
    records = {}
    seen_paths = set()
    seen_hashes = set()
    for entry in runs:
        if not isinstance(entry, dict) or set(entry) != {"loader", "backend", "log"}:
            raise ValueError("run must contain exactly loader, backend and log")
        loader, backend, name = (entry[key] for key in ("loader", "backend", "log"))
        if not all(isinstance(value, str) and value for value in (loader, backend, name)):
            raise ValueError("run fields must be nonempty strings")
        case = (loader, backend)
        if case not in CASES or case in records:
            raise ValueError(f"unknown or duplicate matrix case: {case}")
        relative = Path(name)
        path = (root / relative).resolve()
        if relative.is_absolute() or not path.is_relative_to(root) or path in seen_paths:
            raise ValueError("logs must be distinct paths inside the manifest directory")
        if not path.is_file():
            raise ValueError(f"missing regular log file: {name}")
        seen_paths.add(path)
        try:
            evidence, digest = inspect_log(path)
        except (OSError, ValueError) as error:
            raise ValueError(f"{loader}/{backend}: {error}") from error
        if digest in seen_hashes:
            raise ValueError("identical log content reused across matrix cases")
        seen_hashes.add(digest)
        records[case] = {
            "loader": loader, "backend": backend, "log": name,
            "sha256": digest, "cycles": evidence.cycles, "peakBytes": evidence.peak_bytes,
        }
    return {
        "declaredCommit": expected_commit,
        "logicalEvidence": "pass",
        "runtimeProvenance": "not_verified",
        "physicalVram": "not_verified",
        "gameplayAcceptance": "not_verified",
        "runs": [records[(loader, backend)] for loader in LOADERS for backend in BACKENDS],
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--commit", required=True, help="expected full Git SHA")
    args = parser.parse_args(argv)
    try:
        report = inspect_matrix(args.manifest, args.commit)
    except (OSError, ValueError, RuntimeError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 1
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
