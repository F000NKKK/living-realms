# Foundation memory and ownership

Status: accepted mandatory infrastructure for all ECS and simulation-owned resources (ADR 0007); confined native int column prototype implemented; verification pending CI.

Use primitive heap arrays and stable Java 25 Foreign Function and Memory API (Arena, MemorySegment) as alternative storage backends. Ordinary Java objects remain GC-managed. No Unsafe, custom JVM, JNI or mandatory native access flags for basic segment allocation. Do not equate native storage with guaranteed speedup. Prefer allocation-free steady-state primitive kernels, SoA/AoSoA, batch processing and deterministic ownership. Benchmark against heap arrays on representative workloads before choosing off-heap storage.

NativeIntArray owns one confined arena; positive fixed length, zero initialization, native int layout, checked access, explicit close exactly once by owner thread. try-with-resources provides deterministic release even on exception. Constructor releases arena if allocation fails; fatal allocation errors are rethrown, not ordinary domain errors. Wrapper objects remain on heap. No raw address exposure. Do not share confined arrays across workers or close from a foreign thread.

Future implementation: bounded world/process native memory budgets with overflow-safe reservations and rollback, shared arena leases with coordinated reader quiescence, per-worker scratch regions, aligned linear/slab allocation, reusable generation-checked handles, primitive columns/bitsets and scalar/SIMD parity. No GC-dependent cleaner as primary lifetime mechanism; no per-citizen arena; no unbounded native allocation. Allocate at partition or batch scope, release at explicit lifecycle boundaries. Worker-local native allocation must be created/closed on that worker. Shared segments do not by themselves guarantee thread safety or atomicity; ownership or synchronization is still required. Cross-thread read snapshots require explicit lifetime coordination.

Measure allocation bytes/op, native reserved bytes, RSS, GC pauses, throughput, tick latency p50/p95/p99 and lifecycle leaks. JMH compares identical 100k-element int update loops using heap and native storage. This is a prototype, not verified 100k-citizen throughput. Tests cover parity, bounds, zero initialization, closure, wrong-thread access and properties. Allocation failure cleanup now has a package-private injected allocation seam; the native column and accounting classes enter strict per-class coverage and mutation gates. Do not force machine OOM in CI. Native memory budget and multi-thread leases are prerequisites before gameplay integration.

## Mandatory system boundary

Living Realms Memory System (LRMS) owns allocation, accounting, leases, reuse and resource lifetime for ECS and simulation-owned storage. This includes component columns, entity slots, archetype/chunk storage, indexes and masks, virtual/aggregate simulation, AI and pathfinding scratch, economy/logistics batches, job inputs/results, event buffers and read snapshots. Cold command/DTO objects may remain ordinary Java objects; they are not required to become native structures. Foreign Minecraft/mod objects are borrowed or adapter-owned, never freed by LRMS without an explicit ownership contract. External resources such as files and GPU objects use owner-affine lifecycle adapters, not arbitrary native memory release.

## Implementation milestones (ordered)

| Stage | Deliverable | Gate |
| --- | --- | --- |
| M0 | NativeIntArray prototype, heap/native parity and fault injection | Full coverage of allocation failure and cleanup |
| M1 | MemoryBudget, reservations, accounting and typed errors | Overflow, limits, rollback, concurrent admission |
| M2 | MemoryScope, owner-affine resource registration, deterministic reverse cleanup | Partial startup, exception, repeated close, world unload |
| M3 | MemoryAllocator, heap/native backends, aligned arena and linear scratch | Bounds, alignment, reuse, allocation failure, parity |
| M4 | Primitive columns (int, long, float, double, byte), bitsets, primitive collections | Bulk operations, bounds, zeroing, property tests |
| M5 | Slab allocator and generational slots | Stale handles, exhaustion, retirement, free-list integrity |
| M6 | Shared memory leases, immutable snapshots, retirement | Reader/writer races, no premature free, cancellation and quiescence |
| M7 | ECS storage integration: SoA/AoSoA, partitions, sparse sets or archetype chunks | Component lifecycle, migration, deletion, stable IDs |
| M8 | Job system and simulation integration | Bounded scratch, ownership handoff, stale results, cancellation, shutdown |
| M9 | Memory diagnostics, leak checks, optional SIMD and scenario validation | Heap/native and scalar/SIMD parity, measured allocation/latency/RSS |

M1–M6 form the required production ECS storage foundation. M7–M9 integrate with the ECS/runtime implementation milestones; no production simulation bypass. Prototype work may proceed behind isolated tests. No arbitrary numeric budgets are fixed before profiling/configuration design.

## Ownership and cleanup protocol

Reserve capacity before allocation; commit accounting only on successful initialization; roll back both physical allocation and reservation on failure. Scopes transition OPEN -> CLOSING -> CLOSED, reject new allocations when closing, and release owned children in reverse dependency order. Define idempotence at scope/lease layer; low-level confined arena close retains JDK semantics. Cleanup failures are reported without abandoning other independent cleanup. Stop admission, request cancellation, quiesce jobs, retire snapshots, release leases and then close arenas on their proper owning thread. Never force free a segment used by a running worker; on shutdown timeout retain safety and report outstanding ownership. Avoid blocking tick/render threads while awaiting quiescence. Heap backend releases logical ownership and references, not deterministic physical heap reclamation.

## Acceptance and measurement

Every ECS component store declares ownership, allocator/backend, accounting policy, lifetime and access mode. No direct unmanaged allocation of hot simulation storage outside LRMS. Verify no reservation/lease leaks after repeated load/unload, failed initialization, cancelled jobs and rejected commits. Use deterministic failure injection, property tests, concurrency stress (including JCStress where appropriate), mutation checks and 100% line/branch gates for implemented contracts. Test allocation budget invariants and scalar/heap/native parity. Record allocation bytes/op, live/peak reserved native and logical heap bytes, process RSS, GC, throughput and p50/p95/p99 tick/queue latency. Measure 100, 1k, 10k and 100k logical citizens before claiming support; one million aggregate citizens remains exploratory. Steady-state zero allocation is a measured per-kernel objective, not a blanket claim.

## M0–M1 implementation update

NativeIntArray allocation failure is tested using an injected allocator and inspection of arena lifetime. MemoryBudget is a synchronized overflow-safe logical byte counter with fixed capacity, current reserved bytes and peak. reserve returns a typed error for nonpositive requests or insufficient capacity. MemoryReservation is an idempotent thread-safe accounting token; closing it is not physical deallocation. Allocators must close reservations only after freeing or relinquishing their resource. Budget accounting covers requested payload bytes, not JVM/native allocator overhead or RSS. No hierarchical budget or automatic association between the prototype native column and a reservation yet. These are prerequisites for M2/M3 integration. New quality gates configured; CI verification pending.

## M2 confined ownership implementation

M0–M1 verified in CI 47632347065 (262/262 core mutants killed). MemoryScope owns resources on its creating thread, shares a budget with child scopes, and closes in reverse registration order. Scoped native integer allocation reserves payload bytes before allocation and returns a borrowed IntColumn facade without a close method. On initialization failure, rollback releases the reservation; on successful cleanup, native memory closes before accounting. Duplicate registration in one scope and self-registration are rejected. Arbitrary external resources must be exclusively transferred by the caller; cross-scope aliasing or dependency cycles via manual registration are not automatically detected. Ordinary cleanup exceptions are aggregated and independent cleanup continues; fatal Error aborts cleanup and marks FAILED. Failed scopes are terminal and retain unclosed resources/accounting for diagnosis, not automatic retry. A closed child can be closed again safely. Manual early child close is supported. No shared-thread leases, hierarchy of independent budget limits, or general allocator abstraction yet. Allocation rollback tests use injected allocator faults; benchmarks measure scope lifecycle, not ECS throughput. CI verification of M2 pending.

## M3 backend selection (first increment)

M2 passed CI 47632845141: 299/302 core mutants killed (reported 99%), all configured gates passed. Three survivors still require review. MemoryScope now selects MemoryBackend.HEAP or NATIVE, defaults to NATIVE for compatibility, and propagates policy to children. The internal MemoryAllocator selects an OwnedIntColumn; both backends use the same reserve-before-allocation, non-owning facade and close-before-accounting-release path. HeapIntArray releases its backing reference on owner-thread close; GC determines physical heap reclamation. Metadata length/byteSize remains accessible after close for both backends, but data access is forbidden. Scope budget tracks logical payload, not allocator overhead. Prototype NativeIntArray remains public for baseline experiments; production ECS must use scopes. Tests cover both backends, injected allocation failure, affinity, bounds, lifetime, budget and property parity; JMH compares identical scoped 100k-element updates. Aligned multi-allocation arenas, linear/scratch allocator and hierarchical budgets remain M3 follow-up. CI verification pending.
