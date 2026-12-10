package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentField;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.QueryChunk;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-confined lineage; missing component is unknown ancestry. */
public final class CitizenLineageStorage {
    private static final int CHUNK_ROWS = 32;
    private static final int KIND = 0;
    private static final int MOTHER_HIGH = 1;
    private static final int MOTHER_LOW = 2;
    private static final int FATHER_HIGH = 3;
    private static final int FATHER_LOW = 4;
    private static final int FOUNDER = 0;
    private static final int CHILD = 1;

    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_lineage"), 1, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "lineage_kind"), ArenaColumnType.INT),
                    new ComponentField(new NamespacedId("livingrealms", "mother_high"), ArenaColumnType.LONG),
                    new ComponentField(new NamespacedId("livingrealms", "mother_low"), ArenaColumnType.LONG),
                    new ComponentField(new NamespacedId("livingrealms", "father_high"), ArenaColumnType.LONG),
                    new ComponentField(new NamespacedId("livingrealms", "father_low"), ArenaColumnType.LONG)));

    public sealed interface Failure permits Admission, AllocationRejected {}
    public enum Admission implements Failure { NOT_CITIZEN, SELF_PARENT, CONFLICT }
    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final int component;

    public CitizenLineageStorage(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen lineage schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) {
            throw new IllegalArgumentException("Incompatible citizen lineage schema");
        }
        component = type.ordinal();
        population = new CitizenPopulation(storage, catalog);
    }

    public Result<CitizenLineage, Failure> initialize(EntityRef reference, CitizenLineage lineage) {
        requireNonNull(lineage);
        var identity = population.identity(reference);
        if (identity.isNone()) return err(Admission.NOT_CITIZEN);
        UUID id = identity.toOptional().orElseThrow().citizen();
        if (lineage instanceof CitizenLineage.Parents(var mother, var father)
                && (id.equals(mother) || id.equals(father))) return err(Admission.SELF_PARENT);
        long handle = reference.handle();
        if (storage.hasComponent(handle, component)) {
            return read(handle).equals(lineage) ? ok(lineage) : err(Admission.CONFLICT);
        }
        return storage.addComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new).map(status -> {
                    if (lineage instanceof CitizenLineage.Parents(var mother, var father)) {
                        storage.setLong(handle, component, MOTHER_HIGH, mother.getMostSignificantBits());
                        storage.setLong(handle, component, MOTHER_LOW, mother.getLeastSignificantBits());
                        storage.setLong(handle, component, FATHER_HIGH, father.getMostSignificantBits());
                        storage.setLong(handle, component, FATHER_LOW, father.getLeastSignificantBits());
                        storage.setInt(handle, component, KIND, CHILD);
                    } else {
                        storage.setInt(handle, component, KIND, FOUNDER);
                    }
                    return lineage;
                });
    }

    public Option<CitizenLineage> lineage(EntityRef reference) {
        if (population.identity(reference).isNone() || !storage.hasComponent(reference.handle(), component)) {
            return none();
        }
        return some(read(reference.handle()));
    }

    private CitizenLineage read(long handle) {
        if (storage.getInt(handle, component, KIND) == FOUNDER) return new CitizenLineage.Founder();
        return new CitizenLineage.Parents(
                new UUID(storage.getLong(handle, component, MOTHER_HIGH), storage.getLong(handle, component, MOTHER_LOW)),
                new UUID(storage.getLong(handle, component, FATHER_HIGH), storage.getLong(handle, component, FATHER_LOW)));
    }

    static CitizenLineage capture(QueryChunk chunk, int row, int ordinal) {
        if (chunk.getInt(row, ordinal, KIND) == FOUNDER) return new CitizenLineage.Founder();
        return new CitizenLineage.Parents(
                new UUID(chunk.getLong(row, ordinal, MOTHER_HIGH), chunk.getLong(row, ordinal, MOTHER_LOW)),
                new UUID(chunk.getLong(row, ordinal, FATHER_HIGH), chunk.getLong(row, ordinal, FATHER_LOW)));
    }
}
