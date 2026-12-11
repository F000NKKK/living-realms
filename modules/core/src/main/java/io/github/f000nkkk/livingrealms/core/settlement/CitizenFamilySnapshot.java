package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One detached, display-bounded view of known settled lineage; not a household or relationship registry. */
public record CitizenFamilySnapshot(Parentage parentage, Option<UUID> mother, Option<UUID> father,
        int knownChildren, List<UUID> children) {
    public static final int CHILD_PREVIEW_LIMIT = 6;
    public enum Parentage { UNKNOWN, UNRECORDED, RECORDED }

    public CitizenFamilySnapshot {
        requireNonNull(parentage);
        requireNonNull(mother);
        requireNonNull(father);
        children = List.copyOf(children);
        if (children.size() > CHILD_PREVIEW_LIMIT || knownChildren < children.size()) {
            throw new IllegalArgumentException("Invalid child preview");
        }
    }

    /**
     * Input is the owner-thread bounded UUID-ordered ECS snapshot, including
     * known residents that do not yet have a native projection. Never infer a
     * partner, relationships from names, or absence from unknown parentage.
     */
    public static Option<CitizenFamilySnapshot> inspect(UUID settlement, UUID citizen,
            List<CitizenPosition.State> residents) {
        requireNonNull(settlement);
        requireNonNull(citizen);
        requireNonNull(residents);
        if (residents.size() > CitizenPopulation.MAX_ADMISSION_ROWS) return none();
        var subject = residents.stream().filter(row -> row.identity().citizen().equals(citizen)
                && row.identity().settlement().equals(settlement)).findFirst();
        if (subject.isEmpty()) return none();
        var lineage = subject.orElseThrow().lineage().toOptional().orElse(null);
        var parentage = switch (lineage) {
            case null -> Parentage.UNKNOWN;
            case CitizenLineage.Founder ignored -> Parentage.UNRECORDED;
            case CitizenLineage.Parents ignored -> Parentage.RECORDED;
        };

        Option<UUID> mother = none();
        Option<UUID> father = none();
        int knownChildren = 0;
        var children = new ArrayList<UUID>(CHILD_PREVIEW_LIMIT);
        for (var row : residents) {
            var id = row.identity().citizen();
            if (!row.identity().settlement().equals(settlement) || id.equals(citizen)) continue;
            if (lineage instanceof CitizenLineage.Parents parents) {
                if (parents.mother().equals(id)) mother = some(id);
                if (parents.father().equals(id)) father = some(id);
            }
            if (row.lineage().isSomeAnd(link -> link instanceof CitizenLineage.Parents parents
                    && (parents.mother().equals(citizen) || parents.father().equals(citizen)))) {
                knownChildren++;
                if (children.size() < CHILD_PREVIEW_LIMIT) children.add(id);
            }
        }
        return some(new CitizenFamilySnapshot(parentage, mother, father, knownChildren, children));
    }
}
