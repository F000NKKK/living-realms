package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Edge;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftVanillaHomeScaffoldsTest {
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(-8, 0, -8), new BlockPoint(25, 30, 25));
    private static final BlockPoint BASE = new BlockPoint(2, 10, 4);
    private static final BlockPoint DECK = new BlockPoint(2, 13, 4);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ScaffoldingBlock scaffold() {
        return (ScaffoldingBlock) Blocks.SCAFFOLDING;
    }

    @Test
    void towerMustBeDryAnchoredAndClearAboveTheDeck() {
        var anchor = new BlockPos(BASE.x(), BASE.y() - 1, BASE.z());
        var floor = MinecraftVanillaHomeScaffolds.dryTower(BASE, DECK, TERRITORY, pos -> pos.equals(anchor)
                ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), p -> true, scaffold());
        assertEquals(List.of(BASE, new BlockPoint(2, 11, 4), new BlockPoint(2, 12, 4)), floor);
        assertTrue(MinecraftVanillaHomeScaffolds.dryTower(BASE, DECK, TERRITORY,
                p -> Blocks.AIR.defaultBlockState(), p -> true, scaffold()).isEmpty());
        for (var blocked : List.of(new BlockPos(2, 11, 4), new BlockPos(2, 14, 4))) {
            for (var obstruction : List.of(Blocks.WATER.defaultBlockState(), Blocks.BRICKS.defaultBlockState())) {
                assertTrue(MinecraftVanillaHomeScaffolds.dryTower(BASE, DECK, TERRITORY, pos -> pos.equals(blocked)
                        ? obstruction : pos.equals(anchor) ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                        p -> true, scaffold()).isEmpty());
            }
        }
        assertTrue(MinecraftVanillaHomeScaffolds.dryTower(BASE, DECK, TERRITORY, pos -> pos.equals(anchor)
                ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                p -> !p.equals(DECK), scaffold()).isEmpty());
        assertTrue(MinecraftVanillaHomeScaffolds.dryTower(BASE, DECK, TERRITORY, pos -> pos.equals(anchor)
                ? null : Blocks.AIR.defaultBlockState(), p -> true, scaffold()).isEmpty());
    }

    @Test
    void exteriorTowersCombineCoverageWithoutOverlappingAndCleanUpInReverseOrder() {
        var landing = new BlockPoint(2, 10, 7);
        var origin = new BlockPoint(3, 10, 4);
        var footprint = new Cuboid(origin, new BlockPoint(9, 10, 10));
        var site = new MinecraftVanillaHomeSite.Site(origin, landing, List.of(), List.of(), 0);
        var house = MinecraftVanillaHome.readPlan().ok().toOptional().orElseThrow();
        var work = MinecraftVanillaHomeWorkPlan.at(house, site, TERRITORY).ok().toOptional().orElseThrow();
        var budget = new MemoryBudget(512_000);
        var checked = new ArrayList<BlockPoint>();
        var visibleGroups = new java.util.HashMap<BlockPoint, java.util.Set<List<BlockPoint>>>();
        var tower = MinecraftVanillaHomeScaffolds.inspect(work, footprint, TERRITORY, landing, budget,
                (a, b) -> Edge.PASSABLE, pos -> pos.getY() == 9 ? Blocks.COBBLESTONE.defaultBlockState()
                        : Blocks.AIR.defaultBlockState(), p -> true, scaffold(), (stance, targets, prior) -> {
                            assertFalse(footprint.min().x() <= stance.x() && stance.x() <= footprint.max().x()
                                    && footprint.min().z() <= stance.z() && stance.z() <= footprint.max().z());
                            assertTrue(targets.stream().noneMatch(prior::contains));
                            checked.add(stance);
                            visibleGroups.computeIfAbsent(stance, key -> new java.util.HashSet<>()).add(List.copyOf(targets));
                            return true;
                        }).orElseThrow();
        assertTrue(tower.covered() > 0 && tower.covered() < tower.elevatedGroups());
        assertTrue(tower.towers().size() > 1 && tower.towers().size() <= 4);
        assertTrue(tower.towers().stream().allMatch(part -> checked.contains(part.deck())));
        assertEquals(tower.covered(), tower.towers().stream()
                .flatMap(part -> visibleGroups.get(part.deck()).stream()).distinct().count());
        assertEquals(tower.install().size(), new java.util.HashSet<>(tower.install()).size());
        assertTrue(tower.install().size() <= io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.MAX_TEMPORARY_SUPPORTS);
        assertEquals(tower.install().reversed(), tower.cleanup());
        assertEquals(tower.towers().getLast().install().getLast(), tower.cleanup().getFirst());
        assertTrue(tower.groundApproach() > 0);
        assertEquals(tower.groundApproach(), tower.groundRetreat());
        assertEquals(0, budget.reservedBytes());
        var occluded = MinecraftVanillaHomeScaffolds.inspect(work, footprint, TERRITORY, landing, budget,
                (a, b) -> Edge.PASSABLE, pos -> pos.getY() == 9 ? Blocks.COBBLESTONE.defaultBlockState()
                        : Blocks.AIR.defaultBlockState(), p -> true, scaffold(), (stance, targets, prior) ->
                        prior.stream().filter(p -> p.x() < footprint.min().x() || p.x() > footprint.max().x()
                                        || p.z() < footprint.min().z() || p.z() > footprint.max().z())
                                .map(p -> new BlockPoint(p.x(), 0, p.z())).distinct().count() == 1)
                .orElseThrow();
        assertEquals(1, occluded.towers().size());
        assertTrue(occluded.covered() < tower.covered());
        assertTrue(MinecraftVanillaHomeScaffolds.inspect(work, footprint, TERRITORY, landing, budget,
                (a, b) -> Edge.BLOCKED, pos -> pos.getY() == 9 ? Blocks.COBBLESTONE.defaultBlockState()
                        : Blocks.AIR.defaultBlockState(), p -> true, scaffold(),
                (stance, targets, prior) -> fail("no route to and from base")).isEmpty());
    }
}
