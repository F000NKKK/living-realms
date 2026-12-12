package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistrationError;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionState;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/**
 * Owner-local elastic citizen store pool. The supplied registry must be empty
 * and exclusively managed here; its arena belongs to the caller. Each index
 * has its own scope, allowing empty partitions to return their memory.
 * This pool is a storage primitive, not a persisted world or death policy.
 */
public final class CitizenPartitionPool {
    public record Configuration(int entities, int indexSlots, int registryBytes, long partitionBytes) {
        public Configuration {
            CitizenIdentityIndex.memoryBytes(indexSlots);
            if (entities <= 0 || entities > CitizenPopulation.MAX_ADMISSION_ROWS || entities > indexSlots / 2
                    || registryBytes <= 0 || partitionBytes < registryBytes) {
                throw new IllegalArgumentException("Invalid citizen partition configuration");
            }
        }
    }

    public sealed interface Failure permits DirectoryRejected, RegistrationRejected, MemoryRejected {}
    public record DirectoryRejected(CitizenPartitionDirectory.Failure cause) implements Failure {}
    public record RegistrationRejected(PartitionRegistrationError cause) implements Failure {}
    public record MemoryRejected(MemoryError cause) implements Failure {}

    private final PartitionRegistry registry;
    private final CitizenPartitionDirectory directory;
    private final MemoryBudget budget;
    private final MemoryBackend backend;
    private final ComponentTypeRegistry catalog;
    private final Configuration configuration;
    private final Map<PartitionRef, MemoryScope> indexScopes = new HashMap<>();
    private long nextName;

    public CitizenPartitionPool(PartitionRegistry registry, MemoryBudget budget, MemoryBackend backend,
            ComponentTypeRegistry catalog, Configuration configuration) {
        this.registry = requireNonNull(registry);
        this.budget = requireNonNull(budget);
        this.backend = requireNonNull(backend);
        this.catalog = requireNonNull(catalog);
        this.configuration = requireNonNull(configuration);
        if (registry.size() != 0) throw new IllegalArgumentException("Citizen pool requires an empty registry");
        directory = new CitizenPartitionDirectory(registry);
    }

    public int partitionCount() {
        registry.size();
        return indexScopes.size();
    }

    public Option<EntityRef> referenceFor(UUID citizen) {
        return directory.referenceFor(citizen);
    }

    /** At most one new partition is attempted after existing candidates refuse capacity or memory. */
    public Result<EntityRef, Failure> admit(SettlementRegistry settlements, UUID citizen, UUID settlement) {
        var existing = directory.admitBalanced(settlements, citizen, settlement);
        if (!existing.isErrAnd(CitizenPartitionDirectory::resourceRefusal)) {
            return existing.mapErr(DirectoryRejected::new);
        }
        long name = nextName;
        nextName = Math.incrementExact(nextName);
        return registry.register(new NamespacedId("livingrealms", "citizen_partition_" + name))
                .<Failure>mapErr(RegistrationRejected::new)
                .andThen(partition -> createAndAdmit(partition, settlements, citizen, settlement));
    }

    private Result<EntityRef, Failure> createAndAdmit(PartitionRef partition, SettlementRegistry settlements,
            UUID citizen, UUID settlement) {
        var scope = new MemoryScope(budget, backend);
        boolean retained = false;
        boolean attached = false;
        try {
            var opened = registry.openStorage(partition, budget, backend, configuration.registryBytes(),
                    configuration.entities(), catalog, configuration.partitionBytes());
            if (opened.isErr()) return err(new MemoryRejected(opened.err().toOptional().orElseThrow()));
            var arena = scope.allocateArena(CitizenIdentityIndex.memoryBytes(configuration.indexSlots()));
            if (arena.isErr()) return err(new MemoryRejected(arena.err().toOptional().orElseThrow()));
            var attachment = directory.attach(partition, catalog, arena.ok().toOptional().orElseThrow(),
                    configuration.indexSlots());
            if (attachment.isErr()) return err(new DirectoryRejected(attachment.err().toOptional().orElseThrow()));
            attached = true;
            var admitted = directory.admit(partition, settlements, citizen, settlement);
            if (admitted.isErr()) return err(new DirectoryRejected(admitted.err().toOptional().orElseThrow()));
            indexScopes.put(partition, scope);
            retained = true;
            return admitted.mapErr(DirectoryRejected::new);
        } finally {
            if (!retained) {
                if (attached) directory.detach(partition);
                try {
                    registry.closeStorage(partition);
                } finally {
                    try { scope.close(); } finally { registry.unregister(partition); }
                }
            }
        }
    }

    public Result<EntityRef, CitizenPartitionDirectory.Failure> migrate(UUID citizen, PartitionRef destination,
            int chunkCapacity) {
        return directory.migrate(citizen, destination, chunkCapacity);
    }

    /** Explicit bounded maintenance; no movement or allocation on an implicit timer. */
    public CitizenPartitionDirectory.BalanceReport rebalance(int limit, int chunkCapacity) {
        return directory.rebalance(limit, chunkCapacity);
    }

    /** Stop admissions to a managed store while leaving outgoing migration available. */
    public boolean beginDrain(PartitionRef partition) {
        registry.size();
        return indexScopes.containsKey(requireNonNull(partition)) && registry.beginDrain(partition);
    }

    public Result<CitizenPartitionDirectory.EvacuationReport, CitizenPartitionDirectory.Failure> evacuate(
            PartitionRef partition, int limit, int chunkCapacity) {
        return directory.evacuate(partition, limit, chunkCapacity);
    }

    /** Storage-only removal after the caller has resolved persistence and dependent state. */
    public boolean remove(UUID citizen, EntityRef expected) {
        return directory.remove(citizen, expected);
    }

    /**
     * Reclaim at most limit empty partitions in stable name order. Never remove
     * live citizens, and do not close a nonempty ECS store with unrelated rows.
     * The pool does not expose background jobs; callers must not attach them.
     */
    public int reclaimEmpty(int limit) {
        if (limit < 0) throw new IllegalArgumentException("Negative reclamation limit");
        int reclaimed = 0;
        for (var partition : registry.snapshot()) {
            if (reclaimed == limit) break;
            var scope = indexScopes.get(partition);
            if (scope == null) throw new IllegalStateException("Partition registered outside citizen pool");
            if (registry.storage(partition).toOptional().orElseThrow().size() != 0) continue;
            if (registry.state(partition).isSomeAnd(PartitionState.DRAINING::equals)
                    && !registry.pollDrain(partition)) continue;
            if (!directory.detach(partition)) throw new IllegalStateException("Nonempty index for empty partition");
            registry.closeStorage(partition);
            scope.close();
            registry.unregister(partition);
            indexScopes.remove(partition);
            reclaimed++;
        }
        return reclaimed;
    }
}
