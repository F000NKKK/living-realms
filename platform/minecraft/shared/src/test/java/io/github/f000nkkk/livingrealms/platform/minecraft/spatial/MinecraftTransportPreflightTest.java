package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Edge;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftTransportPreflightTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void revokedPolicyAndOccupiedDestinationPreventTerrainReads() {
        var current = new AtomicBoolean(true);
        var reads = new AtomicInteger();
        var from = new BlockPoint(0, 64, 0);
        var to = new BlockPoint(1, 64, 0);
        var occupied = new BlockPoint(-1, 64, 0);
        var allowed = new AtomicBoolean(true);
        var probe = new MinecraftCitizenPathProbe(current::get, point -> allowed.get(), point -> {
            reads.incrementAndGet();
            return Observation.CANDIDATE;
        }, Set.of(occupied));
        assertEquals(Edge.PASSABLE, probe.read(from, to));
        assertEquals(2, reads.get());
        assertEquals(Edge.BLOCKED, probe.read(from, occupied));
        allowed.set(false);
        assertEquals(Edge.BLOCKED, probe.read(from, to));
        assertEquals(Edge.BLOCKED, probe.standing(to));
        current.set(false);
        assertEquals(Edge.UNAVAILABLE, probe.read(from, to));
        assertEquals(Edge.UNAVAILABLE, probe.standing(to));
        assertEquals(2, reads.get());
    }

    @Test
    void fullColumnPolicyAndUnavailableTerrainStayConservative() {
        var territory = new Cuboid(new BlockPoint(-2, 63, -2), new BlockPoint(2, 66, 2));
        var point = new BlockPoint(0, 64, 0);
        assertTrue(MinecraftCitizenPathProbe.columnAllowed(territory, point, ignored -> true));
        assertFalse(MinecraftCitizenPathProbe.columnAllowed(territory, point, cell -> cell.y() != 63));
        assertFalse(MinecraftCitizenPathProbe.columnAllowed(territory, point, cell -> cell.y() != 65));
        assertFalse(MinecraftCitizenPathProbe.columnAllowed(territory, new BlockPoint(0, 63, 0), ignored -> true));
        var probe = new MinecraftCitizenPathProbe(() -> true, ignored -> true,
                cell -> cell.equals(point) ? Observation.UNAVAILABLE : Observation.CANDIDATE, Set.of());
        assertEquals(Edge.UNAVAILABLE, probe.standing(point));
        assertEquals(Edge.UNAVAILABLE, probe.read(point, new BlockPoint(1, 64, 0)));
        assertEquals(Edge.BLOCKED, probe.read(point, new BlockPoint(1, 65, 0)));
    }

    @Test
    void ordinaryResourceCapacityCountsMultipleStacksAndPreservesBothInventories() {
        var source = new SimpleContainer(27);
        var destination = new SimpleContainer(27);
        var sample = new ItemStack(Items.WHEAT);
        source.setItem(0, new ItemStack(Items.WHEAT, 64));
        source.setItem(1, new ItemStack(Items.WHEAT, 32));
        source.setItem(2, new ItemStack(Items.APPLE, 7));
        destination.setItem(0, new ItemStack(Items.WHEAT, 60));
        destination.setItem(1, new ItemStack(Items.APPLE, 1));
        var counts = MinecraftTransportPreflight.capacity(source, destination, sample, 128).orElseThrow();
        assertEquals(96, counts.available());
        assertEquals(25 * 64 + 4, counts.destinationRoom());
        assertEquals(128, counts.carrierRoom());
        assertEquals(64, source.getItem(0).getCount());
        assertEquals(60, destination.getItem(0).getCount());
        assertEquals(7, source.getItem(2).getCount());
        assertTrue(MinecraftTransportPreflight.capacity(source, source, sample, 128).isEmpty());
        assertTrue(MinecraftTransportPreflight.capacity(source, destination, ItemStack.EMPTY, 128).isEmpty());
        assertTrue(MinecraftTransportPreflight.capacity(source, new SimpleContainer(3), sample, 128).isEmpty());
    }
}
