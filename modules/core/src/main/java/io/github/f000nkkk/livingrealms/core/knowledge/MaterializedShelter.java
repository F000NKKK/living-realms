package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Detached shelter material proposal, not a reservation or native placement authority. */
public final class MaterializedShelter {

    public record Preference(NamespacedId family, Set<NamespacedId> processing) {
        public Preference {
            requireNonNull(family);
            processing = Set.copyOf(processing);
        }
    }

    public record Failure(ShelterPlan.Role role, ConstructionPalette.Failure cause) {}

    @FunctionalInterface
    public interface Visitor {
        /** None denotes required clearance, not permission to remove existing blocks. */
        void accept(BlockPoint point, ShelterPlan.Role role, Option<NamespacedId> block);
    }

    private static final List<ShelterPlan.Role> SOLID = List.of(
            ShelterPlan.Role.FLOOR, ShelterPlan.Role.WALL, ShelterPlan.Role.ROOF);
    private static final Map<ShelterPlan.Role, NamespacedId> ROLE_TAGS = Map.of(
            ShelterPlan.Role.FLOOR, new NamespacedId("livingrealms", "construction/floor"),
            ShelterPlan.Role.WALL, new NamespacedId("livingrealms", "construction/wall"),
            ShelterPlan.Role.ROOF, new NamespacedId("livingrealms", "construction/roof"));

    private final ShelterPlan plan;
    private final Map<ShelterPlan.Role, List<ConstructionPalette.Allocation>> palettes;

    private MaterializedShelter(ShelterPlan plan,
            Map<ShelterPlan.Role, List<ConstructionPalette.Allocation>> palettes) {
        this.plan = plan;
        this.palettes = Map.copyOf(palettes);
    }

    /** Fixed allocation order: floor, walls, roof. A rejected proposal consumes nothing. */
    public static Result<MaterializedShelter, Failure> create(ShelterPlan plan,
            Preference floor, Preference wall, Preference roof, List<ConstructionPalette.Candidate> stock) {
        requireNonNull(plan);
        var preferences = Map.of(ShelterPlan.Role.FLOOR, floor, ShelterPlan.Role.WALL, wall,
                ShelterPlan.Role.ROOF, roof);
        requireNonNull(stock);
        if (stock.size() > ConstructionPalette.MAX_CANDIDATES) {
            return err(new Failure(ShelterPlan.Role.FLOOR, ConstructionPalette.Failure.CAPACITY));
        }
        var available = new ArrayList<>(stock);
        var indexByBlock = new java.util.HashMap<NamespacedId, Integer>();
        for (int i = 0; i < available.size(); i++) {
            indexByBlock.put(available.get(i).block(), i);
        }
        var demands = new EnumMap<ShelterPlan.Role, Integer>(ShelterPlan.Role.class);
        for (int i = 0; i < plan.cellCount(); i++) {
            demands.merge(plan.roleAt(i), 1, Integer::sum);
        }
        var palettes = new EnumMap<ShelterPlan.Role, List<ConstructionPalette.Allocation>>(ShelterPlan.Role.class);
        for (var role : SOLID) {
            var preference = preferences.get(role);
            var required = new java.util.HashSet<>(preference.processing());
            required.add(ROLE_TAGS.get(role));
            var selected = ConstructionPalette.select(preference.family(), required, demands.get(role), available);
            if (selected.isErr()) {
                return err(new Failure(role, selected.err().toOptional().orElseThrow()));
            }
            var allocation = selected.ok().toOptional().orElseThrow();
            palettes.put(role, allocation);
            for (var amount : allocation) {
                // The selector has already rejected duplicate IDs and returned only stock rows.
                int i = indexByBlock.get(amount.block());
                var row = available.get(i);
                available.set(i, new ConstructionPalette.Candidate(row.block(), row.family(),
                        row.tags(), row.available() - amount.count(), row.safe()));
            }
        }
        return ok(new MaterializedShelter(plan, palettes));
    }

    /** Inclusive approved footprint without exposing the internal plan implementation. */
    public Cuboid bounds() {
        return plan.bounds();
    }

    ShelterPlan geometry() {
        return plan;
    }

    /** Package-private reconstruction from validated archive geometry and palettes. */
    static MaterializedShelter fromArchive(ShelterPlan plan,
            Map<ShelterPlan.Role, List<ConstructionPalette.Allocation>> palettes) {
        return new MaterializedShelter(plan, palettes);
    }

    public Map<ShelterPlan.Role, List<ConstructionPalette.Allocation>> palettes() {
        return palettes;
    }

    public record Cell(BlockPoint point, ShelterPlan.Role role, Option<NamespacedId> block) {}

    public int cellCount() {
        return plan.cellCount();
    }

    /** Constant-size random access to the same canonical stream used for preview. */
    public Cell cellAt(int index) {
        var role = plan.roleAt(index);
        var palette = palettes.get(role);
        return new Cell(plan.positionAt(index), role,
                palette == null ? none() : some(distributed(palette, plan.roleOrdinalAt(index))));
    }

    /** Aggregate exact desired block IDs across structural roles. This is not
     * an item cost: the native adapter must resolve and verify placement states. */
    public record BlockCount(NamespacedId block, int count) {}

    public List<BlockCount> blockCounts() {
        var counts = new java.util.TreeMap<NamespacedId, Integer>();
        for (var palette : palettes.values()) {
            for (var allocation : palette) counts.merge(allocation.block(), allocation.count(), Integer::sum);
        }
        return counts.entrySet().stream()
                .map(entry -> new BlockCount(entry.getKey(), entry.getValue())).toList();
    }

    /** Stream geometry in canonical order, distributing accents evenly among role cells. */
    public void visit(Visitor visitor) {
        requireNonNull(visitor);
        var ordinals = new EnumMap<ShelterPlan.Role, Integer>(ShelterPlan.Role.class);
        for (int i = 0; i < plan.cellCount(); i++) {
            var role = plan.roleAt(i);
            var palette = palettes.get(role);
            Option<NamespacedId> block = none();
            if (palette != null) {
                int ordinal = ordinals.getOrDefault(role, 0);
                block = some(distributed(palette, ordinal));
                ordinals.put(role, ordinal + 1);
            }
            visitor.accept(plan.positionAt(i), role, block);
        }
    }

    private static NamespacedId distributed(List<ConstructionPalette.Allocation> palette, int ordinal) {
        int base = palette.getFirst().count();
        int total = 0;
        for (var allocation : palette) {
            total += allocation.count();
        }
        int accents = total - base;
        int previous = ordinal * accents / total;
        int next = (ordinal + 1) * accents / total;
        if (previous == next) {
            return palette.getFirst().block();
        }
        // Exactly one accent at this position; ordinal of accent is previous.
        int offset = previous;
        for (int i = 1; i < palette.size() - 1; i++) {
            var allocation = palette.get(i);
            if (offset < allocation.count()) {
                return allocation.block();
            }
            offset -= allocation.count();
        }
        return palette.getLast().block();
    }
}
