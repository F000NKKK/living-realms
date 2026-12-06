# Simulation and execution runtime

Status: accepted direction; detailed scheduling policy and budgets are proposed.

## Logical identity

Each citizen has a permanent identity, location, health, needs, skills, profession/employment, household, relationships, property, inventory, knowledge and activity as applicable. A Minecraft entity is a temporary projection, not the authority for identity. Materialization and dematerialization must preserve inventory, task, location and identity, with one active representation at a time. Use compact component stores (ECS/SoA/AoSoA) for mass updates; object APIs may expose immutable views.

## Mandatory storage and lifetime

All ECS component stores and simulation-owned resources use the [Living Realms Memory System](foundation-memory.md). Allocate at world/partition/job scope, account capacity, use generational handles, retain leases for read snapshots and release only after workers quiesce. Every LOD representation uses the same ownership contract. Heap/native backend choice is benchmark-driven. Cancellation and unload retire work and release resources without freeing live segments; Minecraft entities and GPU resources retain platform ownership. Production ECS depends on verified memory budgets, scopes, allocators, columns and shared leases.

## LOD

| Level | Model | Indicative update cadence |
| --- | --- | --- |
| 0 | Nearby physical entity | Up to 20 Hz |
| 1 | Lower-detail visible actor | 2–5 Hz where safe |
| 2 | Virtual individual | 1–10 seconds |
| 3 | Abstract activity | 10–60 seconds |
| 4 | Aggregated regional activity | Minutes |

Cadences are starting hypotheses, not API guarantees. Use simulation time, due-event queues, adaptive distance/activity policy and hysteresis. Keep persistent individuals identifiable even when activities are aggregated; reconcile aggregate changes deterministically. Avoid force-loading all citizens. Pause simulation when the server/world is stopped unless an explicit future policy specifies otherwise.

## Parallel runtime

See [ADR 0003](../adr/0003-performance-first.md). Use a shared job system: job IDs, dependency DAG, read/write ownership, partition, priority, cancellation, deadline/budget and revision token. Dedicated bounded CPU pools separate interactive simulation and bulk training/generation; coordinate total CPU usage. Virtual threads serve bounded blocking I/O. Work stealing distributes independent batches. No blocking on futures, unbounded queues, implicit common pool or thread per citizen. Workers use snapshots or exclusive data, then submit revision-tagged proposals. Server applies validated commands under quotas. Render thread owns GPU objects. Shutdown and world unload cancel/drain jobs according to durability guarantees.

## SIMD and performance

Use primitive arrays, compact masks, bit operations, JIT autovectorization and optional Vector API kernels. Isolate incubator-dependent classes and preserve an ordinary Java fallback without special JVM flags. Candidates: broad-phase overlap, voxel masks/features, distance and visibility, population needs, economy aggregation and matrix operations. Choose vector widths at runtime; handle tails, overflow and floating-point tolerances. SIMD does not replace indexing or reduce Minecraft entity count. Native code and GPU compute are optional future experiments, not dependencies.

Target 20 TPS with an indicative 2–5 ms Living Realms server-thread budget, 100,000 logical citizens and an exploratory million-person aggregated case. These are unverified targets. Benchmark loaded entity counts separately. Use JMH, JFR, tick percentiles, allocation/GC, resident memory, queue latency, throughput, reconciliation cost and scalar/SIMD parity on stated hardware, including x86-64 and ARM64 where supported.

## M8.1 owner-local simulation runtime and tick scheduling

SimulationRuntime borrows a PartitionRegistry, binds a concrete active store attachment to a SequentialSystemExecutor and caller-owned LRMS StructuralCommandBuffer, and prunes bindings on closed/reopened or removed attachments. Binding and unbinding are owner-local and forbidden during a tick or after a terminal fault. The runtime advances a monotonic logical tick from zero on every valid tick call, including zero-budget/empty calls, reaps actually quiescent jobs without waiting, selects up to the caller's partition count budget in namespaced round-robin order, then executes each plan and its bounded structural playback in order. Cursor survives removal and insertion; continuously active bound partitions receive turns given recurring positive budget. Draining and unbound partitions are not executed. Skipped partitions have no replay backlog: systems observe the global logical tick, not an implied fixed per-partition cadence. Tick report contains eligible count, reaped jobs and immutable completed partition/system reports. Trusted callbacks must not change registry attachments during a tick. Any unexpected execution failure propagates unchanged, consumes the tick and permanently fails the coordinator to avoid replay of committed side effects; no rollback of prior writes. External caller retains responsibility for drain, cleanup and recovery. No wall-clock bound, asynchronous owner waits, persistent citizen scheduler or Minecraft callback wiring yet. SimulationRuntimeTest covers deterministic scheduling, zero/negative budget, binding validation, stale/reopened identity, drain, command playback, owner/reentrancy and fail-closed suffix on both backends as applicable. Existing JaCoCo/PIT gates preserved. M7 final CI still pending at implementation time; M8 acceptance depends on it. M8.2 adds bounded job admission/result handling; M8.3 owns resource and platform lifecycle; M8.4 integrates end-to-end validation.

## M8.2 bounded detached job runtime

SimulationRuntime.schedule accepts caller-prepared revision-bound scalar offers, each tied to one live entity in a currently bound store and an owner-side apply callback. Snapshot capture/publication stays with the caller; no universal citizen schema is assumed. The existing rotating distributor, worker queue and global/local budgets remain authoritative for admission. At most one retained proposal per bound partition, no retry backlog: unattempted and rejected offers remain caller responsibility. Duplicate/pending/unbound offers are invalid trusted input; preflight constructs batches before dispatch. Runtime tick(partitionBudget,resultBudget) consumes at most resultBudget terminal proposals before systems and structural playback; default tick uses the partition quota for both. Insertion-order pending scan skips running jobs, cancels obsolete revisions, admits only actually quiescent publisher-qualified successful jobs, rejects expired entity identities, and reports merged/stale/unavailable/pending. Unbinding or pruning a replaced attachment drops its proposal and requests cancellation; terminal tick fault cancels all retained proposals without waiting. Tracker slots and snapshot leases remain live until real quiescence/reclamation, even when result ownership has been discarded. Callbacks run synchronously on the owner and must not mutate bindings, attachments, target identity or publisher revision during merge; committed side effects are not rolled back. No background wait, retry, hard wall-clock budget, or automatic component-value freshness beyond explicit publisher revisions and target identity. M7 and M8.1 passed CI 47668063574 and 47668557638. M8.2 CI pending.
