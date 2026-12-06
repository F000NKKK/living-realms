# Foundation identity and revisions

Status: verified in CI run 47627802933 (145/145 PIT mutants killed, coverage gates and JMH smoke passed).

NamespacedId uses lowercase ASCII namespace and path, explicit colon, no implicit namespace or normalization. Parsing external input returns Result with InvalidNamespacedId. Direct record constructors are trusted invariant boundaries. Ordering is namespace then path. IDs are logical identifiers, not filesystem paths; never concatenate untrusted IDs into filesystem locations. No arbitrary path traversal semantics.

Persistent feature IDs will be separate UUID-backed records (ZoneId, CitizenId, SettlementId) created when their owning domains are implemented. IdGenerator is injectable; random() uses UUID.randomUUID. Tests can supply fixed or deterministic generators. UUID uniqueness is probabilistic; stores still reject duplicates.

Revision is a nonnegative long, initial zero, scoped to one owner. next returns RevisionExhausted at Long.MAX_VALUE, never wraps. Comparing revisions from unrelated owners is not meaningful. Revision.of validates externally supplied counters. Repository expected-revision checks and atomic publication will be implemented in their own stage.

EntityHandle stores nonnegative int slot and generation; packed combines both in a long. Handles are process-local and not persistent identity. A future allocator must validate generation and retire slots on generation exhaustion; this record alone does not detect stale handles. No global mutable counter or allocator is introduced without a consumer.

Tests cover malformed inputs, ordering, overflow, packing, concurrent UUID generation and reproducible property checks. JMH measures parsing, revision increment and packing. The common coverage and mutation gates apply. Benchmark smoke is not a measured performance guarantee.
