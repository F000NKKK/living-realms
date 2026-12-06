# ADR 0001 — Development baseline

Status: accepted for initial development.

Use Minecraft 26.4-rc-1, Java 25, Fabric and the unobfuscated Loom plugin. Move to stable 26.4 after release and compatibility verification. Keep the simulation loader-independent. Use Minecraft rendering abstractions to support native Vulkan. Create is optional; no legacy game versions or NeoForge port are required initially.

Fabric API 0.169.0+26.4 targets this RC. Loom 1.19-SNAPSHOT is a provisional development dependency; pin a released version when available.
