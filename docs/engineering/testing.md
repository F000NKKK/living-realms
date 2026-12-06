# Testing, profiling and delivery

Status: engineering requirements; not all gates are implemented in CI yet.

## Verification levels

1. Pure domain unit tests: invariants, boundary values, deterministic behavior, failure cases; run without Minecraft.
2. Scenario/property tests: compare spatial index to brute force, scalar to SIMD, inventory conservation, replay and simulation transitions.
3. Concurrency tests: dependency ordering, cancellation, backpressure, stale revisions, shutdown and ownership. No sleep-based assertions where a controlled scheduler can be used.
4. Integration tests: persistence round trip/migration/crash recovery, networking validation and third-party adapter contract fixtures.
5. In-game tests: client and dedicated server on Fabric, NeoForge and Forge, multiplayer permissions and zone rendering; test optional mods separately.
6. Performance: JMH microbenchmarks plus headless scenario runners and real server profiling/JFR. Record JDK, hardware, flags, loaded entities, sample size, warmup, heap, allocation, GC, p50/p95/p99 tick/queue latency and workload. Measure 100, 1,000, 10,000 and 100,000 logical citizens; optional million aggregate experiment. Avoid comparing different scenarios as if equivalent.

## CI

Use ./gradlew build for all loaders. Independent jobs run core and each platform with -Pplatforms=none/fabric/neoforge/forge. Preserve independent failure reporting and upload only appropriate artifacts. Build success is not a runtime smoke test. Never advertise performance or compatibility without evidence. Add formatter/static analysis and test-report publishing when selected and validated; do not present them as active gates yet.

## Definition of done

Document behavior and contracts, implement a coherent vertical slice, add tests, inspect concurrency/resource lifetime and failure handling, verify loader-specific effects on all affected platforms, update roadmap/status and ADRs for architectural changes. Profile hot path changes with comparable fixtures. If a gate cannot run, record the exact limitation rather than mark it passed.

## Releases

Maintain one mod version and a game/loader compatibility matrix. Pin toolchains and dependencies, use reproducible build inputs where possible, record changelogs, publish separate loader artifacts. License remains the owner's decision. No public distribution promise until licensing and runtime verification are resolved.

## Mandatory per-stage quality policy

No completed implementation stage without explicit test evidence. Every public contract gets success, failure, boundary, null (where relevant), branch, lazy evaluation and invariant tests. Use property-based tests for algebraic and numerical laws, mutation testing for assertion strength, concurrency stress tests for shared data and scheduling, and JMH for performance-sensitive code. If a method is not concurrent or performance-sensitive, explain why a dedicated stress/benchmark case is not applicable.

Foundation Types gates: 100% measured line and branch coverage per class, 95% initial mutation threshold with review of all surviving mutants (target 100% non-equivalent mutants). jqwik uses reproducible seeds and shrinking. Parallel-reader tests are not exhaustive memory-model proofs. Add JCStress for shared mutable or lock-free algorithms when introduced. JMH smoke checks execution only, not a latency regression threshold; full runs report allocation and timings on controlled hardware. Coverage never substitutes for meaningful assertions.

Run:
- ./gradlew -Pplatforms=none :modules:core:check
- ./gradlew -Pplatforms=none :modules:core:pitest
- ./gradlew -Pplatforms=none :modules:core:jmhSmoke
- ./gradlew -Pplatforms=none :modules:core:jmh

CI publishes reports even on failures. A stage is verified only after the actual gates pass; do not describe configured tools as successful runs. Review equivalent mutations, generated-code filters and coverage exclusions explicitly; never lower a gate merely to make CI green.

## Memory System and ECS acceptance gates

Before production ECS integration, verify budgets/reservations, fault rollback, deterministic scope cleanup, heap/native parity, primitive bounds, generational handles, shared leases and concurrent retirement. Test repeated world load/unload, cancelled/failed jobs, stale commits and partial startup with no leaked owned resources or accounting. Never induce actual OOM to test rollback; inject allocation failure. No premature free under active leases. Measure allocation bytes/op, native reserved bytes, logical heap accounting, RSS, GC and tick percentiles on equivalent workloads. Full controlled scenarios, not JMH smoke alone, establish performance claims.
