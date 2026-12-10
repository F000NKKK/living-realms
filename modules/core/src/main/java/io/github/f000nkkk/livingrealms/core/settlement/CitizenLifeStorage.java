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

/** Owner-local, write-once profile component. Absence is distinct from a zero profile. */
public final class CitizenLifeStorage {

    private static final int CHUNK_ROWS = 32;
    private static final int SEX = 0;
    private static final int BIRTH_DAY = 1;
    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_life"), 1, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "sex"), ArenaColumnType.INT),
                    new ComponentField(new NamespacedId("livingrealms", "birth_day"), ArenaColumnType.LONG)));

    public sealed interface Failure permits Admission, AllocationRejected {}

    public enum Admission implements Failure { NOT_CITIZEN, CONFLICT }

    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final int component;

    public CitizenLifeStorage(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen profile schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) {
            throw new IllegalArgumentException("Incompatible citizen profile schema");
        }
        component = type.ordinal();
        population = new CitizenPopulation(storage, catalog);
    }

    /** Idempotent initialization; a different profile never overwrites an existing one. */
    public Result<CitizenLifeProfile, Failure> initialize(EntityRef reference, CitizenLifeProfile profile) {
        requireNonNull(profile);
        if (population.identity(reference).isNone()) {
            return err(Admission.NOT_CITIZEN);
        }
        long handle = reference.handle();
        if (storage.hasComponent(handle, component)) {
            if (!read(handle).equals(profile)) {
                return err(Admission.CONFLICT);
            }
            return ok(profile);
        }
        return storage.addComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new)
                .map(status -> {
                    storage.setInt(handle, component, SEX, profile.sex().ordinal());
                    storage.setLong(handle, component, BIRTH_DAY, profile.birthDay());
                    return profile;
                });
    }

    public Option<CitizenLifeProfile> profile(EntityRef reference) {
        if (population.identity(reference).isNone() || !storage.hasComponent(reference.handle(), component)) {
            return none();
        }
        return some(read(reference.handle()));
    }
    private CitizenLifeProfile read(long handle) {
        return new CitizenLifeProfile(CitizenLifeProfile.Sex.values()[storage.getInt(handle, component, SEX)],
                storage.getLong(handle, component, BIRTH_DAY));
    }
}
