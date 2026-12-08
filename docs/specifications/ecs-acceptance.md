# M7 — Entity Component System acceptance

Implementation complete; final validation of the current commit is required before marking M7 accepted.

## Evidence

- M7.1–M7.8: owner-confined storage, primitive columns, qualified generational identities, archetype transitions, prepared queries, deferred commands and deterministic system execution; existing focused unit/property tests and PIT.
- M7.9: see [partition acceptance](partition-acceptance.md). Full build 47665874680 passed, including randomized lifecycle, migration accounting and coordinated shutdown.
- M7.10: 152 population cases (100/1,000/10,000/100,000, HEAP/NATIVE) plus 50 partition distribution cases. Automated completeness reports must both pass.
- EcsPopulationEnduranceTest: 100,000 entities per backend, 200 logical ticks, 400 migrations and 84 worker jobs per backend; independent state and exact LRMS accounting. Core build 47667794413 passed this test; final commit must rerun it.

## Diagnostic baseline (100,000 entities)

JMH smoke is short (one 100 ms warmup, one 100 ms measurement, one fork), not a controlled benchmark. Times below are rounded ms per complete population operation.

| Operation | HEAP | NATIVE | Run |
| --- | ---: | ---: | --- |
| Local handle read | 8.63 | 8.18 | 47666754290 |
| Dense query | 4.58 | 4.23 | 47666754290 |
| Sequential system tick | 8.91 | 7.79 | 47666754290 |
| Warm lifecycle | 40.52 | 42.31 | 47666754290 |
| Structural round trip | 140.32 | 124.15 | 47666754290 |
| Warm migration | 82.72 | 84.22 | 47667030933 |
| Cold migration | 99.28 | 87.56 | 47667030933 |
| Serial snapshot reduction (4-worker configuration) | 0.678 | 0.717 | 47667030933 |
| Parallel reduction (4 workers) | 0.653 | 0.638 | 47667030933 |
| Capture/publish/reduce (4 workers) | 8.49 | 9.47 | 47667030933 |

Local lookup baseline allocated about 2.15 MB/op and structural round trips about 325–329 MB/op. The last-chunk cache and constant-entry archetype metadata cache target concrete allocation sites; do not claim improvement until measured. Parallel reductions include worker waits and merge; full capture dominates this lightweight scalar workload. Avoid bulk structural change or migration every tick; schedule bounded work in M8.

## Acceptance gates

Core/API/common build, all unit/property/integration tests, per-class JaCoCo 100% line and branch, PIT >=95% with no uncovered mutations, all three loader builds, full JMH smoke and complete 152/152 ECS and 50/50 partition matrices. Any failure blocks closure. No timing threshold on shared CI runners. Controlled measurements: :modules:core:jmhEcs and :modules:core:jmhPartition; preserve JSON and analyzer output.

## Handoff to M8/M9

M8: explicit simulation coordinator, owner tick budgets, bounded queues, stale-result policy, fair scheduling, cancellation and shutdown with real loader lifecycle adapters. M9: controlled-host profiling, process RSS/native diagnostics, allocation attribution and optional scalar/SIMD parity. No claim of 100,000 fully simulated colonists at 20 TPS, real game integration, full native leak detection, transactional rollback of system writes or one million entities. Baseline uses simple primitive fields; representative gameplay load is separate.

### Repeated endurance diagnostics (M9)

The existing 100,000-entity HEAP/NATIVE test remains part of the ordinary build with one cycle per backend. The separate profileEcsMemory task repeats the same assertions (200 ticks, 400 migrations and 84 worker jobs per cycle), captures baseline/populated/after-workload/drained/released logical and JVM checkpoints, and asserts both bytes and token count zero after full release. It supports optional JFR and HotSpot exit NMT statistics. See [memory profiling](memory-profiling.md). The manual ECS memory diagnostics workflow targets all three operating systems; it is not a controlled-host performance result or a substitute for real citizens.
