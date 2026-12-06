# ADR 0001 — Development baseline

Status: superseded initial RC selection; accepted baseline is Minecraft 26.3 for all three loaders.

Use Java 25, Fabric, NeoForge and Forge. Build separate mod artifacts from shared domain sources. Loader-specific dependencies, lifecycle, networking and rendering stay in their adapters. The default Gradle build includes all three; select one with -Pplatforms or none for domain-only work. CI verifies each separately.

Pinned dependencies are in gradle.properties. Upgrades to newer Minecraft releases are coordinated across all three loaders, subject to upstream support and CI. Use Minecraft rendering abstractions, not direct OpenGL. Create is optional. No older Minecraft release is targeted.

Platform builds and runtime smoke tests must pass before claiming full compatibility.
