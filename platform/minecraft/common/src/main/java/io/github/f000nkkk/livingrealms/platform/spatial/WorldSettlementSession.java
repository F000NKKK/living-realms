package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.SettlementArchiveFile;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementArchive;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementNames;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One world-owned settlement registry; save through the shared world checkpoint. */
public final class WorldSettlementSession implements AutoCloseable {

    // Conservative logical allowance for anchor, name record, two bounded UTF-16 strings and reference overhead.
    private static final long CHECKPOINT_METADATA_BYTES_PER_ENTRY = 512;

    private final Path path;

    Path archiveDirectory() { return path.toAbsolutePath().normalize().getParent(); }
    private final SettlementRegistry registry;
    private Revision savedRevision;

    private WorldSettlementSession(Path path, SettlementRegistry registry) {
        this.path = path;
        this.registry = registry;
        savedRevision = registry.revision();
    }

    public static WorldSettlementSession open(Path path, Map<NamespacedId, Cuboid> dimensions,
            int capacity, MemoryBudget budget) throws IOException {
        var result = SettlementArchiveFile.open(path, dimensions, capacity, budget);
        if (result instanceof Err(var failure)) {
            throw new IOException("World settlement registry rejected: " + failure);
        }
        return new WorldSettlementSession(path, result.ok().toOptional().orElseThrow());
    }

    /** Caller authenticates the founder, placement and founding authorization. */
    public Result<SettlementRegistry.Settlement, ZoneMutationError> found(UUID id, UUID founder,
            NamespacedId dimension, BlockPoint anchor) {
        return registry.found(id, founder, dimension, anchor);
    }

    public Result<SettlementRegistry.Settlement, ZoneMutationError> foundCapital(UUID id, UUID founder,
            NamespacedId dimension, BlockPoint anchor) {
        return registry.foundCapital(id, founder, dimension, anchor);
    }

    public Result<SettlementRegistry.Settlement, ZoneMutationError> foundDependent(UUID id, UUID founder,
            NamespacedId dimension, BlockPoint anchor) {
        return registry.foundDependent(id, founder, dimension, anchor);
    }

    public Result<Cuboid, ZoneMutationError> previewFounding(UUID founder, NamespacedId dimension,
            BlockPoint anchor, boolean capital) {
        return registry.previewFounding(founder, dimension, anchor, capital);
    }

    public Result<Cuboid, ZoneMutationError> foundingBounds(NamespacedId dimension, BlockPoint anchor) {
        return registry.foundingBounds(dimension, anchor);
    }

    public Option<SettlementRegistry.Settlement> markerAt(NamespacedId dimension, BlockPoint point) {
        return registry.markerAt(dimension, point);
    }

    public SettlementRegistry.MarkerRemoval markerRemoval(NamespacedId dimension, BlockPoint point, Option<UUID> actor) {
        return registry.markerRemoval(dimension, point, actor);
    }

    public Option<SettlementRegistry.MarkerView> inspectMarker(NamespacedId dimension, BlockPoint point, UUID actor,
            boolean capital) {
        return registry.inspectMarker(dimension, point, actor, capital);
    }

    public boolean markerPlacementAllowed(NamespacedId dimension, BlockPoint point, UUID actor, boolean capital) {
        return registry.markerPlacementAllowed(dimension, point, actor, capital);
    }

    public List<SettlementRegistry.PolityMember> ownedPolityMembers(UUID actor) {
        return registry.capitalOf(actor).match(polity -> registry.polityMembers(actor, polity), List::of);
    }

    public List<SettlementRegistry.PolityMember> polityMembers(UUID actor, UUID polity) {
        return registry.polityMembers(actor, polity);
    }

    public Result<SettlementNames, SettlementRegistry.NameFailure> rename(UUID actor, UUID id, Revision expected,
            SettlementRegistry.NameTarget target, String name) {
        return registry.rename(actor, id, expected, target, name);
    }

    public Option<SettlementNames> namesFor(UUID actor, UUID id) {
        return registry.namesFor(actor, id);
    }

    /** Read authoritative settlement and polity identity for cold workload authentication. */
    public Option<SettlementRegistry.Settlement> find(UUID id) {
        return registry.find(id);
    }

    public Option<UUID> polityOf(UUID settlement) {
        return registry.polityOf(settlement);
    }

    public Option<SettlementRegistry.Settlement> at(NamespacedId dimension, BlockPoint position) {
        return registry.at(dimension, position);
    }

    SettlementRegistry registry() {
        return registry;
    }

    public int count() {
        return registry.count();
    }

    public boolean isDirty() {
        return !registry.revision().equals(savedRevision);
    }

    /** Settlement archives include additional detached marker/name metadata, including old names held during a rename. */
    public static long checkpointMemoryBytes(int count) {
        return WorldZoneSession.checkpointMemoryBytes(count) + CHECKPOINT_METADATA_BYTES_PER_ENTRY * count;
    }

    /** Same bounded detached checkpoint contract, with settlement-specific payload. */
    Result<Option<WorldZoneSession.Checkpoint>, MemoryError> prepareCheckpoint(MemoryBudget budget) {
        requireNonNull(budget);
        if (!isDirty()) {
            return ok(none());
        }
        return budget.reserve(checkpointMemoryBytes(registry.count()))
                .map(reservation -> some(WorldZoneSession.Checkpoint.capture(path, reservation, registry::archive,
                        SettlementArchive::revision, SettlementArchiveFile::save)));
    }

    void acknowledgeCheckpoint(Revision revision) {
        if (registry.revision().equals(revision)) {
            savedRevision = revision;
        }
    }

    @Override
    public void close() {
        registry.close();
    }
}
