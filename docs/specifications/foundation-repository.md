# Foundation repository

Status: reference in-memory storage and read port implemented; CI verification pending.

RepositoryReader<ID,T,E> is a composable point lookup contract returning Result<Option<VersionedEntity<ID,T>>,E>. Absence is not a storage error. Domain-owned repositories define constrained query and mutation operations; the reference store is not a mandatory universal CRUD interface.

InMemoryRepository uses a volatile immutable membership snapshot and serialized writes. The store-wide revision starts at zero and increases for every successful create, replace or delete. Each entity receives the store revision of its last write. This prevents stale handles from becoming valid after deleting and recreating an ID within the same store lifetime. Revisions are scoped to this store; unrelated entity writes do not invalidate the entity's revision. Duplicate, missing, stale and exhausted operations return typed errors without publication. No mutable values or keys are allowed by the caller contract. Readers pin snapshots without writer locks. The reference implementation copies the map on every successful write, O(n), and is intended for small domains and tests, not 100k-citizen ECS workloads. Durable storage, atomic batches, unit of work, indexes, event publication and ownership-aware asynchronous commit are separate work. Hashing and equality of keys must be pure and bounded.

Tests cover successful mutations, snapshots, duplicate/missing/conflict, exhaustion, delete/recreate, nulls, concurrent writers, independent entity revisions and property parity. JMH smoke measures lookup, snapshot acquisition and reference copy-on-write replacement at 1024 entries. No measured scalability claim.
