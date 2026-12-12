# Living Realms architecture

Status: proposed baseline, not a claim of implemented features.

## Boundaries

A modular monolith with dependency inversion. Domain and simulation code are plain Java, independent of Minecraft, Fabric, NeoForge and rendering. Fabric, NeoForge and Forge adapters own game lifecycle, networking, registry translation and world mutations. Client-only classes must never load on dedicated servers. Each adapter implements the same ports; common Minecraft integration should be extracted when concrete shared behavior exists. Add modules only when responsibility and dependency boundaries are established.

## Spatial model

Territory, settlement, district, plot, structure, facility and zone are distinct concepts. Zones are dimension-scoped, colored 3D semantic regions with namespaced types. Support cuboids first, then polygon prisms and voxel masks, unions and differences. Layers (functional, architectural, infrastructure, engineering, access, learning, planning, territorial) can overlap according to per-layer rules. Use chunk indexing and revisions.

Realm Wand modes: select/create, view, edit geometry, update content, inspect, paint, plan, erase and connect. Explicit content refresh commits a new learning snapshot; incidental block damage does not automatically change knowledge. Geometry revision and sample revision are distinct.

## Architecture and engineering intelligence

Extract reusable components, material palettes, spatial relationships, road cross sections, grammar and constraints from confirmed samples. Generate functional layouts and terrain-aware geometry; validate access, conflicts, protected blocks and budgets before creating immutable blueprints. Shared style models and small learned scorers may rank candidates; the constraint solver, not the model, establishes validity. Store versioned samples and allow explicit correction. Road and curb annotations teach cross sections, transitions, junctions and slopes. Create engineering samples describe ports, kinetic connectivity and configuration.

## Simulation

Persistent citizen identity is separate from a Minecraft entity. Use compact component stores, event scheduling and simulation LOD: nearby physical actors, distant virtual individuals and aggregate regional activity. All 100,000 citizens need not be active entities. The target is 20 TPS with measured budgets, not a guarantee. Server is authoritative; workers process immutable snapshots and return revision-tagged proposals. World writes and commits occur on the server thread under quotas. Test determinism, time budgets, cancellation, entity handoff and memory.

## Performance-first runtime

Use bounded dedicated CPU executors, asynchronous I/O via virtual threads, dependency-aware partitioned jobs and revision-checked server commits. Keep hot data in primitive SoA/AoSoA stores; use word-level bit operations and optional SIMD kernels with scalar fallback. Avoid mandatory incubator JVM flags. Spatial queries, geometry analysis, population batches and learning are initial candidates. See [ADR 0003](adr/0003-performance-first.md) for scheduling, ownership, budgets and benchmarks.

## Memory System and resource ownership

Living Realms Memory System is the mandatory shared storage and lifetime infrastructure for all ECS and simulation-owned resources. ECS columns, slots, partitions, snapshots, queues, working sets and job buffers use its budgeted allocators, ownership scopes and leases. Primitive heap and native FFM backends share contracts; ordinary Java objects remain GC-managed. Lifecycle coordinates cancellation, reader quiescence, owner-affine release and world unload. No arbitrary free of foreign resources. See [ADR 0007](adr/0007-memory-system.md) and [Memory System](specifications/foundation-memory.md). Production ECS integration depends on verified memory primitives and leases.

## Production and logistics

Discover server recipes, registries and tags. Use an operation hypergraph with inputs, outputs, equipment, durations, conditions and executors. Inventory capabilities alone do not describe arbitrary machine operation; explicit adapters handle unsupported mod interactions. JEI is optional presentation/discovery assistance, never a server dependency. Reserve resources, plan supply chains and assign work orders; reconcile physical and virtual inventory with idempotent transfers. Unsupported machines pause while unloaded. No duplication or speculative creation of items.

## Construction and infrastructure

Blueprint compilation produces dependency-ordered work orders with material reservations and preconditions. Physical construction executes through controlled world commands; virtual work must reconcile against actual blocks before application. Roads, paths, bridges and rails form an indexed graph for hierarchical pathfinding.

## Civilization

Settlements can be independent or belong to realms, provinces and federations. Model membership, territory, institutions, ownership, trade and policies independently. Player autonomy settings govern proposed versus automatically approved decisions per subsystem. Economics should reduce player resource micromanagement.

## Extension and persistence

Versioned API and data/knowledge packs register zone types, operations, generators and behaviors. Create is a separately distributed optional addon, with kinetic, manufacturing, automation and railway integration. Keep loader-specific interaction code outside the core. Save under the world directory with schema versions, snapshots and recovery journals; preserve unknown addon data. Client subscriptions are interest-scoped and permission-checked.

## Rendering

Use Minecraft rendering abstractions compatible with native Vulkan, never direct OpenGL calls. Batch zone geometry and limit client visibility. Rendering performance and server simulation performance are separately measured.

## Module and dependency direction

Proposed bounded contexts: Spatial, Knowledge, Architecture, Infrastructure, Construction, Population, Simulation, Intelligence, Economy, Production, Logistics, Governance, Diplomacy and Persistence. Application commands/queries orchestrate domain services; platform and storage adapters implement inward-facing ports. The API exposes deliberately stable contracts, not all internals. Core must not depend on adapters, client, Create or JEI. Domain events and immutable queries connect contexts; avoid dependency cycles and shared mutable global state. Extract Gradle modules only when boundaries are concrete, keeping the initial modular monolith deployable as one mod per loader.

Read the detailed [specifications](README.md) for product requirements, proposed contracts and validation rules. ADRs are authoritative for accepted cross-cutting decisions.

## Foundation

Shared loader-independent infrastructure supplies typed Result/Option, identity, registries, commands/queries, domain-owned repository contracts, lifecycle, diagnostics, async jobs and numerical kernels. See [Foundation specification](specifications/foundation.md). Rust-inspired semantics are implemented in idiomatic Java, with Java naming and formatting.

## Physical platform layout

`platform/os/` owns Linux, Windows, macOS and host-common adapters; `platform/launchers/` owns Fabric, Forge and NeoForge; `platform/minecraft/` owns common and shared Minecraft integration. OS modules implement Core contracts; loader modules integrate Minecraft. Gradle projectDir maps these real directories to the existing logical task names; no old directories or duplicate source trees are retained.

### Enforced platform boundaries

`verifyPlatformBoundaries` validates physical project directories, direct Gradle project dependencies in every configuration and canonical source roots. Core and API cannot depend on platform projects; OS adapters depend only on Core; host-common composes OS adapters; Minecraft common may consume host-common only in diagnostic JMH configurations. A loader may compile the shared Core/API and Minecraft sources but not other launchers or OS adapter sources. The existing binary artifact verifier additionally rejects optional host adapter classes or bytecode references in normal Core/loader and vector artifacts. This is a declared dependency and artifact isolation guard, not a complete bytecode architecture proof. Run it before coverage and for every selected loader in CI.

The source-root policy stores whole canonical Path values explicitly rather than using Groovy collection concatenation with an Iterable Path. The three physical group contents are checked even when some loaders are unselected. CI runs the guard as a separate task before each loader compilation and injects two temporary negative cases (Core-to-Linux project dependency and Linux-to-Windows source root) into real Gradle configuration without modifying tracked files. A negative case must fail with its specific architecture diagnostic, not just any build error.

Minecraft assets, data packs, mixin configuration and associated asset license belong exclusively to platform/minecraft/shared/src/main/resources. Core contains domain logic, not the Minecraft resource pack. Loader assembly consumes the single shared tree; common's headless resource-contract tests use it only as test resources. The standalone Core and vector artifact verifier rejects game resource entries. No texture, recipe or translation content is changed by this migration.

Runtime host composition is isolated in platform/os/*/src/runtime/java. All three loader artifacts compile these same four runtime classes; standalone Core and loader diagnostics remain isolated. The binary verifier requires the runtime allowlist in loader artifacts and rejects diagnostic classes and linkage. HostPlatforms delegates directory policy selection to RuntimeHost. The world checkpoint consumer is wired separately.

### Dense ECS numerical baseline

Owner-local prepared queries now expose add, scaled-add and ordered double sum over live float rows of a chunk. The implementation uses the same LRMS scalar primitives as generational storage, validates both component field types and system permissions before writing, and never exposes a memory segment or column outside the callback. Structural changes remain frozen during traversal. Only live rows are processed; no extra payload allocation or implicit retry is introduced. The default prepared query binds the scalar provider. An explicit overload accepts an already selected FloatKernels provider; the same trusted region hooks now serve generational storage and ECS columns. The optional Vector companion is still excluded from normal loader artifacts. No reflection, automatic fallback, fused multiply-add, GPU or platform dependency is introduced. Ordered double reduction stays scalar in either mode.

### Population aggregation

Settlement population and logical placement counters now aggregate directly over the citizen identity query and archetype membership. They do not build a sorted snapshot of citizen identities, genomes, life profiles, lineage or block positions. Counts reflect live rows after admission, relocation and removal; no additional persisted state or cache invalidation protocol is introduced. The existing first-slice 256-citizen admission bound remains in force. This reduces unnecessary work for demographic and settlement overview callers; it is not a measured 100,000-citizen production implementation.

Birth planning now captures a bounded operation-local UUID-to-EntityRef index from live ECS rows. Parent resolution, duplicate-child detection and ancestry lookup use that same read-only index rather than repeating full scans. Duplicate UUIDs and over-capacity stores reject planning; the index is discarded before admission or rollback. It is not a persistent cross-partition index and adds no archive fields.

The world citizen session now owns a fixed 512-slot, 12 KiB LRMS UUID index (three long columns, 50% maximum occupancy). It is rebuilt from the authoritative ECS on open and published only after ordinary admission or a complete newborn transaction. It retains full UUIDs and generational handles, not physical row addresses. The current session has no committed citizen deletion or cross-partition migration operation: those will require an explicit index deletion/transfer protocol. Failed newborns never enter the index. The index is not persisted; the archive remains authoritative. Its allocation is included in the world citizen memory budget.

CitizenIdentityIndex now supports checked power-of-two sizing, exact-generation removal with backward-shift deletion, conditional handle replacement inside one registry, and cold rehash into another budgeted arena. Rehash preserves the source on refusal or success; the owner is responsible for publishing the replacement and retiring the old scope. WorldCitizenSession still uses its default fixed index and append-only committed citizen model. These primitives do not yet authorize cross-registry migration or permanent population deletion.

### Partitioned citizen storage (explicit Core API)

CitizenPartitionDirectory coordinates owner-local admission and exact-archetype ECS migration using per-partition LRMS UUID indices. Global UUID uniqueness is checked across attached partitions; lookup is O(partition count) expected, with no global per-citizen Java map. Index capacity and attachment are preflighted; expected ECS migration refusal leaves the source row and index intact. Successful transfer publishes the new registry-qualified address and removes the old binding without a further arena allocation. The caller must exclusively coordinate citizen membership and identity mutations, keep index arenas alive, and detach an empty index before closing its store. This is a Core-only storage migration API, not a gameplay settlement transfer: coordinates, settlement UUID, genome, life and lineage are unchanged. The Minecraft world session and archive format still use the bounded single-store model.

Balanced citizen admission now selects the least populated active attached partition, with stable partition-name tie breaking. It skips full or draining indices and retries each candidate at most once on ECS capacity or allocation refusal. Duplicate UUID and unknown settlement are terminal rejections. This is placement of new logical rows among existing stores, not automatic creation of partitions or migration of existing game-world residents.

### Elastic citizen partition pool

CitizenPartitionPool provisions at most one new partition per admission when existing active stores reject resource admission. A dedicated registry and shared hierarchical memory budget bound the number and size of stores. Index memory has a separate owner scope per partition. Failed provisioning rolls back registration, storage and index allocations. Empty partitions may be explicitly reclaimed in bounded batches; live citizens are never implicitly deleted. Storage-only removal requires an exact current EntityRef and does not implement gameplay death or persistence. This pool remains a Core API; the Minecraft session is still single-store.

Explicit bounded population balancing selects the most populated active store and the least populated active store with index capacity. It transfers only if their citizen counts differ by at least two, uses stable name/UUID ordering, and stops on the first resource refusal. Each successful transfer reports the previous and current qualified ECS references so callers can invalidate projections. This is count balancing, not measured CPU load balancing or geographic relocation. No partition is created during maintenance; draining stores are excluded and need separate evacuation. The caller schedules maintenance explicitly.

### Explicit citizen partition evacuation

A managed store can enter DRAINING, closing admissions while retaining outgoing migration. Evacuation processes at most the requested number of citizens in stable UUID order, trying each eligible active destination at most once per citizen (least populated first, name tie-break). It stops with a partial report on exhaustion; committed moves include both qualified references, remaining rows stay in the source and can be retried later. No new store is provisioned implicitly during evacuation. Empty draining stores are reclaimed only after their drain poll succeeds. This remains an owner-local Core storage operation, not a geographical move or a Minecraft lifecycle hook.

CitizenRegion is a stable dimension-qualified horizontal locality key. Region width is explicit (in blocks), negative coordinates use floor division, and unplaced/orphaned/out-of-territory residents are rejected rather than assigned invented coordinates. This is the routing key and validation boundary; automatic region-to-partition binding remains a later integration. Index differential tests compare seeded operations against a reference map on both memory backends. Quality thresholds are unchanged.

Scaffold movement regression tests exercise committed vertical ascents and descents, blocked and stale movement, invalid offsets and persistence across reload on both memory backends. Native deck admission checks WATERLOGGED directly in addition to the fluid-state hook. Loader CI publishes test XML and HTML even on failure and logs complete exception causes; strict coverage and mutation gates are unchanged.

NeoForge replaces the vanilla scaffold-descent predicate with its IBlockStateExtension.isScaffolding hook. Its loader-specific strict redirect preserves the hook result for every other block and additionally recognizes RealmScaffolding. Fabric and Forge keep the vanilla redirect. Regression tests exercise invalid scaffold offsets, both horizontal axes, typed terrain-route rejection, and pool registry ownership. No quality thresholds are relaxed.

Regression tests cover the exact scaffold install receipt and selected successor checkpoint, including mismatched pending identity, wrong territory, missing or corrupted receipt and rejection of overwrites. Evacuation tests cover a full ECS registry even when its UUID index has capacity and a terminal catalog incompatibility. Both memory backends are exercised for migration; no test or coverage gate is disabled.

Regression tests distinguish logical citizen capacity from physical registry and index capacity, reject stale directory bindings after replacement of the registry-owned store, and verify repair receipts advance the serial without debiting another installed scaffold. These are explicit boundary tests, not coverage exclusions.

Selected construction sequence regression coverage now exercises immutable ordinal-zero publication, strict adjacent paid ordinal advancement, wrong pending identity, skipped and replayed ordinals, predecessor verification, and corrupted receipt refusal. Resource translations added by parallel floor construction are sorted without modifying their values.

Scaffold-stock regression tests isolate permanent and temporary materials, reject unavailable or negative stock, reject foreign and released proposals, verify callback exclusion and exhaust/replenish the repair allowance without changing the installed count. Both memory backends are exercised with exact balance checks and zero retained reservations after close.

Pool lifecycle tests exercise seeded mixed admissions, removals, migrations, balancing and reclamation against an independent UUID-to-qualified-reference model on Heap and Native. A separate measured first-chunk budget fixture verifies local allocation refusal creates a second partition before the first reaches its logical or index capacity. Neither fixture assumes unmeasured allocator overhead or disables quality gates.

The citizen pool now supports explicit empty-store provisioning and targeted admission without fallback. Automatic admission uses the same provisioning transaction and reclaims the new empty store if first admission fails. A future region router can prepare a destination before moving citizens; this does not establish a persisted region-to-store map or constrain ordinary count balancing. Regression tests cover registration and memory refusal, explicit routing, duplicate and full admission, draining, stale references and complete reclamation on both memory backends.

CitizenSpatialPool owns an elastic pool and records one optional locality per partition, never per citizen. Unplaced residents use an explicit nonspatial locality. Synchronization resolves committed ECS positions against their settlement, tries matching active partitions only, and provisions one additional matching store if necessary. Refusal leaves identity and committed position intact; callers must retry synchronization and may observe temporary storage/position mismatch. Empty stores and locality records are reclaimed together. This owner-local primitive is not yet a Minecraft tick integration or a save format.

LRSP v1 is a cold resident-only spatial checkpoint: bounded partition records embed unchanged LRCT payloads, with an outer CRC32C over locality and payload bytes and atomic file replacement. Capture preserves pending-migration position/locality mismatches and excludes process-local handles. Duplicate citizen UUIDs across partitions, invalid widths/counts, corruption and trailing data are rejected. The demographic day and birth queue are not yet integrated; live ECS restoration and runtime integration remain separate work. The snapshot DTO and global duplicate set are cold heap allocations, not LRMS-accounted streaming recovery.

LRSP resident restoration now stages an owner-local spatial pool into an initially empty caller-owned registry. It reuses LRCT component initialization, assigns fresh qualified references, restores saved storage locality even when a migration is pending, and rolls back all staged citizens and arenas after any admission, provisioning or component failure. Tests cover full profiles, retryable migration, registry reuse and measured child-budget refusal on Heap and Native. This remains a cold resident-only checkpoint; births, demographic day, streaming budgeted decode and Minecraft world-session integration are still separate.

LRSP v2 appends a world-wide demographic day and ordered pending birth records under the outer checksum. Global validation binds each event to both parents' settlement, canonical child identity and conception day; duplicate child IDs, busy mothers and collisions with admitted residents are refused. Version 1 remains readable with its explicit empty demographic state. The resident-only restore method rejects nonempty demographic state; restoreCheckpoint returns the restored pool and detached events/day to the independent demographic owner. The active LRMS queue and game tick scheduling are not yet integrated; archive bounds are not a promise of runtime capacity.

CitizenDemographicState owns an explicit LRMS budgeted birth queue and monotonic clock. Active checkpoint restoration stages the queue first, preserves its inspection order, and closes it if resident restoration fails. The owner must close demographic memory and retire the resident pool separately. New events verify actual parent settlement membership and canonical identity; trusted gameplay must respect reserved child IDs and commit/cancel birth outcomes. The global queue uses the existing linear scan/shift implementation; large-queue scaling and newborn component transactions remain future work.

Due spatial births resolve authoritative parents and ancestry across ECS partitions using the existing bounded CitizenBirthPlanner. The newborn is unplaced and receives inherited genome, life and lineage in an owner-local transaction; a rejected component removes the admitted UUID and row, and a newly provisioned failed store is reclaimed. Existing stores may retain reusable empty chunks within their budgets. Resource/storage refusal retains the event; invalid parents or biological eligibility cancel it. A measured admission-only budget regression forces optional component failure, retries the same event and verifies exact inheritance and zero retained memory after cleanup. This requires the complete demographic component catalog and remains a Core owner-local action, not Minecraft tick integration.

Optional caller-owned global UUID routing reuses LRMS CitizenIdentityIndex columns, mapping UUID to a generation-qualified partition handle, then to the partition-local ECS reference. A bounded per-partition Java map resolves the handle; no per-citizen Java map or scan is required in indexed mode. Attach/admit preflight global capacity; migration replaces the route without additional allocation and removal frees it. The original scan mode remains available for existing callers, and current checkpoint restore uses that mode. New pools may opt into the index; its arena lifetime is caller-owned. Differential seeded lifecycle tests run both modes on both memory backends, plus preexisting-row and global capacity fixtures. This is not a measured runtime speedup or a benchmark of 100,000 citizens.

Active LRSP restoration now accepts an explicitly caller-budgeted global route index. It preflights the total resident count and requires an empty index before allocating the demographic queue, rebuilds routes from new generation-qualified partition handles, and rolls back both global and local entries if resident restoration fails. A full table still permits migration and removal. Repeated restore/reclaim uses the same index, with tests for capacity, dirty input, component failure, indexed newborn rollback and successful retry on both memory backends. Runtime route metadata remains derived, never serialized; scan-mode restore is still available.

Global UUID routes can now grow explicitly at an owner-local maintenance boundary. The caller supplies an independent LRMS arena, strictly greater power-of-two capacity, and keeps both arenas alive during rehash. Only a successful copy publishes the replacement; refusal preserves the previous index and no ECS handles change. The caller closes the retired scope after success. An active LRSP restore regression covers allocation refusal, full-table admission, successful growth, retirement of the old arena, new admission, migration, demographic preservation and complete cleanup on both backends. Automatic capacity selection and growth scheduling are not implemented.

Managed active checkpoints select a bounded power-of-two global routing table from the saved resident count. Admission and due birth preflight grow the owned table geometrically before resident creation; both generations are charged during rehash and the retired scope closes only after publication. A hard ceiling or allocation refusal retains existing residents and due events. A successful growth may remain committed even if subsequent resident allocation refuses, allowing reuse on retry. Managed routing is a synchronous owner-local operation and must be explicitly closed after all stores are reclaimed; externally owned route mode remains unchanged. Tests cover initial sizing, failure before publication, growth under pressure, hard limits, migration and births on both backends.

CitizenBirthQueue now allocates its event payload, stable slot links, child UUID index and mother UUID index in one atomic LRMS column batch. The physical insertion order and independent inspection cursor are preserved through retry, append and removal; removal recycles a slot instead of shifting payload rows. Lookup and duplicate/busy-parent checks are expected constant time, with index deletion cost dependent on hash clusters. Duplicate child UUID takes precedence over mother-busy for malformed overlapping identities. Memory is 88 bytes per event slot plus two 24-byte-per-slot power-of-two UUID tables (at most half occupied). Both the existing single-store session and spatial demographic owner use the updated memoryBytes calculation. A deterministic 10,000-operation differential test per backend compares the queue to an independent ordered list model; the new memory cost and performance are not yet benchmarked at scale.
