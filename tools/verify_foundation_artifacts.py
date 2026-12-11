#!/usr/bin/env python3
"""Verify normal artifacts have no direct incubator linkage and vector jar is separate."""
import argparse
from pathlib import Path
from zipfile import ZipFile

PREFIX = "io/github/f000nkkk/livingrealms/"
SCALAR = PREFIX + "foundation/memory/DenseFloatOperations.class"
VECTOR = PREFIX + "foundation/memory/VectorFloatKernels.class"
RUNTIME = PREFIX + "core/ecs/SimulationSession.class"
INCUBATOR = b"jdk/incubator/vector"
HOST_PACKAGES = tuple(PREFIX + "platform/" + name + "/"
                      for name in ("linux", "windows", "macos", "host"))


def verify(path, vector=False, core=False):
    with ZipFile(path) as jar:
        names = jar.namelist()
        if core or vector:
            game = [name for name in names if name.startswith(("assets/", "data/"))
                    or name.endswith(".mixins.json")]
            if game:
                raise ValueError(f"Minecraft resources in standalone Core artifact: {path}: {game[:5]}")
        classes = {name for name in names if name.endswith(".class")}
        # Optional host diagnostics must not leak into ordinary mod/Core
        # artifacts or the vector companion, either as classes or linkage.
        for name in sorted(classes):
            data = jar.read(name)
            if any(name.startswith(prefix) or prefix.encode() in data for prefix in HOST_PACKAGES):
                raise ValueError(f"Unexpected host adapter in {path}: {name}")
        if vector:
            if VECTOR not in classes or SCALAR in classes or RUNTIME in classes:
                raise ValueError(f"Invalid standalone vector companion: {path}")
            if INCUBATOR not in jar.read(VECTOR):
                raise ValueError(f"Vector implementation has no expected Vector API linkage: {path}")
        else:
            if not {SCALAR, RUNTIME}.issubset(classes) or VECTOR in classes:
                raise ValueError(f"Missing scalar runtime or unexpected vector class: {path}")
            linked = [name for name in sorted(classes) if INCUBATOR in jar.read(name)]
            if linked:
                raise ValueError(f"Unexpected incubator linkage in {path}: {linked}")
    print(f"Verified {'vector companion' if vector else 'scalar runtime'}: {path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--require-vector", action="store_true")
    parser.add_argument("--core", action="store_true", help="Require standalone Core resource isolation")
    args = parser.parse_args()
    jars = sorted(path for path in args.directory.glob("*.jar")
                  if not path.name.endswith(("-sources.jar", "-javadoc.jar")))
    normal = [path for path in jars if not path.name.endswith("-vector.jar")]
    vector = [path for path in jars if path.name.endswith("-vector.jar")]
    if not normal or len(vector) != int(args.require_vector):
        raise ValueError(f"Unexpected artifact set: {jars}")
    for path in normal:
        verify(path, core=args.core)
    for path in vector:
        verify(path, vector=True)


if __name__ == "__main__":
    main()
