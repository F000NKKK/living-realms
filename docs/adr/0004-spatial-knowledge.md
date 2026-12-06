# ADR 0004 — Semantic spatial annotations and learning

Status: accepted product direction.

Context: preset buildings and resource micromanagement conflict with Living Realms' purpose. The player needs to teach roads, curbs, buildings and engineering systems directly in the world.

Decision: use arbitrary dimension-scoped semantic 3D zones, layered and extensible. Separate geometry revision from content/sample revision. The tool supports create, view, edit and explicit update; editing and refresh can initiate intentional analysis, while accidental damage does not silently retrain. Learn reusable architectural and engineering components, generate candidates and validate before executing construction. Use shared knowledge and optional compact ML rather than a model per NPC.

Consequences: spatial index, persistence, permissions, snapshots, preview and validation precede advanced learning. Detailed schema, geometry algorithms and tool UX remain under design review.
