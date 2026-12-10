package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Unknown lineage is represented by absent ECS component, never by Founder. */
public sealed interface CitizenLineage permits CitizenLineage.Founder, CitizenLineage.Parents {

    record Founder() implements CitizenLineage {}

    record Parents(UUID mother, UUID father) implements CitizenLineage {
        public Parents {
            requireNonNull(mother);
            requireNonNull(father);
            if (mother.equals(father)) {
                throw new IllegalArgumentException("Parents must be distinct");
            }
        }
    }
}
