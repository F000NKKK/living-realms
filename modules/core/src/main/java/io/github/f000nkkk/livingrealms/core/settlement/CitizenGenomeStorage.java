package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentField;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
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

/** Owner-local, write-once genome component. Absence is distinct from a zero genome. */
public final class CitizenGenomeStorage {

    private static final int CHUNK_ROWS = 32;
    private static final int PACKED = 0;
    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_genome"), CitizenGenetics.VERSION, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "packed_genome"), ArenaColumnType.LONG)));

    public sealed interface Failure permits Admission, AllocationRejected {}

    public enum Admission implements Failure { NOT_CITIZEN, CONFLICT }

    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final int component;

    public CitizenGenomeStorage(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen genome schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) {
            throw new IllegalArgumentException("Incompatible citizen genome schema");
        }
        component = type.ordinal();
        population = new CitizenPopulation(storage, catalog);
    }

    /** Idempotent initialization; a different genome never overwrites an existing one. */
    public Result<CitizenGenetics.Genome, Failure> initialize(EntityRef reference, CitizenGenetics.Genome genome) {
        requireNonNull(genome);
        if (population.identity(reference).isNone()) {
            return err(Admission.NOT_CITIZEN);
        }
        long handle = reference.handle();
        if (storage.hasComponent(handle, component)) {
            if (storage.getLong(handle, component, PACKED) != genome.packed()) {
                return err(Admission.CONFLICT);
            }
            return ok(genome);
        }
        return storage.addComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new)
                .map(status -> {
                    storage.setLong(handle, component, PACKED, genome.packed());
                    return genome;
                });
    }

    public Option<CitizenGenetics.Genome> genome(EntityRef reference) {
        if (population.identity(reference).isNone() || !storage.hasComponent(reference.handle(), component)) {
            return none();
        }
        return some(new CitizenGenetics.Genome(storage.getLong(reference.handle(), component, PACKED)));
    }
}
