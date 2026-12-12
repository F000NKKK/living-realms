package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthEvent;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthQueue;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenDemographicState;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenomeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineageStorage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPartitionPool;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPopulation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpatialArchive;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpatialPool;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static java.util.Objects.requireNonNull;

/**
 * World-owned spatial citizen lifecycle for the Minecraft Common adapter.
 * All calls are confined to the server owner. This is the new LRSP owner, not
 * a migration reader for the single-store LRCT file. Native movement/terrain
 * validation and projection scheduling remain the caller's responsibility.
 */
public final class WorldSpatialCitizenSession implements AutoCloseable {
    public record Configuration(int partitions, int blocksPerRegion, int birthCapacity,
            CitizenPartitionPool.Configuration storage, CitizenSpatialPool.RouteConfiguration routing) {
        public Configuration {
            requireNonNull(storage);
            requireNonNull(routing);
            if (partitions <= 0 || partitions > CitizenSpatialArchive.MAX_PARTITIONS
                    || blocksPerRegion <= 0 || birthCapacity <= 0
                    || birthCapacity > CitizenSpatialArchive.MAX_PENDING_BIRTHS) {
                throw new IllegalArgumentException("Invalid world citizen limits");
            }
        }
    }

    /** Position commit and spatial relocation are distinct transactions. */
    public record Placement(CitizenPosition.Rest rest, EntityRef reference,
            Option<CitizenSpatialPool.Failure> migrationRefusal) {}

    private final Path path;
    private final WorldSettlementSession settlements;
    private final MemoryScope scope;
    private final PartitionRegistry registry;
    private final ComponentTypeRegistry catalog;
    private final CitizenSpatialPool.ActiveCheckpoint active;
    private boolean dirty;
    private boolean closed;

    private WorldSpatialCitizenSession(Path path, WorldSettlementSession settlements, MemoryScope scope,
            PartitionRegistry registry, ComponentTypeRegistry catalog,
            CitizenSpatialPool.ActiveCheckpoint active, boolean dirty) {
        this.path = path;
        this.settlements = settlements;
        this.scope = scope;
        this.registry = registry;
        this.catalog = catalog;
        this.active = active;
        this.dirty = dirty;
    }

    public static WorldSpatialCitizenSession open(Path path, WorldSettlementSession settlements,
            MemoryBudget budget, MemoryBackend backend, Configuration config) throws IOException {
        requireNonNull(path);
        requireNonNull(settlements);
        requireNonNull(config);
        var builder = new ComponentTypeRegistry.Builder();
        for (var schema : List.of(CitizenPopulation.SCHEMA, CitizenPosition.SCHEMA, CitizenGenomeStorage.SCHEMA,
                CitizenLifeStorage.SCHEMA, CitizenLineageStorage.SCHEMA)) {
            builder.register(schema).ok().toOptional().orElseThrow();
        }
        var catalog = builder.build(Revision.INITIAL);
        var scope = new MemoryScope(budget, backend);
        boolean committed = false;
        try {
            // Bounded registry slot arena; independent of all resident store scopes.
            var arena = scope.allocateArena(Math.multiplyExact(config.partitions(), 64));
            if (arena.isErr()) throw new IOException("Cannot allocate world citizen partition registry: "
                    + arena.err().toOptional().orElseThrow());
            var allocated = PartitionRegistry.allocate(arena.ok().toOptional().orElseThrow(), config.partitions());
            if (allocated.isErr()) throw new IOException("Cannot initialize citizen partition registry");
            var registry = allocated.ok().toOptional().orElseThrow();
            Result<CitizenSpatialPool.ActiveCheckpoint, CitizenSpatialPool.RestoreFailure> restored;
            boolean missing = false;
            try {
                restored = CitizenSpatialPool.restoreStreamingCheckpoint(path, settlements.registry(), registry,
                        budget, backend, catalog, config.storage(), config.birthCapacity(), config.routing());
            } catch (NoSuchFileException absent) {
                missing = true;
                restored = CitizenSpatialPool.restoreManagedCheckpoint(
                        new CitizenSpatialArchive.Snapshot(config.blocksPerRegion(), List.of()),
                        settlements.registry(), registry, budget, backend, catalog, config.storage(),
                        config.birthCapacity(), config.routing());
            }
            if (restored.isErr()) throw new IOException("Cannot restore spatial citizens: "
                    + restored.err().toOptional().orElseThrow());
            var active = restored.ok().toOptional().orElseThrow();
            var session = new WorldSpatialCitizenSession(path, settlements, scope, registry, catalog, active, missing);
            committed = true;
            return session;
        } finally {
            if (!committed) scope.close();
        }
    }

    private void checkOpen() {
        if (closed) throw new IllegalStateException("World spatial citizen session is closed");
        registry.size();
    }

    public Option<EntityRef> referenceFor(UUID citizen) {
        checkOpen();
        return active.pool().referenceFor(citizen);
    }

    public int count() {
        checkOpen();
        return registry.snapshot().stream()
                .mapToInt(partition -> registry.storage(partition).toOptional().orElseThrow().size()).sum();
    }

    public int partitionCount() {
        checkOpen();
        return registry.size();
    }

    public Result<EntityRef, CitizenSpatialPool.Failure> admit(UUID citizen, UUID settlement) {
        checkOpen();
        if (active.demography().reserves(citizen)) return err(CitizenSpatialPool.Admission.DUPLICATE);
        return active.pool().admit(settlements.registry(), citizen, settlement).map(ref -> {
            dirty = true;
            return ref;
        });
    }

    private CitizenPosition positions(EntityRef ref) {
        var partition = registry.route(ref).toOptional().orElseThrow();
        return new CitizenPosition(registry.storage(partition).toOptional().orElseThrow(), catalog);
    }

    public Option<CitizenPosition.Rest> rest(UUID citizen) {
        return referenceFor(citizen).andThen(ref -> positions(ref).rest(ref));
    }

    /** Trusted placement after native terrain checks. A failed migration retains the committed rest. */
    public Result<Placement, CitizenPosition.Failure> placeRest(UUID citizen, NamespacedId dimension,
            CitizenPosition.Rest rest, int chunkCapacity) {
        checkOpen();
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Invalid migration chunk capacity");
        var reference = active.pool().referenceFor(citizen);
        if (reference.isNone()) return err(CitizenPosition.Admission.NOT_CITIZEN);
        var old = reference.toOptional().orElseThrow();
        return positions(old).placeRest(settlements.registry(), old, dimension, rest).map(committed -> {
            dirty = true;
            var moved = synchronize(citizen, chunkCapacity);
            return new Placement(committed, moved.ok().unwrapOr(old), moved.err());
        });
    }

    /** Retry relocation without replaying the physical position change. */
    public Result<EntityRef, CitizenSpatialPool.Failure> synchronize(UUID citizen, int chunkCapacity) {
        checkOpen();
        var before = active.pool().referenceFor(citizen);
        return active.pool().synchronize(settlements.registry(), citizen, chunkCapacity).map(ref -> {
            if (!before.isSomeAnd(ref::equals)) dirty = true;
            return ref;
        });
    }

    public long day() {
        checkOpen();
        return active.demography().day();
    }

    public int pendingBirths() {
        checkOpen();
        return active.demography().pendingCount();
    }

    public Result<CitizenBirthEvent, CitizenDemographicState.Failure> schedule(CitizenBirthEvent event) {
        checkOpen();
        return active.demography().schedule(active.pool(), event).map(scheduled -> {
            dirty = true;
            return scheduled;
        });
    }

    public CitizenBirthQueue.Report advanceDemography(long seed, long targetDay, int budget,
            Predicate<UUID> resourcesAvailable) {
        checkOpen();
        requireNonNull(resourcesAvailable);
        if (budget < 0) throw new IllegalArgumentException("Invalid birth inspection budget");
        long old = day();
        active.demography().advanceTo(targetDay);
        // A retry can rotate the persisted cursor, even when no birth completes.
        if (old != targetDay || (budget > 0 && pendingBirths() > 0)) dirty = true;
        return active.demography().processBirths(active.pool(), settlements.registry(), seed, budget, resourcesAvailable);
    }

    public boolean isDirty() {
        checkOpen();
        return dirty;
    }

    /** No dirty acknowledgement until the atomic current-format save succeeds. */
    public boolean checkpoint() throws IOException {
        checkOpen();
        if (!dirty) return false;
        active.saveStreaming(path);
        dirty = false;
        return true;
    }

    /** Close is teardown only; caller explicitly checkpoints before world shutdown. */
    @Override
    public void close() {
        if (closed) return;
        checkOpen();
        active.retire();
        scope.close();
        closed = true;
    }
}
