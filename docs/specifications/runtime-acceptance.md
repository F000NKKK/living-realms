# M8 — Runtime integration acceptance

Status: implementation complete, final CI required. M8.1 and M8.2 passed full CI (47668557638 and 47669923230). M8.3 loader builds passed on Fabric, Forge and NeoForge (47673658883); common coverage failed at the interrupted-wait handler. Final commit must pass the existing quality gates without exclusions.

| Contract | Evidence |
| --- | --- |
| Owner-confined monotonic logical ticks, partition quotas, fairness | SimulationRuntimeTest |
| Bounded detached admission, revision and target validation, separate result quota | SimulationRuntimeTest |
| Startup rollback, nonempty-store and independent-lease shutdown safety | SimulationSessionTest |
| Shared start/tick/stop, timeout and interrupted shutdown, fresh restart | ServerSimulationLifecycleTest |
| Full owner-side pipeline, independent reference model, balanced migration and exact LRMS accounting | SimulationSessionIntegrationTest |
| Loader event adapters | Three platform builds; actual Minecraft startup/shutdown smoke remains outstanding |

Integrated fixture: 192 entities across three partitions, 60 scheduling rounds per backend, two admitted worker jobs per round, two runtime tick calls per round. Each backend expects 80 applied results, 40 stale results (20 superseded revisions and 20 migrated targets), 40 entity migrations, deterministic rotating partition selection, 7,680 system row updates and zero final LRMS reservations. Result application precedes selected system execution; a completed proposal remains available across tracker reaping. Independent model checks population, route, every field and exact reservations at each round. JUnit waits only on the test owner between runtime calls, never inside production tick.

Acceptance: core/API/common build, all tests, 100% line and branch on existing gated classes, PIT >=95% with no uncovered mutations, three loader builds, full JMH smoke and 152/152 + 50/50 completeness. No hard latency gate from shared CI.

Remaining boundaries: loader adapters currently start empty sessions; game-specific partition creation, durable citizen identity, persistence, LOD, due-event scheduling and actual gameplay are not implemented by M8. Snapshot publication remains explicit; one scalar proposal per bound partition, no automatic retry or component-level freshness. Shutdown fails rather than silently discarding citizens or freeing live leases. Actual Minecraft startup and shutdown smoke are required before claiming platform runtime verification. M9 covers diagnostic accounting, controlled measurement and optional SIMD; production game simulation remains a later vertical slice.
