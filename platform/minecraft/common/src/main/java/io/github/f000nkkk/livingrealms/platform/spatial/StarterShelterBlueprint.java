package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.knowledge.ConstructionPalette;
import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

/** Shared, translation-invariant starter house used by site, route and stock checks. */
public final class StarterShelterBlueprint {

    public static final NamespacedId MATERIAL = new NamespacedId("minecraft", "cobblestone");
    public static final int SIDE = ShelterPlan.MIN_SIDE;
    public static final int WALL_HEIGHT = ShelterPlan.MIN_WALL_HEIGHT;
    /** One ordinary unit of the same stock per temporary starter section. */
    public static final PlacementMaterialDemand.Cost SUPPORT_COST = new PlacementMaterialDemand.Cost(MATERIAL, 1);
    private static final BlockPoint ORIGIN = new BlockPoint(0, 0, 0);
    private static final Cuboid REFERENCE_BOUNDS =
            new Cuboid(ORIGIN, new BlockPoint(SIDE - 1, WALL_HEIGHT + 1, SIDE - 1));
    private static final ShelterPlan REFERENCE =
            ShelterPlan.create(ORIGIN, SIDE, SIDE, WALL_HEIGHT, REFERENCE_BOUNDS).ok().toOptional().orElseThrow();
    private static final NamespacedId FAMILY = new NamespacedId("livingrealms", "starter_shelter_preview");
    private static final MaterializedShelter.Preference PREFERENCE = new MaterializedShelter.Preference(FAMILY, Set.of());
    private static final Set<NamespacedId> TAGS = Set.of(new NamespacedId("livingrealms", "construction/floor"),
            new NamespacedId("livingrealms", "construction/wall"), new NamespacedId("livingrealms", "construction/roof"));

    private StarterShelterBlueprint() {}

    /** Geometry only, without selecting or validating any real plot. */
    public static ShelterPlan reference() {
        return REFERENCE;
    }

    public static int solidCount(ShelterPlan plan) {
        int count = 0;
        for (int ordinal = 0; ordinal < plan.cellCount(); ordinal++) {
            switch (plan.roleAt(ordinal)) {
                case FLOOR, WALL, ROOF -> count++;
                case ENTRANCE, CLEARANCE -> { }
            }
        }
        return count;
    }

    public record BuildingStock(int required, int available, int missing) {}

    /** Starter-only quote: temporary sections consume stock and their later removal is not a refund. */
    public static BuildingStock quote(int permanent, int install, int available) {
        if (permanent != solidCount(REFERENCE) || install < 0 || install > ShelterBuildSite.MAX_TEMPORARY_SUPPORTS
                || available < 0) {
            throw new IllegalArgumentException("Invalid starter stock quote");
        }
        int required = permanent + install * SUPPORT_COST.itemsPerCell();
        return new BuildingStock(required, available, Math.max(0, required - available));
    }

    public static Result<MaterializedShelter, MaterializedShelter.Failure> materialize(ShelterPlan plan) {
        return MaterializedShelter.create(plan, PREFERENCE, PREFERENCE, PREFERENCE,
                List.of(new ConstructionPalette.Candidate(MATERIAL, FAMILY, TAGS, solidCount(plan), true)));
    }
}
