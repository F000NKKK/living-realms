#!/usr/bin/env python3
"""Verify normal artifacts have no direct incubator linkage and vector jar is separate."""
import argparse
import re
from pathlib import Path
from zipfile import ZipFile

PREFIX = "io/github/f000nkkk/livingrealms/"
SCALAR = PREFIX + "foundation/memory/DenseFloatOperations.class"
VECTOR = PREFIX + "foundation/memory/VectorFloatKernels.class"
RUNTIME = PREFIX + "core/ecs/SimulationSession.class"
INCUBATOR = b"jdk/incubator/vector"
HOST_PACKAGES = tuple(PREFIX + "platform/" + name + "/"
                      for name in ("linux", "windows", "macos", "host"))

RUNTIME_HOST_CLASSES = tuple(PREFIX + name for name in (
    "platform/host/RuntimeHost",
    "platform/linux/LinuxDirectorySync",
    "platform/windows/WindowsDirectorySync",
    "platform/macos/MacOsDirectorySync",
))


def verify(path, vector=False, core=False, runtime_host=False):
    with ZipFile(path) as jar:
        names = jar.namelist()
        if core or vector:
            game = [name for name in names if name.startswith(("assets/", "data/"))
                    or name.endswith(".mixins.json")]
            if game:
                raise ValueError(f"Minecraft resources in standalone Core artifact: {path}: {game[:5]}")
        classes = {name for name in names if name.endswith(".class")}
        # Loader artifacts include exactly the approved runtime host adapters.
        # Diagnostic classes and linkage remain forbidden everywhere.
        allowed = runtime_host and not core and not vector
        runtime_classes = {name + '.class' for name in RUNTIME_HOST_CLASSES}
        if allowed and not runtime_classes.issubset(classes):
            raise ValueError(f'Missing runtime host adapter in {path}')
        for name in sorted(classes):
            data = jar.read(name)
            if allowed:
                for adapter in RUNTIME_HOST_CLASSES:
                    data = re.sub(re.escape(adapter.encode()) + rb'(?![A-Za-z0-9_$])', b'', data)
            if any((name.startswith(prefix) and not (allowed and name in runtime_classes))
                    or prefix.encode() in data for prefix in HOST_PACKAGES):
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
    parser.add_argument("--runtime-host", action="store_true", help="Require only approved runtime host adapters")
    args = parser.parse_args()
    jars = sorted(path for path in args.directory.glob("*.jar")
                  if not path.name.endswith(("-sources.jar", "-javadoc.jar")))
    normal = [path for path in jars if not path.name.endswith("-vector.jar")]
    vector = [path for path in jars if path.name.endswith("-vector.jar")]
    if not normal or len(vector) != int(args.require_vector):
        raise ValueError(f"Unexpected artifact set: {jars}")
    for path in normal:
        verify(path, core=args.core, runtime_host=args.runtime_host)
    for path in vector:
        verify(path, vector=True)


if __name__ == "__main__":
    main()
