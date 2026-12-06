# Foundation acceptance — M0–M9

Status: automated foundation acceptance passed in CI 47678033402. This is a technical foundation, not a playable release. Final CI 47678033402 passed main and vector coverage, PIT (2168/2248 core, 9/9 common), artifact isolation, all three loader builds and complete 234-case matrices. Do not equate implementation with completed final acceptance.

## Evidence map

| Milestone | Delivered contract | Evidence |
| --- | --- | --- |
| M0–M6 | Budgeted primitive storage, owner confinement, generational handles, immutable revisioned snapshots and lease-safe reclaim | [Memory specification](foundation-memory.md); focused unit/property/concurrency tests |
| M7 | Archetype ECS, queries, systems, partition migration, distribution | [ECS acceptance](ecs-acceptance.md), [partition acceptance](partition-acceptance.md), 100k population endurance, CI 47668063574 |
| M8 | Global bounded ticks, validated detached proposals, server session and common loader lifecycle | [Runtime acceptance](runtime-acceptance.md), CI 47675581431 |
| M9.1 | Atomic logical budget accounting and on-demand session/JVM diagnostics | [Profiling protocol](memory-profiling.md), CI 47675927863 |
| M9.2 | Confined bulk scalar float kernels, explicit optional vector companion | VectorFloatKernelsTest, vectorCoverage, vectorJar and jmhVectorSmoke in CI 47677755015 |
| M9.3 | Cross-artifact isolation, complete benchmark matrix, final gate evidence | CI 47678033402, SIMD report and artifact verification |

## CI acceptance gates

- Main core and common Java tests with existing per-class 100% line and branch gates; PIT threshold >=95% for existing main targets, report uncovered/surviving mutations. Optional vector code has a separate 100% JaCoCo gate and parity tests, not a separate PIT campaign.
- All Fabric, Forge and NeoForge builds without adding incubator flags. Normal core/loader JARs contain scalar runtime, no vector class or direct Vector API linkage. Optional vector companion contains vector implementation but not duplicated core classes; inspect class-file contents in CI.
- Existing stress cases including 100,000 simple ECS entities per backend, 200 logical update ticks, independent reference model and zero logical resource balance. Integrated session test exercises real snapshots, revision rejection, migrations and shutdown.
- JMH: 152 population cases + 50 partition cases + 32 scalar/vector cases = 234 named configurations; additional foundation microbenchmarks are outside these three matrices. Complete finite time/allocation results required, no shared-runner timing gate. Upload JSON and Markdown summaries, test and coverage reports, vector companion.
- Tool regression tests cover missing/duplicate/invalid measurements and isolation-check rejection.

## Reproduce

```bash
./gradlew -Pplatforms=none :modules:core:build :modules:api:build :platform:minecraft-common:check
./gradlew -Pplatforms=none :modules:core:pitest :platform:minecraft-common:pitest
./gradlew -Pplatforms=none :modules:core:vectorCoverage :modules:core:vectorJar :modules:core:jmhVectorSmoke
python3 tools/analyze_vector_jmh.py modules/core/build/jmh/vector-smoke.json modules/core/build/jmh/vector-smoke.md --require-complete
python3 tools/verify_foundation_artifacts.py modules/core/build/libs --require-vector
./gradlew -Pplatforms=none :modules:core:jmhEcs :modules:core:jmhPartition :modules:core:jmhVector
```

The optional companion requires Java 25 with `--add-modules=jdk.incubator.vector`, the matching core artifact and explicit calls to VectorFloatKernels. No automatic dispatch or production loader packaging. SIMD speedup must be measured on target hardware; use the complete report, not a cherry-picked smoke number.

## Boundaries and next vertical slice

1. Actual Minecraft client/server startup and shutdown smoke on all loaders is outstanding. Compile success does not prove in-game execution. Empty session defaults are provisional; no persistent citizens yet.
2. Controlled host JFR/NMT/RSS and sustained latency measurements remain outstanding; logical LRMS zero does not demonstrate physical leak freedom.
3. No claim of 100,000 fully simulated citizens at 20 TPS, representative gameplay workload, million-entity support or SIMD acceleration on every CPU. Scalar remains default.
4. Proceed with existing roadmap: Spatial Engine registry, revisions, indexing, permissions and persistence, followed by Realm Wand and sample-driven road construction. Preserve core/loader separation, LRMS ownership and quality gates. Do not create placeholder modules for future features.

## Diagnostic SIMD observations from final CI

100k live rows, one smoke operation: add HEAP 43.671 us scalar / 192.376 us vector (0.23x), NATIVE 52.417 / 2.742 us (19.12x); scaled add HEAP 62.084 / 297.888 us (0.21x), NATIVE 84.797 / 7.018 us (12.08x). HEAP vector measured about 1.20/1.82 MB JVM allocation per operation; NATIVE 161/3374 B/op. These short measurements show backend-dependent behavior, not a sustained speedup; scalar remains the normal path.
