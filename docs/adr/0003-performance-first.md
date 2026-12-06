# ADR 0003 — Performance-first execution

Status: accepted design direction; implementation and benchmarks pending.

Living Realms targets large logical populations on Fabric, NeoForge and Forge. Prefer data-oriented, parallel and asynchronous designs wherever measured benefits justify their complexity. Correctness, predictable tick latency and interoperability are hard constraints.

## Execution

- Server thread owns Minecraft world access and authoritative commits. No worker may mutate world state or access mutable loader/mod objects unless their specific API explicitly guarantees safety.
- Separate bounded CPU executors for latency-sensitive simulation and bulk generation/training; total concurrency is coordinated and configurable, leaving headroom for Minecraft and other mods. Work stealing may distribute independent tasks. No implicit common-pool execution.
- Virtual threads for blocking I/O with bounded admission and resource limits, not one CPU-bound thread per citizen. No waiting on futures or I/O on the game thread.
- Jobs declare read/write sets, dependencies, priority, cancellation and revision tokens. Schedule independent partitions concurrently; merge in a deterministic order where required. Bound queue count and bytes, and reject/coalesce stale work.
- Capture snapshots incrementally on the owner thread. Workers use immutable or exclusively owned data. Apply validated, budgeted results in the server thread; handle shutdown, dimension unload and cancellation explicitly.
- GPU resources belong to the render thread; prepare immutable geometry and visibility data off-thread as supported by Minecraft.

## Data and SIMD

Use primitive arrays, SoA or AoSoA for hot ECS columns, chunk-local masks and contiguous batches. Keep object-oriented APIs at cold boundaries. Avoid unnecessary allocations, boxing and false sharing in measured hot paths. Prefer word-level bit operations and JIT autovectorization before explicit SIMD.

JDK 25 Vector API (JEP 508) is incubating. Provide scalar reference kernels and an isolated optional Vector API backend using preferred vector species, masked tails and safe handling of overflow/NaN. Default distribution must start without --add-modules=jdk.incubator.vector; detect availability without eagerly loading vector-linked classes. Verify launcher and loader compatibility before shipping the optional backend. No mandatory preview/incubator JVM flags, native libraries or GPU compute. SIMD and scalar kernels must agree under documented numeric tolerances.

## Verification

Benchmark with JMH and scenario runners; use JFR and in-game profiling. Measure p50/p95/p99 tick time, worker CPU, allocation rate, GC pauses, resident memory, queue latency, throughput and world-commit cost. Test 100, 1,000, 10,000 and 100,000 logical citizens under specified hardware, loaded entity counts and workload. Maintain scalar/SIMD parity, race/cancellation tests and repeatable fixtures. Target 20 TPS, not an unconditional performance guarantee. Do not equate 100,000 logical citizens with 100,000 active Minecraft entities.

References: https://openjdk.org/jeps/508 and https://docs.oracle.com/en/java/javase/25/core/virtual-threads.html

Memory ownership and storage infrastructure are further specified by [ADR 0007](0007-memory-system.md), which makes the shared Memory System mandatory for ECS and simulation-owned resources.
