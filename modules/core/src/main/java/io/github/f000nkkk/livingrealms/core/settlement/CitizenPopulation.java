package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeLayout;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentField;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PreparedQuery;
import io.github.f000nkkk.livingrealms.core.ecs.QuerySpecification;
import io.github.f000nkkk.livingrealms.core.ecs.QueryChunk;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Borrowed owner-local ECS partition; UUID identity is independent of the entity slot. */
public final class CitizenPopulation {

    public static final int MAX_ADMISSION_ROWS = 256;
    private static final int CHUNK_ROWS = 32;
    private static final int CITIZEN_HIGH = 0;
    private static final int CITIZEN_LOW = 1;
    private static final int SETTLEMENT_HIGH = 2;
    private static final int SETTLEMENT_LOW = 3;
    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_identity"), 1, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "citizen_high"), ArenaColumnType.LONG),
                    new ComponentField(new NamespacedId("livingrealms", "citizen_low"), ArenaColumnType.LONG),
                    new ComponentField(new NamespacedId("livingrealms", "settlement_high"), ArenaColumnType.LONG),
                    new ComponentField(new NamespacedId("livingrealms", "settlement_low"), ArenaColumnType.LONG)));

    public record Identity(UUID citizen, UUID settlement) {}

    public sealed interface Failure permits Admission, AllocationRejected {}

    public enum Admission implements Failure { UNKNOWN_SETTLEMENT, DUPLICATE, CAPACITY }

    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final int component;
    private final ArchetypeLayout layout;
    private final PreparedQuery citizens;

    /** Catalog registration occurs at simulation startup, not per entity. */
    public CitizenPopulation(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen identity schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) {
            throw new IllegalArgumentException("Incompatible citizen identity schema");
        }
        component = type.ordinal();
        var signature = ArchetypeSignature.of(catalog, List.of(SCHEMA.id()));
        var empty = ArchetypeSignature.of(catalog, List.of());
        layout = new ArchetypeLayout(signature);
        citizens = storage.prepareQuery(new QuerySpecification(signature, empty, empty));
    }

    /**
     * Cold founding/admission operation, not a tick system. Caller authenticates
     * the action and issues a world-unique UUID. Local duplicate checking is
     * bounded; cross-partition uniqueness and persistent restore are future work.
     * The settlement must currently exist. No Minecraft entity is allocated.
     */
    public Result<EntityRef, Failure> admit(SettlementRegistry settlements, UUID citizen, UUID settlement) {
        requireNonNull(settlements);
        requireNonNull(citizen);
        requireNonNull(settlement);
        int count = citizens.count();
        if (settlements.find(settlement).isNone()) {
            return err(Admission.UNKNOWN_SETTLEMENT);
        }
        if (count >= MAX_ADMISSION_ROWS) {
            return err(Admission.CAPACITY);
        }
        var duplicate = new AtomicBoolean();
        citizens.forEachChunk(chunk -> {
            for (int row = 0; row < chunk.size(); row++) {
                if (chunk.getLong(row, component, CITIZEN_HIGH) == citizen.getMostSignificantBits()
                        && chunk.getLong(row, component, CITIZEN_LOW) == citizen.getLeastSignificantBits()) {
                    duplicate.set(true);
                }
            }
        });
        if (duplicate.get()) {
            return err(Admission.DUPLICATE);
        }
        return storage.tryCreateLocal(layout, CHUNK_ROWS).<Failure>mapErr(AllocationRejected::new)
                .andThen(handle -> {
                    if (handle == GenerationalSlots.NO_HANDLE) {
                        return err(Admission.CAPACITY);
                    }
                    storage.setLong(handle, component, CITIZEN_HIGH, citizen.getMostSignificantBits());
                    storage.setLong(handle, component, CITIZEN_LOW, citizen.getLeastSignificantBits());
                    storage.setLong(handle, component, SETTLEMENT_HIGH, settlement.getMostSignificantBits());
                    storage.setLong(handle, component, SETTLEMENT_LOW, settlement.getLeastSignificantBits());
                    return ok(storage.referenceLocal(handle).toOptional().orElseThrow());
                });
    }

    /** Single settlement count without allocating UUID keys for unrelated residents. */
    public int countFor(UUID settlement) {
        requireNonNull(settlement);
        int[] count = {0};
        citizens.forEachChunk(chunk -> {
            for (int row = 0; row < chunk.size(); row++) {
                if (chunk.getLong(row, component, SETTLEMENT_HIGH) == settlement.getMostSignificantBits()
                        && chunk.getLong(row, component, SETTLEMENT_LOW) == settlement.getLeastSignificantBits()) count[0]++;
            }
        });
        return count[0];
    }

    /** Counts identities without capturing or sorting per-citizen metadata. */
    public Result<Map<UUID, Integer>, Admission> countBySettlement() {
        return aggregateBySettlement(chunk -> 1, Integer::sum);
    }

    /**
     * Bounded, read-only aggregation over current dense rows. The contribution
     * is computed once per archetype chunk, not once per citizen. No identity,
     * genome, life or position snapshot is created.
     */
    <T> Result<Map<UUID, T>, Admission> aggregateBySettlement(
            Function<QueryChunk, T> contribution, BinaryOperator<T> merge) {
        if (citizens.count() > MAX_ADMISSION_ROWS) {
            return err(Admission.CAPACITY);
        }
        var counts = new HashMap<UUID, T>();
        citizens.forEachChunk(chunk -> {
            T value = contribution.apply(chunk);
            int size = chunk.size();
            for (int row = 0; row < size; row++) {
                var settlement = new UUID(chunk.getLong(row, component, SETTLEMENT_HIGH),
                        chunk.getLong(row, component, SETTLEMENT_LOW));
                counts.merge(settlement, value, merge);
            }
        });
        return ok(Map.copyOf(counts));
    }

    @FunctionalInterface
    interface RowPredicate {
        boolean test(QueryChunk chunk, int row);
    }

    /** Test primitive identity columns before evaluating a borrowed row; no detached identity objects. */
    boolean anyOtherRow(UUID settlement, UUID excluded, RowPredicate predicate) {
        requireNonNull(settlement);
        requireNonNull(excluded);
        requireNonNull(predicate);
        var found = new AtomicBoolean();
        citizens.forEachChunk(chunk -> {
            if (found.get()) return;
            for (int row = 0; row < chunk.size(); row++) {
                if (chunk.getLong(row, component, SETTLEMENT_HIGH) != settlement.getMostSignificantBits()
                        || chunk.getLong(row, component, SETTLEMENT_LOW) != settlement.getLeastSignificantBits()) continue;
                if (chunk.getLong(row, component, CITIZEN_HIGH) == excluded.getMostSignificantBits()
                        && chunk.getLong(row, component, CITIZEN_LOW) == excluded.getLeastSignificantBits()) continue;
                if (predicate.test(chunk, row)) {
                    found.set(true);
                    return;
                }
            }
        });
        return found.get();
    }

    /** Filter identity columns before detaching only the requested resident IDs. */
    public Result<List<UUID>, Admission> residentIds(UUID settlement) {
        return snapshotSettlementRows(settlement, (chunk, row) -> true,
                (identity, chunk, row) -> identity.citizen(), Comparator.<UUID>naturalOrder());
    }

    /** Bounded cold metadata snapshot, in stable UUID order; never contains ECS handles. */
    public Result<List<Identity>, Admission> snapshot() {
        return snapshotRows((identity, chunk, row) -> identity, Comparator.comparing(Identity::citizen));
    }

    @FunctionalInterface
    interface SnapshotRow<T> {
        T capture(Identity identity, QueryChunk chunk, int row);
    }

    /** Package-local cold capture; callbacks only read the borrowed query row. */
    <T> Result<List<T>, Admission> snapshotRows(SnapshotRow<T> capture, Comparator<T> order) {
        return snapshotRowsMatching((chunk, row) -> true, capture, order);
    }

    /** Filter settlement and component membership before allocating identity or profile payloads. */
    <T> Result<List<T>, Admission> snapshotSettlementRows(UUID settlement, RowPredicate include,
            SnapshotRow<T> capture, Comparator<T> order) {
        requireNonNull(settlement);
        requireNonNull(include);
        return snapshotRowsMatching((chunk, row) ->
                chunk.getLong(row, component, SETTLEMENT_HIGH) == settlement.getMostSignificantBits()
                        && chunk.getLong(row, component, SETTLEMENT_LOW) == settlement.getLeastSignificantBits()
                        && include.test(chunk, row), capture, order);
    }

    private <T> Result<List<T>, Admission> snapshotRowsMatching(RowPredicate include,
            SnapshotRow<T> capture, Comparator<T> order) {
        int count = citizens.count();
        if (count > MAX_ADMISSION_ROWS) {
            return err(Admission.CAPACITY);
        }
        var values = new ArrayList<T>(count);
        citizens.forEachChunk(chunk -> {
            for (int row = 0; row < chunk.size(); row++) {
                if (!include.test(chunk, row)) continue;
                var identity = new Identity(
                        new UUID(chunk.getLong(row, component, CITIZEN_HIGH),
                                chunk.getLong(row, component, CITIZEN_LOW)),
                        new UUID(chunk.getLong(row, component, SETTLEMENT_HIGH),
                                chunk.getLong(row, component, SETTLEMENT_LOW)));
                values.add(capture.capture(identity, chunk, row));
            }
        });
        values.sort(order);
        return ok(List.copyOf(values));
    }

    /**
     * Cold, operation-local UUID index. Build once for multi-identity queries
     * such as ancestry checks. References are borrowed identities, not a
     * persistent cache; discard the index before changing population membership.
     * Reject ambiguous identity data rather than choosing an arbitrary citizen.
     */
    public Result<Map<UUID, EntityRef>, Admission> referenceIndex() {
        int count = citizens.count();
        if (count > MAX_ADMISSION_ROWS) {
            return err(Admission.CAPACITY);
        }
        var references = new HashMap<UUID, EntityRef>(count);
        citizens.forEachChunk(chunk -> {
            for (int row = 0; row < chunk.size(); row++) {
                var id = new UUID(chunk.getLong(row, component, CITIZEN_HIGH),
                        chunk.getLong(row, component, CITIZEN_LOW));
                references.put(id, storage.referenceLocal(chunk.handleAt(row)).toOptional().orElseThrow());
            }
        });
        if (references.size() != count) {
            return err(Admission.DUPLICATE);
        }
        return ok(Map.copyOf(references));
    }

    /** Cold bounded lookup by persistent identity; the qualified reference is resolved after traversal. */
    public Option<EntityRef> referenceFor(UUID citizen) {
        requireNonNull(citizen);
        long[] handle = {GenerationalSlots.NO_HANDLE};
        citizens.forEachChunk(chunk -> {
            for (int row = 0; row < chunk.size(); row++) {
                if (chunk.getLong(row, component, CITIZEN_HIGH) == citizen.getMostSignificantBits()
                        && chunk.getLong(row, component, CITIZEN_LOW) == citizen.getLeastSignificantBits()) {
                    handle[0] = chunk.handleAt(row);
                }
            }
        });
        return storage.referenceLocal(handle[0]);
    }

    /** Detached identity from a live, registry-qualified citizen reference. */
    public Option<Identity> identity(EntityRef reference) {
        requireNonNull(reference);
        if (!storage.isLive(reference) || !storage.hasComponent(reference.handle(), component)) {
            return none();
        }
        long handle = reference.handle();
        return some(new Identity(
                new UUID(storage.getLong(handle, component, CITIZEN_HIGH),
                        storage.getLong(handle, component, CITIZEN_LOW)),
                new UUID(storage.getLong(handle, component, SETTLEMENT_HIGH),
                        storage.getLong(handle, component, SETTLEMENT_LOW))));
    }
}
