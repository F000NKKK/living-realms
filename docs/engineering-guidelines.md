# Living Realms Engineering Guidelines

- Java 25, idiomatic records for immutable value types, composition over inheritance.
- Keep responsibilities local; no giant entity classes or dependency cycles.
- Core code must compile without game classes. Public contracts are explicit and versioned.
- Prefer namespaced identifiers, immutable snapshots, explicit ownership and deterministic seeds.
- Separate simulation time from wall-clock time; profile before optimizing.
- Never access mutable game state from worker threads; validate revisions on commit.
- Model failure and cancellation explicitly. Do not silently duplicate resources or discard saved data.
- Tests accompany domain changes. Dedicated server, client, migration, multiplayer and performance tests are separate gates.
- Avoid direct GPU API calls. Keep client entrypoints isolated.
- Record consequential architecture decisions in ADRs. Use small, coherent commits.

## Performance and concurrency

- Design for partitionable batches and explicit ownership from the start; parallelize independent jobs rather than individual tiny operations.
- Use bounded, named CPU executors and virtual threads for blocking I/O. Never block the Minecraft tick waiting for a worker or use the common pool implicitly.
- Prefer primitive contiguous storage in measured hot paths. SIMD is optional and must preserve scalar behavior; keep incubator APIs isolated from the default runtime.
- Apply backpressure, cancellation, stale-result validation and per-tick commit budgets. Coordinate thread counts across executors.
- Add repeatable benchmarks and profiling metrics with each performance-sensitive subsystem. Record workload, hardware and loaded entities when publishing results.

See [ADR 0003](adr/0003-performance-first.md).

## Additional standards

- Follow [Java Style Guide](engineering/java-style.md), [Testing and Delivery](engineering/testing.md) and [Contribution Workflow](../CONTRIBUTING.md).
- Maintain behavior parity across Fabric, NeoForge and Forge. No loader-specific domain forks.
- Prefer asynchronous and SIMD-friendly designs in computation-heavy modules; retain scalar reference paths and explicit ownership. Performance targets require evidence.
- Keep player intent, permissions, resource conservation and learning provenance explicit. Do not introduce mandatory preset buildings or hard dependencies on integrations.
- Document accepted requirements separately from proposed design and measured results. Update the relevant specification and ADR when behavior or contracts change.

## Foundation contracts

Expected failures use typed Result and structured error records; normal absence uses Option. Use Java-style static Prelude factories. Prefer explicit injected handlers, domain-owned repositories, consistent revisioned snapshots, post-commit events and a logging port. See [Foundation](specifications/foundation.md). No generic CRUD framework or speculative abstraction without a consumer.

## Stage quality gates

Every stage requires comprehensive contract, boundary, branch and failure tests, measurable coverage, property and mutation checks where applicable, concurrency verification for shared state, and reproducible performance benchmarks for hot paths. See [testing](engineering/testing.md). No next implementation stage is considered complete until its required gates pass or limitations are explicitly reviewed.

## Stable constants

No magic strings or numbers for domain semantics, configuration, limits or protocol identifiers. Feature-owned typed catalogs derive keys from common roots; tests share constants except independent compatibility fixtures. Follow the mandatory Java Style Guide policy.

Use static requireNonNull(value) guards without redundant parameter-name string literals. See Java Style Guide.

## Memory ownership and allocation

Prefer primitive columns, reusable buffers and allocation-free steady-state kernels. Native memory uses scoped FFM arenas and explicit ownership, bounded budgets and deterministic release; ordinary Java objects remain GC-managed. No Unsafe or per-entity native allocation. Benchmark heap and off-heap alternatives before selection. See [Foundation memory](specifications/foundation-memory.md).

All production ECS and simulation-owned storage/resources must use Living Realms Memory System ownership, allocation and accounting contracts. No unmanaged bypass. Resource release must be owner-affine and wait for lease quiescence; cancellation alone is not proof of safe release. Cold Java DTOs and foreign borrowed objects are exceptions to native-storage requirements, not to explicit ownership boundaries. See ADR 0007.
