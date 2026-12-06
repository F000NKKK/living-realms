# Foundation Design Specification v1.0

Status: proposed detailed contracts; accepted direction is loader-independent infrastructure, Rust-inspired structured errors, Java style and performance-first execution. Illustrative APIs are not implemented or frozen.

## Architecture

Plain Java 25. Logical packages: types, prelude, errors, validation, identity, registry, logging, diagnostics, messaging (command/query/event), persistence (repository/transaction/serialization/migration), lifecycle, concurrency, jobs, numerics, collections, configuration, time and resources. Domain owns repository and external-service ports; application orchestrates; infrastructure implements ports; platform adapters integrate Minecraft. Constructor injection and scoped composition roots, not global mutable singletons, service locators or mandatory DI/ORM frameworks. Extract physical modules only for concrete boundaries.

## Types and errors

See [Types and errors](foundation-types.md). Result<T,E> is Ok or Err; Option<T> is Some or None; Unit represents successful void. Typed error records are data, not Throwable. Static Prelude factories use Java lowerCamelCase: ok(), err(), some(), none(). Expected errors flow through Result; no exceptions for ordinary domain decisions. Batch kernels use primitive outputs and aggregate failures rather than allocating wrappers per element.

## Identity and registry

NamespacedId is validated canonical type/resource identity. Persistent domain IDs are distinct typed wrappers, initially UUID-backed where needed. ECS handles are index+generation, never durable identity. Revisions are scoped monotonic checked counters, not timestamps. Inject ID generators, clocks and deterministic seeds. RegistryBuilder registers namespaced entries with typed errors for invalid/duplicate IDs; RegistryView.find returns Option<T>. Freeze immutable ordered snapshots, atomically publish validated reloads, retain old snapshots for readers. No silent override. Preserve unknown persisted IDs and disable unsupported behavior.

## Commands and queries

Pragmatic CQRS, not separate databases by default. Typed Command<R,E> and Query<R,E> with handlers returning Result<R,E> or CompletionStage<Result<R,E>> for real async work. Direct injection for local calls; optional typed dispatch at boundaries, rejecting missing/duplicate handlers. No reflective scanning requirement. CommandContext carries authenticated actor, scope, command ID, expected revision, correlation, cancellation/deadline. QueryContext carries actor, scope, snapshot/consistency, limits and cancellation. Decode, validate, authorize, establish scope, dispatch, execute, commit (commands only), publish committed events, return outcome. Commands distinguish queued job handle from committed revision. Queries do not mutate domain state. Read-your-writes requires an adequate snapshot or explicit failure. Never route per-entity hot loops through a bus.

Feature-specific immutable query criteria/specifications, projections and indexes, no arbitrary remote predicates or generic SQL-like reflection DSL. Stable ordering with ID tie-break, limits and opaque cursor bound to filter/snapshot. Page<T> has items, Option<Cursor>, snapshot revision. Expired cursor is typed failure. No unbounded findAll or implicit total count. Batch lookup and aggregate projections. Spatial broad-phase index then exact shape filtering. Small queries synchronous; expensive queries bounded and async against pinned immutable views. Cancellation/deadline explicit; discard late results.

## Repositories and transactions

Domain-specific ports, not universal CRUD that erases invariants. Compose Reader<ID,T,E>, revision-aware writer and snapshot interfaces only when useful. find returns Result<Option<T>,E>; require maps None to NotFound; create rejects duplicates; replace/delete compare expected revision; batch semantics explicitly atomic or per-item. Return immutable views. In-memory implementations for tests; file-backed adapters for storage. Indexes derived/rebuildable; publish consistent aggregate/index snapshots.

Unit of work stages state and events, validates revisions and commits atomically within one owned store/scope. On failure publish neither. Distinguish in-memory commit from durable persistence. No atomicity promise across Minecraft chunks, files and third-party inventories. Use idempotent step IDs, journal, reservations, compensation/reconciliation across stores; ambiguous outcome requires recovery. Never hold locks across I/O or arbitrary callbacks. Durable event outbox where required; no mandatory event sourcing or distributed coordinator.

## Events

Immutable facts after commit: ID, type, scope, aggregate revision, simulation time, correlation/causation. Separate domain events, integration notifications and runtime signals. Subscribers declare execution lane and lifecycle; bounded delivery, documented per-aggregate order, failure isolation. No global total order guarantee. Durable consumers deduplicate IDs; coalesce only where valid. Handlers schedule commands instead of recursively mutating shared state. Unsubscribe on scope close.

## Logging and diagnostics

Small Logger/LoggerFactory port with level, stable event ID, message template, structured fields and optional internal cause. SLF4J default adapter; no competing logging backend. Inject category-scoped loggers, lazy fields/enabled checks. TRACE/DEBUG development, INFO lifecycle, WARN recoverable degradation, ERROR unexpected failure. Expected validation failures normally returned, not logged as errors. Log once at handling boundary, include correlation/scope/job/revision where useful. Rate-limit repeats; no per-citizen per-tick logs or secrets. Metrics/tracing separate ports: counters, gauges, histograms, spans; no high-cardinality citizen labels. No-op implementations for tests. Propagate context explicitly across async jobs. Logging must not block ticks or become correctness dependency.

## Lifecycle, runtime and resources

Composition root validates dependency DAG, detects cycles/missing dependencies. Scope services to process, server/world, dimension or client. NEW/STARTING/RUNNING/STOPPING/STOPPED/FAILED; start/stop Result, deterministic dependency order, reverse cleanup on partial startup. Register callbacks only while active. Cancel jobs on unload, drain durable writes under bounded shutdown, release buffers/listeners/executors. No static world references. Explicit ownership/close semantics. Distinguish monotonic elapsed clock, simulation ticks and wall time. Typed immutable versioned configuration; classify live reload versus restart.

## Memory System

Mandatory Living Realms Memory System owns simulation/ECS storage, budgets, deterministic resource scopes, native/heap allocators, primitive columns, generational handles, scratch buffers and shared leases. See [Memory specification](foundation-memory.md) and [ADR 0007](../adr/0007-memory-system.md). Complete verified storage foundation before production ECS; job runtime integrates ownership, cancellation and quiescent release.

## Concurrency and numerics

Follow ADR 0003. Bounded shared CPU pools for latency-sensitive and bulk work, bounded virtual-thread I/O, explicit execution lanes, dependency-aware jobs and cancellation. CompletionStage<Result<T,E>> expected failures complete normally as Err; unexpected exceptional completion contained at boundary. No implicit common pool or blocking join/get on tick/render threads. Incremental snapshots and revision-checked owner-thread commits with quotas. Jobs carry scope, priority, deadline and revision; bound queue bytes/count, prevent starvation and discard obsolete work. Primitive SoA/AoSoA and bitsets for hot data. Optional isolated Vector API plus scalar reference, runtime selection and parity tests. Index and batch before vectorization.

## Platform ports

Narrow consumer-owned world snapshot/mutation, registry/recipes, entities, inventory/fluid/energy, network, permissions, persistence and client rendering ports. Separate read snapshots from write commands. Shared Minecraft adapter may depend on Minecraft but not loader-specific APIs. Fabric, NeoForge and Forge supply differences. Explicit feature negotiation; no wrapper around all Minecraft. Server authoritative; rendering isolated, no direct GPU API dependency.

## Serialization and migrations

Explicit versioned codecs returning Result; bounded bytes, collections and nesting; validated IDs; preserve unknown extension payload. Separate persistence/network codecs where trust differs. Schema version independent of mod version; ordered migrations, fixtures, backup and safe failure. Never deserialize executable Java objects. Async persistence writes immutable snapshots; manifest/journal and atomic replacement where supported. Document durability/recovery.

## Implementation and acceptance

1. Result/Option/Unit/Prelude and structured errors, identity, revision and clock with tests.
2. Registry snapshots, logging/diagnostics and SLF4J adapter; scoped lifecycle.
3. Typed command/query handlers, request context, domain repository and in-memory revision-aware store.
4. Bounded jobs, cancellation, snapshot/commit pipeline, deterministic test scheduler, scalar kernels and benchmark-driven SIMD.
5. Spatial vertical slice: CreateZone -> validate/authorize -> repository commit -> ZoneCreated event; FindZones -> pinned index snapshot -> bounded projection; UpdateZone checks revision; save/reload and three-loader adapter tests.
6. Extend persistence, migration, platform ports and query/transaction capabilities as concrete needs arise.

Acceptance: domain tests without Minecraft; expected errors never require catching exceptions; authorization and stale revision rejection; consistent store/index snapshots; events only after commit; lifecycle cleanup, cancellation/backpressure; scalar/SIMD parity where implemented.
