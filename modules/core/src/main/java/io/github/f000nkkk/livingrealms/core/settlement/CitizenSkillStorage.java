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

/** Owner-local learned experience. Callers must certify a completed work unit exactly once.
 * World registration must also carry this component through migration and archives. */
public final class CitizenSkillStorage {
    private static final int CHUNK_ROWS = 32;
    private static final int PACKED = 0;
    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_skills"), 1, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "packed_skills"), ArenaColumnType.LONG)));

    public sealed interface Failure permits Admission, AllocationRejected {}
    public enum Admission implements Failure { NOT_CITIZEN, NOT_ADULT, CONFLICT, NOT_ADOLESCENT, INVALID_MENTOR, MENTOR_UNQUALIFIED }
    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final CitizenLifeStorage lives;
    private final int component;
    private final ComponentTypeRegistry catalog;

    public CitizenSkillStorage(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        this.catalog = requireNonNull(catalog);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen skill schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) throw new IllegalArgumentException("Incompatible citizen skill schema");
        component = type.ordinal();
        population = new CitizenPopulation(storage, catalog);
        lives = new CitizenLifeStorage(storage, catalog);
    }

    public Option<CitizenSkills> profile(EntityRef reference) {
        if (population.identity(reference).isNone() || !storage.hasComponent(reference.handle(), component)) return none();
        return some(read(reference.handle()));
    }

    /** Restore a detached profile without rewriting already learned skills. */
    public Result<CitizenSkills, Failure> initialize(EntityRef reference, CitizenSkills skills) {
        requireNonNull(skills);
        if (population.identity(reference).isNone()) return err(Admission.NOT_CITIZEN);
        long handle = reference.handle();
        if (storage.hasComponent(handle, component)) {
            return read(handle).equals(skills) ? ok(skills) : err(Admission.CONFLICT);
        }
        return storage.addComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new).map(status -> {
                    storage.setLong(handle, component, PACKED, skills.packed());
                    return skills;
                });
    }

    /** Lazy allocation only for a valid adult's first successful award. */
    public Result<CitizenSkills, Failure> award(EntityRef reference, CitizenSkills.Trade trade, int amount, long day) {
        requireNonNull(trade);
        if (amount <= 0 || day < 0) throw new IllegalArgumentException("Invalid work award or day");
        if (population.identity(reference).isNone()) return err(Admission.NOT_CITIZEN);
        if (!lives.profile(reference).isSomeAnd(life -> life.isAdultAt(day))) return err(Admission.NOT_ADULT);
        return gain(reference, trade, amount);
    }

    /** The caller certifies mentor identity, common settlement and a completed lesson.
     * The learner's own age and current experience are always checked here. */
    public Result<CitizenSkills, Failure> learn(EntityRef reference, CitizenSkills.Trade trade,
            CitizenLifeProfile mentorLife, CitizenSkills mentorSkills, long day) {
        requireNonNull(trade);
        requireNonNull(mentorLife);
        requireNonNull(mentorSkills);
        if (day < 0) throw new IllegalArgumentException("Negative lesson day");
        if (population.identity(reference).isNone()) return err(Admission.NOT_CITIZEN);
        if (!lives.profile(reference).isSomeAnd(life -> CitizenMentorship.learnerEligible(life, day))) {
            return err(Admission.NOT_ADOLESCENT);
        }
        if (!CitizenMentorship.mentorEligible(mentorLife, day)) return err(Admission.INVALID_MENTOR);
        if (!CitizenMentorship.qualified(mentorSkills, trade)) return err(Admission.MENTOR_UNQUALIFIED);
        var current = profile(reference).unwrapOr(CitizenSkills.EMPTY);
        int amount = CitizenMentorship.experience(mentorSkills, current, trade);
        return amount == 0 ? ok(current) : gain(reference, trade, amount);
    }

    /** Complete a certified lesson and record its evidence in the same owner-thread
     * transaction. Both columns are admitted before either positive gain is published. */
    public Result<CitizenSkills, Failure> learnWithEducation(EntityRef reference, CitizenSkills.Trade trade,
            CitizenLifeProfile mentorLife, CitizenSkills mentorSkills, long day) {
        requireNonNull(trade);
        requireNonNull(mentorLife);
        requireNonNull(mentorSkills);
        if (day < 0) throw new IllegalArgumentException("Negative lesson day");
        if (population.identity(reference).isNone()) return err(Admission.NOT_CITIZEN);
        if (!lives.profile(reference).isSomeAnd(life -> CitizenMentorship.learnerEligible(life, day))) {
            return err(Admission.NOT_ADOLESCENT);
        }
        if (!CitizenMentorship.mentorEligible(mentorLife, day)) return err(Admission.INVALID_MENTOR);
        if (!CitizenMentorship.qualified(mentorSkills, trade)) return err(Admission.MENTOR_UNQUALIFIED);
        var current = profile(reference).unwrapOr(CitizenSkills.EMPTY);
        int amount = CitizenMentorship.experience(mentorSkills, current, trade);
        if (amount == 0) return ok(current);
        var education = new CitizenEducationStorage(storage, catalog);
        var previous = education.profile(reference).unwrapOr(CitizenEducation.EMPTY);
        // experience() already caps the positive award at LEARNING_CAP - current XP.
        // If recorded instruction does not exceed current XP, the new evidence
        // therefore cannot exceed LEARNING_CAP either.
        if (previous.taughtExperience(trade) > current.experience(trade)
                || previous.completedLessons(trade) >= CitizenEducation.MAX_LESSONS_PER_TRADE) return err(Admission.CONFLICT);
        var updatedEvidence = previous.recordLesson(trade, amount);
        var updatedSkills = current.gain(trade, amount);
        int educationComponent = catalog.find(CitizenEducationStorage.SCHEMA.id()).toOptional().orElseThrow().ordinal();
        long handle = reference.handle();
        return storage.ensureComponents(handle, CHUNK_ROWS, component, educationComponent)
                .<Failure>mapErr(AllocationRejected::new).map(status -> {
                    storage.setLong(handle, component, PACKED, updatedSkills.packed());
                    storage.setLong(handle, educationComponent, 0, updatedEvidence.packed());
                    return updatedSkills;
                });
    }

    private Result<CitizenSkills, Failure> gain(EntityRef reference, CitizenSkills.Trade trade, int amount) {
        long handle = reference.handle();
        if (!storage.hasComponent(handle, component)) return initialize(reference, CitizenSkills.EMPTY.gain(trade, amount));
        var updated = read(handle).gain(trade, amount);
        storage.setLong(handle, component, PACKED, updated.packed());
        return ok(updated);
    }

    private CitizenSkills read(long handle) {
        return new CitizenSkills(storage.getLong(handle, component, PACKED));
    }
}
