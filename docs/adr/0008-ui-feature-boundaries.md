# ADR 0008 — UI feature boundaries

Status: accepted

Use generic typed UI contracts and feature-owned implementations rather than a universal realm/zone UI. Common request, session, gate and ingress infrastructure must not depend on Minecraft or spatial concepts. Feature-specific codecs, state and authorization remain separate. Keep existing wand wire identifiers and bytes stable. Prefer composition and type parameters over a common screen base class. Add shared widgets or routing only with concrete consumers. See [UI architecture](../specifications/ui.md).
