package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Pure bounded birth admission; no world mutation or implicit scheduling. */
public final class CitizenBirthPlanner {
    private static final int ANCESTRY_DEPTH = 2;
    private static final long SEX_DOMAIN = 0x42495254485f5345L;

    private CitizenBirthPlanner() {}

    public enum Failure {
        SAME_PARENT, WRONG_SEX, NOT_ADULT, DIFFERENT_SETTLEMENT,
        UNKNOWN_ANCESTRY, RELATED, CHILD_ID_CONFLICT, INSUFFICIENT_RESOURCES
    }

    public record Parent(UUID id, UUID settlement, CitizenLifeProfile life, CitizenGenetics.Genome genome) {
        public Parent {
            requireNonNull(id);
            requireNonNull(settlement);
            requireNonNull(life);
            requireNonNull(genome);
        }
    }

    public record Newborn(UUID id, UUID settlement, CitizenLifeProfile life,
            CitizenGenetics.Genome genome, CitizenLineage.Parents lineage) {}

    /** Caller supplies authoritative eligibility and resource availability for both parents. */
    public static Result<Newborn, Failure> plan(long seed, long day, UUID child, Parent mother, Parent father,
            boolean resourcesAvailable, Function<UUID, Option<CitizenLineage>> lookup) {
        requireNonNull(child);
        requireNonNull(mother);
        requireNonNull(father);
        requireNonNull(lookup);
        if (mother.id().equals(father.id())) return err(Failure.SAME_PARENT);
        if (child.equals(mother.id()) || child.equals(father.id()) || lookup.apply(child).isSome())
            return err(Failure.CHILD_ID_CONFLICT);
        if (mother.life().sex() != CitizenLifeProfile.Sex.FEMALE
                || father.life().sex() != CitizenLifeProfile.Sex.MALE) return err(Failure.WRONG_SEX);
        if (day < mother.life().birthDay() || day < father.life().birthDay()
                || mother.life().stage(day) != CitizenLifeProfile.Stage.ADULT
                || father.life().stage(day) != CitizenLifeProfile.Stage.ADULT) return err(Failure.NOT_ADULT);
        if (!mother.settlement().equals(father.settlement())) return err(Failure.DIFFERENT_SETTLEMENT);
        var maternal = new HashSet<UUID>();
        var paternal = new HashSet<UUID>();
        if (!ancestors(mother.id(), ANCESTRY_DEPTH, lookup, maternal, new HashSet<>())
                || !ancestors(father.id(), ANCESTRY_DEPTH, lookup, paternal, new HashSet<>()))
            return err(Failure.UNKNOWN_ANCESTRY);
        if (maternal.stream().anyMatch(paternal::contains)) return err(Failure.RELATED);
        if (!resourcesAvailable) return err(Failure.INSUFFICIENT_RESOURCES);
        var random = CitizenGenetics.founder(seed ^ SEX_DOMAIN, child).packed();
        var sex = (random & 1L) == 0 ? CitizenLifeProfile.Sex.FEMALE : CitizenLifeProfile.Sex.MALE;
        return ok(new Newborn(child, mother.settlement(), new CitizenLifeProfile(sex, day),
                CitizenGenetics.inherit(seed, child, mother.genome(), father.genome()),
                new CitizenLineage.Parents(mother.id(), father.id())));
    }

    private static boolean ancestors(UUID id, int depth, Function<UUID, Option<CitizenLineage>> lookup,
            Set<UUID> result, Set<UUID> path) {
        if (!path.add(id)) return false;
        result.add(id);
        var lineage = lookup.apply(id);
        if (lineage.isNone()) return false;
        boolean valid = true;
        if (depth > 0 && lineage instanceof Some<CitizenLineage>(var value)
                && value instanceof CitizenLineage.Parents(var mother, var father)) {
            valid = ancestors(mother, depth - 1, lookup, result, path)
                    && ancestors(father, depth - 1, lookup, result, path);
        }
        path.remove(id);
        return valid;
    }
}
