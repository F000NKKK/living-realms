# Foundation registry

Status: verified in CI run 47629491909 (core 174/174 PIT mutants killed, adapter 1/1; JaCoCo gates and JMH smoke passed).

RegistryBuilder<T> is a single-owner staging object; duplicate keys return typed RegistryError and never replace existing entries. RegistrySnapshot<T> copies membership, exposes immutable entries ordered by NamespacedId and provides map lookup with Option. Values must be immutable or otherwise safe for concurrent readers; the registry cannot deep-copy arbitrary generic values.

Registry<T> begins empty at Revision.INITIAL. Full replacement stages the next snapshot outside the publication monitor; a short synchronized publication checks expected revision and swaps a volatile reference. Reads never acquire the writer monitor. Old snapshots remain valid. Two writers cannot publish the same revision. Exhaustion returns typed failure, no wrap. For an exhausted supplied revision, exhaustion precedes stale checking. No callbacks or I/O under the publication monitor. Builders must not be concurrently mutated. Extension loading, codec validation and cross-registry transactional publication are later consumers, not promised by this API.

Quality: unit, null, duplicate, ordering, revision, immutable snapshot, concurrent writer and property tests; JMH lookup/freeze at 1024 entries; JaCoCo and PIT gates expanded. Full performance measurements remain separate from smoke tests.
