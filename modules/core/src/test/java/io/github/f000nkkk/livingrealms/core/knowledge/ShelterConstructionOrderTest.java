package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder.*;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterConstructionOrderTest {
    private static final UUID ORDER = new UUID(0, 1), HOME = new UUID(0, 2), WORKER = new UUID(0, 3);
    private static final Revision APPROVAL = new Revision(5);
    private static final BlockPoint ORIGIN = new BlockPoint(3, 64, 5);
    private static final NamespacedId BLOCK = new NamespacedId("minecraft", "stone");
    private static final NamespacedId FAMILY = new NamespacedId("livingrealms", "material/mineral");

    private static MaterializedShelter plan() {
        var shape = ShelterPlan.create(ORIGIN, 5, 5, 3, new Cuboid(ORIGIN, new BlockPoint(7, 68, 9)))
                .ok().toOptional().orElseThrow();
        var preference = new MaterializedShelter.Preference(FAMILY, Set.of());
        var candidate = new ConstructionPalette.Candidate(BLOCK, FAMILY, Set.of(
                new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof")), 96, true);
        return MaterializedShelter.create(shape, preference, preference, preference, List.of(candidate))
                .ok().toOptional().orElseThrow();
    }

    @Test
    void wholePlanCommitsOnceInCanonicalOrderIncludingClearance() {
        var plan = plan();
        var order = new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, plan);
        int solids = 0;
        for (int i = 0; i < plan.cellCount(); i++) {
            int index = i;
            var cell = plan.cellAt(i);
            if (cell.block().isSome()) solids++;
            assertEquals(new Progress(i, plan.cellCount(), Status.READY), order.progress());
            assertEquals(i + 1, order.advance(WORKER, APPROVAL, cell.point(), step -> {
                assertEquals(new Step(ORDER, HOME, WORKER, APPROVAL, index, cell), step);
                return Outcome.COMMITTED;
            }).ok().toOptional().orElseThrow().verifiedCells());
        }
        assertEquals(96, solids);
        assertEquals(new Progress(125, 125, Status.COMPLETE), order.progress());
        assertTrue(order.advance(WORKER, APPROVAL, ORIGIN, s -> { throw new AssertionError(); })
                .isErrAnd(Failure.FINISHED::equals));
        assertFalse(order.cancel());
    }

    @Test
    void blockedAndRejectedAttemptsDoNotAdvanceAndCancelIsTerminal() {
        var order = new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, plan());
        Committer never = s -> { throw new AssertionError(); };
        assertTrue(order.advance(HOME, APPROVAL, ORIGIN, never).isErrAnd(Failure.WRONG_WORKER::equals));
        assertTrue(order.advance(WORKER, Revision.INITIAL, ORIGIN, never).isErrAnd(Failure.STALE_APPROVAL::equals));
        assertTrue(order.advance(WORKER, APPROVAL, new BlockPoint(Integer.MIN_VALUE, 64, 5), never)
                .isErrAnd(Failure.OUT_OF_REACH::equals));
        var edge = new BlockPoint(ORIGIN.x() - MAX_REACH, ORIGIN.y(), ORIGIN.z());
        assertEquals(new Progress(0, 125, Status.BLOCKED), order.advance(WORKER, APPROVAL, edge,
                s -> Outcome.BLOCKED).ok().toOptional().orElseThrow());
        assertEquals(new Progress(1, 125, Status.READY), order.advance(WORKER, APPROVAL, edge, s -> {
            assertEquals(0, s.index());
            assertTrue(order.advance(WORKER, APPROVAL, ORIGIN, never).isErrAnd(Failure.REENTRANT::equals));
            assertFalse(order.cancel());
            return Outcome.COMMITTED;
        }).ok().toOptional().orElseThrow());
        assertTrue(order.cancel());
        assertFalse(order.cancel());
        assertEquals(new Progress(1, 125, Status.CANCELLED), order.progress());
        assertTrue(order.advance(WORKER, APPROVAL, ORIGIN, never).isErrAnd(Failure.FINISHED::equals));
    }

    @Test
    void explicitUncertaintyQuarantinesWithoutThrowingOrAdvancing() {
        var order = new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, plan());
        assertTrue(order.advance(WORKER, APPROVAL, ORIGIN, s -> Outcome.COMMITTED).isOk());
        var standing = plan().cellAt(1).point();
        assertTrue(order.advance(WORKER, APPROVAL, standing, s -> Outcome.UNCERTAIN)
                .isErrAnd(Failure.RECONCILIATION_REQUIRED::equals));
        assertEquals(new Progress(1, 125, Status.UNCERTAIN), order.progress());
        assertTrue(order.preview(WORKER, APPROVAL, standing).isErrAnd(Failure.RECONCILIATION_REQUIRED::equals));
        assertTrue(order.advance(WORKER, APPROVAL, standing, s -> { throw new AssertionError(); })
                .isErrAnd(Failure.RECONCILIATION_REQUIRED::equals));
        assertFalse(order.cancel());
    }

    @Test
    void callbackFaultDoesNotAcknowledgeACommit() {
        var plan = plan();
        var order = new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, plan);
        assertThrows(IllegalStateException.class, () -> order.advance(WORKER, APPROVAL, ORIGIN,
                s -> { throw new IllegalStateException(); }));
        assertEquals(new Progress(0, 125, Status.UNCERTAIN), order.progress());
        assertTrue(order.advance(WORKER, APPROVAL, ORIGIN, s -> { throw new AssertionError(); })
                .isErrAnd(Failure.RECONCILIATION_REQUIRED::equals));
        assertFalse(order.cancel());
        var invalid = new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, plan);
        assertThrows(NullPointerException.class, () -> invalid.advance(WORKER, APPROVAL, ORIGIN, s -> null));
        assertEquals(Status.UNCERTAIN, invalid.progress().status());
        var fatal = new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, plan);
        assertThrows(AssertionError.class, () -> fatal.advance(WORKER, APPROVAL, ORIGIN, s -> { throw new AssertionError(); }));
        assertEquals(Status.UNCERTAIN, fatal.progress().status());
        assertThrows(NullPointerException.class, () -> new ShelterConstructionOrder(null, HOME, WORKER, APPROVAL, plan));
        assertThrows(NullPointerException.class, () -> new ShelterConstructionOrder(ORDER, null, WORKER, APPROVAL, plan));
        assertThrows(NullPointerException.class, () -> new ShelterConstructionOrder(ORDER, HOME, null, APPROVAL, plan));
        assertThrows(NullPointerException.class, () -> new ShelterConstructionOrder(ORDER, HOME, WORKER, null, plan));
        assertThrows(NullPointerException.class, () -> new ShelterConstructionOrder(ORDER, HOME, WORKER, APPROVAL, null));
    }
}
