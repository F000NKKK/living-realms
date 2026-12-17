package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.OPEN;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.SOLID_SUPPORT;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterSiteClaimsTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final Cuboid SITE = new Cuboid(new BlockPoint(6, 62, 6), new BlockPoint(14, 70, 14));
    private static final BlockPoint REFUGE = new BlockPoint(7, 65, 10);
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");
    private static final NamespacedId DIMENSION = new NamespacedId("minecraft", "overworld");

    private static UUID id(long value) {
        return new UUID(0, value);
    }

    private static ShelterPlacementJournal.SavedPlan approved(long order, long worker, NamespacedId dimension) {
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        var tags = Set.of(
                new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof"));
        var model = MaterializedShelter.create(shape, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(COBBLE, STONE, tags, 96, true)))
                .ok().toOptional().orElseThrow();
        var requirements = ShelterMaterialRequirements.resolve(model,
                state -> some(new PlacementMaterialDemand.Cost(COBBLE, 1)),
                new MemoryBudget(64)).ok().toOptional().orElseThrow();
        return new ShelterPlacementJournal.SavedPlan(id(order), id(50), id(worker),
                new Revision(1), dimension, requirements);
    }

    private static ShelterBuildSite.Schedule schedule() {
        var model = approved(1, 101, DIMENSION).requirements().plan();
        var schedule = ShelterBuildSite.planWithSupports(model, SITE, REFUGE, 512,
                new MemoryBudget(512_000), COBBLE::equals,
                point -> point.y() <= 63 || (point.y() == 64 && !PLOT.contains(point))
                        ? SOLID_SUPPORT : OPEN,
                List.of(), 0);
        return schedule.ok().toOptional().orElseThrow();
    }

    @Test
    void overlappingActiveSitesAreRejectedOnlyWithinTheSameDimension() {
        var schedule = schedule();
        var claims = new ShelterSiteClaims();

        var first = approved(1, 101, DIMENSION);
        var second = approved(2, 102, DIMENSION);
        var otherDimension = approved(3, 103, new NamespacedId("minecraft", "the_nether"));

        assertTrue(claims.reserve(first, SITE, REFUGE, schedule).isOk());
        assertTrue(claims.reserve(second, SITE, REFUGE, schedule)
                .isErrAnd(ShelterSiteClaims.Failure.OVERLAP::equals));

        // Identical coordinates in another dimension are independent sites.
        assertTrue(claims.reserve(otherDimension, SITE, REFUGE, schedule).isOk());
    }
}
