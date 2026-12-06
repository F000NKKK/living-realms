# M7.9 Partition Management — acceptance checklist

Status: implementation complete, final CI and acceptance pending. Do not mark the milestone accepted until the final commit passes the gates below.

| Contract | Evidence |
| --- | --- |
| Bounded generational partition identity and ownership | PartitionRegistryTest, PartitionOwnershipTest |
| Qualified entity routing and migration, rollback | EntityRoutingTest, PartitionMigrationTest, PartitionMigrationMemoryValidationTest |
| Lifecycle, evacuation and identity reuse | PartitionLifecycleTest, PartitionLifecycleValidationTest, RandomizedPartitionStressTest |
| Detached execution, global budget and fairness | PartitionBackgroundTest, ParallelJobBudgetTest, DynamicPartitionDistributionTest, PartitionBackpressureValidationTest |
| Entity-bound results and stale input protection | EntityResultBatchTest, PartitionResultLifecycleTest, PartitionEntitySimulationTest |
| Shutdown, independent reader leases, surviving workers | PartitionShutdownValidationTest |
| Distribution scaling, allocation diagnostics | PartitionDistributionBenchmark, PartitionBackpressureBenchmark, partition-smoke.md |

Acceptance gates: core/API/common build, all unit and integration tests on both backends as applicable, per-class JaCoCo 100% line and branch, PIT >=95% with no uncovered mutations, Fabric/Forge/NeoForge builds, JMH smoke and complete 50-case partition summary. Preserve existing gates. Last fully verified workload baseline: 47664854051 (2032/2103 mutations, 97% rounded; 50/50 JMH smoke cases). Random stress CI 47665523920 failed the operation-coverage assertion; the revised generator retains that assertion and adds eligible-pair sampling. Final validation must confirm the fix and the new fixtures.

Non-goals: 100,000-entity performance (M7.10), production simulation coordinator (M8), automatic aggregate snapshot invalidation and transactional merge. Smoke timings are diagnostics, not throughput claims. No new production API or runtime dependency.
