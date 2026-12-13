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

/** Separate owner-local education evidence. World admission must carry this
 * schema through archives before the live lesson completion path uses it. */
public final class CitizenEducationStorage {
    private static final int CHUNK_ROWS = 32;
    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_education"), 1, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "packed_education"), ArenaColumnType.LONG)));

    public sealed interface Failure permits Admission, AllocationRejected {}
    public enum Admission implements Failure { NOT_CITIZEN, CONFLICT, NOT_ADOLESCENT, CAPACITY }
    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final CitizenLifeStorage lives;
    private final int component;

    public CitizenEducationStorage(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen education schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) throw new IllegalArgumentException("Incompatible citizen education schema");
        component = type.ordinal();
        population = new CitizenPopulation(storage, catalog);
        lives = new CitizenLifeStorage(storage, catalog);
    }

    public Option<CitizenEducation> profile(EntityRef reference) {
        if (population.identity(reference).isNone() || !storage.hasComponent(reference.handle(), component)) return none();
        return some(read(reference.handle()));
    }

    /** Idempotent restore; never overwrites existing evidence. */
    public Result<CitizenEducation, Failure> initialize(EntityRef reference, CitizenEducation evidence) {
        requireNonNull(evidence);
        if (population.identity(reference).isNone()) return err(Admission.NOT_CITIZEN);
        long handle = reference.handle();
        if (storage.hasComponent(handle, component)) {
            return read(handle).equals(evidence) ? ok(evidence) : err(Admission.CONFLICT);
        }
        return storage.addComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new).map(status -> {
                    storage.setLong(handle, component, 0, evidence.packed());
                    return evidence;
                });
    }

    /** Record only a certified completed lesson with actual positive skill gain.
     * The host must coordinate the two updates and prevent duplicate events. */
    public Result<CitizenEducation, Failure> recordLesson(EntityRef reference, CitizenSkills.Trade trade,
            int actualXp, long day) {
        requireNonNull(trade);
        if (actualXp <= 0 || actualXp > CitizenEducation.MAX_LESSON_XP || day < 0) {
            throw new IllegalArgumentException("Invalid completed lesson");
        }
        if (population.identity(reference).isNone()) return err(Admission.NOT_CITIZEN);
        if (!lives.profile(reference).isSomeAnd(life -> CitizenMentorship.learnerEligible(life, day))) {
            return err(Admission.NOT_ADOLESCENT);
        }
        var previous = profile(reference).unwrapOr(CitizenEducation.EMPTY);
        if (previous.taughtExperience(trade) + actualXp > CitizenMentorship.LEARNING_CAP
                || previous.completedLessons(trade) >= CitizenEducation.MAX_LESSONS_PER_TRADE) return err(Admission.CAPACITY);
        var updated = previous.recordLesson(trade, actualXp);
        long handle = reference.handle();
        if (!storage.hasComponent(handle, component)) return initialize(reference, updated);
        storage.setLong(handle, component, 0, updated.packed());
        return ok(updated);
    }

    private CitizenEducation read(long handle) {
        return new CitizenEducation(storage.getLong(handle, component, 0));
    }
}
