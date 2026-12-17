package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftShelterStagingTest {
    private static final UUID TOKEN = new UUID(0, 4), WORKER = new UUID(0, 5);
    private static final BlockPoint MARKER = new BlockPoint(0, 64, 0), STOCK = new BlockPoint(1, 64, 0),
            REFUGE = new BlockPoint(3, 64, 2), SUPPORT = new BlockPoint(4, 63, 2);
    private static final Cuboid PLOT = new Cuboid(new BlockPoint(0, 62, 0), new BlockPoint(20, 72, 20));
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final Settlement SETTLEMENT = new Settlement(new UUID(0, 1), new UUID(0, 2), WORLD, PLOT, new Revision(3));
    private static final ShelterPlan PLAN = ShelterPlan.create(new BlockPoint(5, 64, 2), 5, 5, 3, PLOT)
            .ok().toOptional().orElseThrow();

    @Test
    void exactPhysicalArrivalRetainsOriginalStagedInputsAndPhases() {
        var installed = new ArrayList<>(List.of(new ShelterBuildSite.SupportAction(SUPPORT, REFUGE)));
        var schedule = new ShelterBuildSite.Schedule(installed, List.of(new ShelterBuildPlan.Placement(2, REFUGE),
                new ShelterBuildPlan.Placement(0, REFUGE)), installed);
        var task = staging(schedule);
        installed.clear();

        var waiting = task.arrived(REFUGE, 30, 55);
        assertEquals(MinecraftShelterStaging.Phase.WALKING, task.phase());
        assertEquals(MinecraftShelterStaging.Phase.WAITING, waiting.phase());
        assertSame(task.schedule(), waiting.schedule());
        assertEquals(List.of(2, 0), waiting.schedule().permanent().stream().map(ShelterBuildPlan.Placement::cellIndex).toList());
        assertEquals(SUPPORT, waiting.schedule().install().getFirst().point());
        assertEquals(SUPPORT, waiting.schedule().remove().getFirst().point());
        assertSame(PLAN, waiting.plan());
        assertEquals(STOCK, waiting.stock());
        assertEquals(WORKER, waiting.worker());
        assertEquals(TOKEN, waiting.token());
        assertTrue(waiting.matches(SETTLEMENT, STOCK, 54));
        assertFalse(waiting.matches(SETTLEMENT, STOCK, 55));
        assertThrows(IllegalArgumentException.class, () -> waiting.arrived(REFUGE, 31, 60));
    }

    @Test
    void directBuildRequestSurvivesPreAdmissionRefusalAndWaitsForRetry() {
        var task = staging(new ShelterBuildSite.Schedule(List.of(), List.of(), List.of()));
        var otherToken = new UUID(0, 99);
        var requests = new java.util.HashSet<>(List.of(TOKEN, otherToken));
        assertFalse(task.automaticApprovalDue(requests, 29, 0));
        assertTrue(requests.contains(TOKEN));
        var arrived = task.arrived(REFUGE, 30, 55);
        assertTrue(arrived.automaticApprovalDue(requests, 30, 0));
        assertTrue(requests.contains(TOKEN));
        assertFalse(arrived.automaticApprovalDue(requests, 39, 40));
        assertTrue(arrived.automaticApprovalDue(requests, 40, 40));
        assertTrue(arrived.automaticApprovalDue(requests, 54, 40));
        assertFalse(arrived.automaticApprovalDue(requests, 55, 40));
        assertEquals(java.util.Set.of(TOKEN, otherToken), requests);
        // Only successful host admission removes the exact token.
        assertTrue(requests.remove(TOKEN));
        assertFalse(arrived.automaticApprovalDue(requests, 54, 40));
        assertEquals(java.util.Set.of(otherToken), requests);
        assertFalse(arrived.automaticApprovalDue(java.util.Set.of(), 31, 0));
    }

    @Test
    void staleScopeCannotConfirmOrExtendTheStaging() {
        var task = staging(new ShelterBuildSite.Schedule(List.of(), List.of(), List.of()));
        var revised = new Settlement(SETTLEMENT.id(), SETTLEMENT.founder(), WORLD, PLOT, new Revision(4));
        var replacedFounder = new Settlement(SETTLEMENT.id(), WORKER, WORLD, PLOT, SETTLEMENT.revision());
        assertFalse(task.matches(revised, STOCK, 30));
        assertFalse(task.matches(replacedFounder, STOCK, 30));
        assertFalse(task.matches(SETTLEMENT, MARKER, 30));
        assertThrows(IllegalArgumentException.class, () -> task.arrived(MARKER, 30, 50));
        assertThrows(IllegalArgumentException.class, () -> task.arrived(REFUGE, 30, 30));
        assertThrows(IllegalArgumentException.class, () -> task.arrived(REFUGE, 40, 50));
    }

    @Test
    void scaffoldTerminalOutcomesReleaseTheWorkerWithoutReleasingTheOrderInFlight() {
        var phase = MinecraftShelterStaging.BuilderPhase.class;
        var active = java.util.EnumSet.of(MinecraftShelterStaging.BuilderPhase.UNAPPROVED,
                MinecraftShelterStaging.BuilderPhase.SAVED, MinecraftShelterStaging.BuilderPhase.APPROACHING,
                MinecraftShelterStaging.BuilderPhase.AT_SCAFFOLD, MinecraftShelterStaging.BuilderPhase.SAVING_INTENT,
                MinecraftShelterStaging.BuilderPhase.INTENT_SAVED, MinecraftShelterStaging.BuilderPhase.APPLYING_SCAFFOLD,
                MinecraftShelterStaging.BuilderPhase.VERIFYING_SCAFFOLD, MinecraftShelterStaging.BuilderPhase.SCAFFOLDS_CONFIRMED,
                MinecraftShelterStaging.BuilderPhase.BUILDING_HOME);
        for (var value : java.util.EnumSet.allOf(phase)) {
            assertEquals(active.contains(value), value.holdsWorker(), value.name());
        }
    }

    private static MinecraftShelterStaging staging(ShelterBuildSite.Schedule schedule) {
        return new MinecraftShelterStaging(TOKEN, WORKER, SETTLEMENT, MARKER, true, STOCK, PLAN, PLOT, REFUGE,
                schedule, 40, MinecraftShelterStaging.Phase.WALKING);
    }
}
