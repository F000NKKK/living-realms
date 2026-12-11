#!/usr/bin/env python3
"""Exercise the actual Gradle architecture policy with temporary injected violations.

The checkout is never edited. Each invocation uses the repository wrapper, and
the expected diagnostic must be present: a generic build failure is not a pass.
"""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CASES = (
    (
        """
gradle.projectsEvaluated {
    def core = gradle.rootProject.project(':modules:core')
    core.dependencies.add('implementation', core.dependencies.project(path: ':platform:linux'))
}
""",
        "Forbidden dependency :modules:core -> :platform:linux",
    ),
    (
        """
gradle.projectsEvaluated {
    def linux = gradle.rootProject.project(':platform:linux')
    linux.sourceSets.main.java.srcDir gradle.rootProject.file('platform/os/windows/src/main/java')
}
""",
        "Forbidden source root :platform:linux:main:",
    ),
)


def main():
    wrapper = "gradlew.bat" if os.name == "nt" else "./gradlew"
    with tempfile.TemporaryDirectory(prefix="lr-boundary-") as directory:
        for i, (script, expected) in enumerate(CASES):
            init = Path(directory) / f"case-{i}.gradle"
            init.write_text(script, encoding="utf-8")
            result = subprocess.run(
                [wrapper, "-Pplatforms=none", "--no-daemon", "--console=plain",
                 "--init-script", str(init), "verifyPlatformBoundaries"],
                cwd=ROOT, capture_output=True, text=True, timeout=180, check=False,
            )
            output = result.stdout + result.stderr
            if result.returncode == 0 or expected not in output:
                raise RuntimeError(f"Expected {expected!r}, exit={result.returncode}\\n{output}")
            print(f"Verified refusal: {expected}")


if __name__ == "__main__":
    main()
