package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.*;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterBuildSiteTest {
    private static final BlockPoint ORIGIN = new BlockPoint(8, 64, 8);
    private static final BlockPoint REFUGE = new BlockPoint(7, 65, 10);
    private static final Cuboid PLOT = new Cuboid(ORIGIN, new BlockPoint(12, 68, 12));
    private static final Cuboid SITE = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(14, 69, 14));
    private static final NamespacedId COBBLE = new NamespacedId("minecraft", "cobblestone");
    private static final NamespacedId STONE = new NamespacedId("livingrealms", "stone");

    private static MaterializedShelter model() {
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, PLOT).ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(STONE, Set.of());
        return MaterializedShelter.create(shape, preference, preference, preference,
                List.of(new ConstructionPalette.Candidate(COBBLE, STONE, Set.of(
                        new NamespacedId("livingrealms", "construction/floor"),
                        new NamespacedId("livingrealms", "construction/wall"),
                        new NamespacedId("livingrealms", "construction/roof")), 96, true)))
                .ok().toOptional().orElseThrow();
    }

    private static ShelterBuildSite.Sample terrain(BlockPoint p) {
        if (!SITE.contains(p)) return UNKNOWN;
        return p.y() == 63 || (p.y() == 64 && !PLOT.contains(p)) ? SOLID_SUPPORT : OPEN;
    }

    private static boolean connected(Set<BlockPoint> blocks, BlockPoint wanted) {
        var queue = new ArrayDeque<BlockPoint>();
        var seen = new HashSet<BlockPoint>();
        queue.add(REFUGE);
        seen.add(REFUGE);
        while (!queue.isEmpty()) {
            var p = queue.removeFirst();
            if (wanted.equals(p)) return true;
            for (var n : List.of(new BlockPoint(p.x()+1,p.y(),p.z()), new BlockPoint(p.x()-1,p.y(),p.z()),
                    new BlockPoint(p.x(),p.y(),p.z()+1), new BlockPoint(p.x(),p.y(),p.z()-1))) {
                if (terrain(n) != OPEN || blocks.contains(n)
                        || blocks.contains(new BlockPoint(n.x(), n.y()+1, n.z()))) continue;
                var floor = new BlockPoint(n.x(), n.y()-1, n.z());
                if ((terrain(floor) == SOLID_SUPPORT || blocks.contains(floor)) && seen.add(n)) queue.add(n);
            }
        }
        return false;
    }

    @Test
    void plansAndIndependentlyReplaysAllNinetySixBlocksOverASiteWithAnInitiallyMissingFloor() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        var sampled = new HashSet<BlockPoint>();
        var result = ShelterBuildSite.plan(model, SITE, REFUGE, ShelterBuildPlan.MAX_ATTEMPTS, budget,
                COBBLE::equals, point -> { assertTrue(sampled.add(point)); return terrain(point); });
        assertTrue(result.isOk(), result.toString());
        var schedule = result.ok().toOptional().orElseThrow();
        assertEquals(9 * 9 * 7, sampled.size());
        assertEquals(96, schedule.size());
        var placed = new HashSet<BlockPoint>();
        int roof = 0;
        for (var placement : schedule) {
            var cell = model.cellAt(placement.cellIndex());
            assertTrue(connected(placed, placement.stance()), "approach to " + cell);
            assertTrue(placed.add(cell.point()));
            assertTrue(connected(placed, placement.stance()), "return from " + cell);
            if (cell.role() == ShelterPlan.Role.ROOF) roof++;
        }
        assertEquals(25, roof);
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void refusesUnknownOrBlockedFootprintAndDoesNotSearchAnUnverifiedSite() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        for (var obstruction : List.of(UNKNOWN, OBSTRUCTION)) {
            var result = ShelterBuildSite.plan(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                    p -> p.equals(ORIGIN) ? obstruction : terrain(p));
            assertEquals(ShelterBuildPlan.Failure.CLEARANCE_UNVERIFIED, result.err().toOptional().orElseThrow());
        }
        var result = ShelterBuildSite.plan(model, SITE, REFUGE, 512, budget, COBBLE::equals,
                p -> p.equals(REFUGE) ? UNKNOWN : terrain(p));
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT, result.err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void validatesBoundsMaterialsAndBudgetsBeforeReadingAndReturnsNoPartialSchedule() {
        var model = model();
        var budget = new MemoryBudget(512_000);
        ShelterBuildSite.Reader unread = p -> fail("invalid site must not be sampled");
        for (var site : List.of(new Cuboid(new BlockPoint(Integer.MIN_VALUE, 63, 6), SITE.max()),
                new Cuboid(SITE.min(), new BlockPoint(14, 69, Integer.MAX_VALUE)),
                new Cuboid(SITE.min(), new BlockPoint(14, Integer.MAX_VALUE, 14)), PLOT)) {
            assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                    ShelterBuildSite.plan(model, site, REFUGE, 512, budget, COBBLE::equals, unread)
                            .err().toOptional().orElseThrow());
        }
        assertEquals(ShelterBuildPlan.Failure.INVALID_INPUT,
                ShelterBuildSite.plan(model, SITE, REFUGE, 512, budget, b -> false, unread)
                        .err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.MEMORY_REFUSED,
                ShelterBuildSite.plan(model, SITE, REFUGE, 512, new MemoryBudget(0), COBBLE::equals, unread)
                        .err().toOptional().orElseThrow());
        assertEquals(ShelterBuildPlan.Failure.SEARCH_LIMIT,
                ShelterBuildSite.plan(model, SITE, REFUGE, 1, budget, COBBLE::equals, ShelterBuildSiteTest::terrain)
                        .err().toOptional().orElseThrow());
        assertEquals(0, budget.reservedBytes());
    }
}
