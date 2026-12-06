# ADR 0007 — Mandatory Living Realms Memory System

Status: accepted architectural decision; implementation and performance validation pending.

## Context

The target population and asynchronous simulation require predictable resource lifetimes, bounded memory and low steady-state allocation. Java 25 does not have Rust's borrow checker or deterministic destruction of ordinary heap objects.

## Decision

Living Realms Memory System (LRMS) is the mandatory ownership and storage infrastructure for all Living Realms ECS stores and simulation-owned resources, including population, economy, logistics, AI batches, spatial working sets, event queues, job scratch buffers, immutable read snapshots and pending results. No ECS implementation may bypass the memory contract. Platform objects and foreign APIs remain managed by their own owners; LRMS coordinates leases and cleanup callbacks but must not free borrowed Minecraft resources.

Support primitive heap and FFM native storage behind compatible typed contracts. Use native arenas for explicitly scoped resources and primitive heap arrays when measurements favor them. Heap memory remains GC-managed; deterministic release means returning logical ownership and dropping references, not forcing GC. Prefer allocation-free steady-state kernels, batched ownership and SoA/AoSoA. No Unsafe, per-citizen arena, custom JVM, mandatory native library or implicit cleaner-based primary cleanup.

Memory scopes follow process, world, partition, snapshot and job lifetimes. Account bytes before allocation, roll back on failure, reject capacity with typed errors, and publish ownership only after initialization. Confined scopes are owned by one thread; shared snapshots use explicit leases and retirement after readers quiesce. Cancellation requests do not revoke live memory. Closing resources must respect thread affinity and dependency order. Native memory is never reclaimed while active tasks retain a lease. ECS uses generation-checked handles, never durable identity or raw addresses.

## Consequences

Memory System is a Foundation milestone and release gate before production ECS/simulation integration. Build and verify budgets, scopes, allocators, columns, leases, handles, lifecycle and diagnostics before introducing dependent ECS features. Reference heap repositories remain useful for small domains and tests but are not the ECS backend. Benchmark heap/native and scalar/SIMD on equivalent workloads; no unconditional speedup or zero-GC claim. See [Memory specification](../specifications/foundation-memory.md) for implementation sequence and acceptance.
