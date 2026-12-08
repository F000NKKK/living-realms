---
name: living-realms-engineering
description: Develop and review the Living Realms Minecraft mod using its mandatory Foundation, Living Realms Memory System (LRMS), ECS and bounded runtime. Apply when continuing development, designing NPCs, jobs, simulation, spatial/knowledge/road systems, UI/network changes, profiling, or reviewing code in F000NKKK/living-realms.
---

# Living Realms engineering

## Start each increment

1. Read repository HEAD and the latest CI runs; resolve failures first. Read `TODO.md` and `docs/roadmap.md` for current stage and dependencies.
2. Locate existing implementation and tests before writing new classes. Read the relevant contracts below; implementation can evolve faster than this skill.
3. Choose a coherent, testable increment toward the first playable slice. Do not substitute superficial refactoring for gameplay progress. For optimizations, name the affected allocation or algorithm and distinguish theoretical cost from measured improvement.

## Required architecture

- **Foundation:** use project `Option`, `Result`, `Unit`, Prelude, typed errors, namespaced identities, logging, repository/command/query contracts. Expected absence/failure is data; exceptions only for programmer-contract violations, unexpected faults or foreign boundaries. Use single-argument `requireNonNull` for trusted preconditions. No magic protocol IDs, error codes, thresholds or scattered strings. Follow Java style guide.
- **LRMS:** all owned ECS/simulation bulk storage, component columns, slots, indexes, masks, AI/pathfinding scratch, event buffers, economy/logistics batches, detached job inputs/results and snapshots must use existing budget/scope/arena/lease primitives. Reserve before allocating, roll back on failure, reuse storage; allocate by partition or batch rather than citizen. No direct unmanaged hot storage or per-entity arena. Cold immutable DTOs and bounded reference-bearing Java adapter state may remain GC-managed; document why. Foreign Minecraft objects are borrowed or adapter-owned. Do not move ordinary objects off heap without measured justification.
- **ECS:** logical identity is independent from Minecraft Entity and local slot. Use existing generational handles, archetype/partition stores, prepared queries, deferred structural changes and migration contracts. No duplicate ECS or global mutable citizen collection. Physical NPCs are projections of persistent logical citizens; virtual/LOD states use the same authoritative logical identity.
- **Runtime:** explicit owner-thread affinity, bounded admission/queues/worker scratch, deterministic fair scheduling, immutable or leased snapshots, detached worker proposals, validate scope/revision/target on owner thread before committing. No worker mutation of Minecraft or live owner stores, unbounded common-pool work, blocking tick/render waits, or automatic replay of mutation actions. Quiesce/cancel jobs, retire snapshots and release leases before closing storage; preserve cleanup failures and release in dependency order.
- **Experimental mode:** route all unfinished runtime features through Foundation `ExperimentalFeatures` (`-Dlivingrealms.experimental=true`, default false); use `-Plivingrealms.experimental=true` for Gradle game runs. The shared flag is necessary, never sufficient to bypass feature prerequisites, LRMS budgets, authority or platform capability. No new independent experimental switches; diagnostics and supported hardware selection remain separate. Update the existing experimental launch profiles only if their contract changes. Promote a feature to stable only after its acceptance gates pass.
- **Platform:** shared core/common logic independent of Minecraft classes; native APIs in loader-neutral Minecraft adapter, loader-specific registration/transport only. Keep Fabric/NeoForge/Forge behavior equivalent and dedicated-server classloading safe. Treat Linux, Windows and macOS as required independent host targets. When adding native code, system commands or OS-dependent features, provide adapters for all three in the same increment, exercise them on real OS runners, and fail explicitly for unavailable required capabilities. For optional diagnostics, label non-equivalent or unavailable counters honestly; do not silently substitute or claim platform parity from compilation alone.
- **Network/UI:** use authoritative one-use tickets, current connection/world/scope checks, monotonic delivery ordering and bounded ingress. Retain recovery state without replaying gameplay actions. Version incompatible wire changes, bound lengths, use typed decoding failures and preserve localization/accessibility.

## NPC and gameplay design

Follow the actual roadmap: spatial/Realm Wand -> sample knowledge -> road intelligence -> persistent citizens and construction -> virtual LOD, production/economy, settlements, integrations. Reuse ECS/LRMS/runtime at the first NPC implementation. Do not claim 100,000 fully simulated citizens from synthetic ECS tests. Original modular art or explicit redistribution/modification permission only; MineColonies art is reference, not a licensed asset source. No premature empty modules.

## Tests and verification

Keep existing gates: per-class 100% line/branch where configured; PIT >=95% for existing targets with no uncovered mutations; all three loaders; existing vector parity/coverage and artifact isolation. Add deterministic tests for success, failure, boundaries, stale handles/revisions, ownership, cleanup, concurrency and replay where relevant. Include JMH for significant hot-path changes. Use controlled-host JFR/NMT/RSS, GC and tick latency before performance claims. Verify logical memory balance separately from physical leak freedom.

Reproduce with repository-pinned toolchain and Gradle wrapper:
```sh
./gradlew -Pplatforms=none :modules:core:build :modules:api:build :platform:minecraft-common:check
./gradlew -Pplatforms=none :modules:core:pitest :platform:minecraft-common:pitest
./gradlew -Pplatforms=fabric :platform:fabric:build
./gradlew -Pplatforms=neoforge :platform:neoforge:build
./gradlew -Pplatforms=forge :platform:forge:build
```

## Source of truth (relative to repository root)

- `docs/engineering/java-style.md`
- `docs/specifications/foundation.md`, `foundation-types.md`, `foundation-memory.md`, `foundation-acceptance.md`
- `docs/specifications/ecs-acceptance.md`, `partition-acceptance.md`, `runtime-acceptance.md`, `memory-profiling.md`
- `docs/specifications/spatial.md`, `ui.md`
- `docs/development-client.md`, `docs/roadmap.md`, `TODO.md`

## Handoff

Update TODO and specifications for changed behavior; commit a coherent change with tests. Use current authorized GitHub connection and guarded updates (no force-push). Report Russian technical summary: implementation, Foundation/ECS/LRMS implications, actual CI status, commit, next task and limits. Never mark gameplay acceptance without runtime evidence or manufacture measurements. Refresh this skill only when durable engineering rules change; do not encode transient CI IDs or current task as permanent rules.
