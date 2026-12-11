package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Immutable bounded cost resolution for the exact materialized shelter.
 * Native resolution must admit the default full-block state and ordinary item cost.
 * Retain the same resolved cost for admission and each later commit.
 */
public final class ShelterMaterialRequirements {
    public static final int MAX_ITEMS = 3 * ConstructionPalette.MAX_VARIANTS;

    private final MaterializedShelter plan;
    private final List<PlacementMaterialDemand.ItemCount> demand;
    private final Map<NamespacedId, PlacementMaterialDemand.Cost> costs;

    private ShelterMaterialRequirements(MaterializedShelter plan,
            List<PlacementMaterialDemand.ItemCount> demand,
            Map<NamespacedId, PlacementMaterialDemand.Cost> costs) {
        this.plan = plan;
        this.demand = demand;
        this.costs = Map.copyOf(costs);
    }

    public static Result<ShelterMaterialRequirements, PlacementMaterialDemand.Failure> resolve(
            MaterializedShelter plan, PlacementMaterialDemand.Resolver resolver, MemoryBudget budget) {
        requireNonNull(plan);
        requireNonNull(resolver);
        requireNonNull(budget);
        var states = plan.blockCounts().stream()
                .map(row -> new RepeatingSampleProfile.StateCount(new SampleBlockState(row.block(), Map.of()), row.count()))
                .toList();
        var costs = new HashMap<NamespacedId, PlacementMaterialDemand.Cost>();
        return PlacementMaterialDemand.resolve(states, state -> {
            var cost = requireNonNull(resolver.resolve(state));
            cost.inspect(value -> costs.put(state.block(), value));
            return cost;
        }, budget).map(demand -> new ShelterMaterialRequirements(plan, demand, costs));
    }

    /** Rebuild aggregate demand from validated archived costs without a native resolver. */
    static ShelterMaterialRequirements fromArchive(MaterializedShelter plan,
            Map<NamespacedId, PlacementMaterialDemand.Cost> costs) {
        var totals = new java.util.TreeMap<NamespacedId, Integer>();
        for (var row : plan.blockCounts()) {
            var cost = requireNonNull(costs.get(row.block()));
            totals.merge(cost.item(), row.count() * cost.itemsPerCell(), Integer::sum);
        }
        return new ShelterMaterialRequirements(plan, totals.entrySet().stream()
                .map(row -> new PlacementMaterialDemand.ItemCount(row.getKey(), row.getValue())).toList(), costs);
    }

    boolean samePlan(ShelterMaterialRequirements other) {
        return plan.bounds().equals(other.plan.bounds())
                && plan.palettes().equals(other.plan.palettes()) && costs.equals(other.costs);
    }

    PlacementMaterialDemand.Cost costFor(NamespacedId block) {
        return requireNonNull(costs.get(block));
    }

    public MaterializedShelter plan() {
        return plan;
    }

    public List<PlacementMaterialDemand.ItemCount> demand() {
        return demand;
    }

    /** Clearance requires no item. Solid cells use only the admission-time cost. */
    Option<PlacementMaterialDemand.Cost> costAt(int index) {
        return plan.cellAt(index).block().map(block -> requireNonNull(costs.get(block)));
    }
}
