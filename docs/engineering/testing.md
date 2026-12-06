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
