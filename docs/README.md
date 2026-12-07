# Living Realms documentation

Authors: Stimul and F000NK.

This index is the source of truth for navigating the project. Documentation is written in English. A design target is not an implemented feature.

| Document | Scope |
| --- | --- |
| [Product vision](vision.md) | Player experience, goals and non-goals |
| [Architecture](architecture.md) | System boundaries and dependencies |
| [Foundation](specifications/foundation.md) | Shared contracts, runtime, messaging, repositories and diagnostics |
| [Foundation memory](specifications/foundation-memory.md) | Native memory, ownership and allocation |
| [Foundation repository](specifications/foundation-repository.md) | Reference storage and revision checks |
| [Foundation messaging](specifications/foundation-messaging.md) | Commands and future queries |
| [Foundation registry](specifications/foundation-registry.md) | Versioned immutable registry snapshots |
| [Foundation diagnostics](specifications/foundation-diagnostics.md) | Context, logging and metric ports |
| [Foundation identity](specifications/foundation-identity.md) | Namespaced IDs, revisions and handles |
| [Foundation types](specifications/foundation-types.md) | Result, Option, Prelude and structured errors |
| [Spatial and tools](specifications/spatial.md) | Zone semantics, editing and learning contract |
| [Intelligence and construction](specifications/intelligence.md) | Architecture, roads, engineering, execution |
| [Simulation and runtime](specifications/simulation.md) | Citizens, LOD, async jobs and performance |
| [Economy and production](specifications/economy.md) | Resources, machines, logistics |
| [Civilization](specifications/civilization.md) | Cities, states, autonomy |
| [Extensions and Create](specifications/extensions.md) | SDK and optional integration |
| [Platform and persistence](specifications/platform.md) | Three loaders, networking, data and recovery |
| [Engineering guidelines](engineering-guidelines.md) | Mandatory engineering principles |
| [Java style guide](engineering/java-style.md) | Java naming, layout and API design |
| [Testing and delivery](engineering/testing.md) | CI, benchmarks and acceptance gates |
| [Contribution workflow](../CONTRIBUTING.md) | Development process |
| [ADRs](adr/README.md) | Decision history |
| [Roadmap](roadmap.md) | Ordered implementation and first playable slice |
| [TODO backlog](../TODO.md) | Outstanding implementation, integration, defects and verification |

## Status vocabulary

**Accepted**: agreed direction; **Proposed**: design detail subject to review; **Implemented**: code exists; **Verified**: evidence from tests or runtime exists. Never treat an accepted requirement as a completed feature. Specifications are versioned with Git; superseded decisions retain historical context.

Current baseline: Minecraft 26.3, Java 25, Fabric/NeoForge/Forge. The repository has core spatial primitives and loader bootstrap adapters. Full gameplay, learning, simulation runtime, SIMD kernels and Create integration remain planned. See Actions for actual build results.
