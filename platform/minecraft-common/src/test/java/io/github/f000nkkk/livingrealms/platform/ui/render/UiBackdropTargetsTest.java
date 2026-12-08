package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropTargetsTest {
    private record Fake(int id, int width, int height, List<Integer> closed, boolean failClose) implements AutoCloseable {
        @Override
        public void close() {
            closed.add(id);
            if (failClose) {
                throw new IllegalStateException("fixture close");
            }
        }
    }

    private static void initialize(Fake target, int width, int height) {
        assertEquals(width, target.width());
        assertEquals(height, target.height());
    }

    @Test
    void reusesGenerationAndReleasesBeforeResizeWithoutDoubleCharge() {
        var budget = new MemoryBudget(108);
        var closed = new ArrayList<Integer>();
        int[] counter = {0};
        var pool = new UiBackdropTargets<>(budget, (w,h) -> {
            assertTrue(budget.reservedBytes() > 0);
            return new Fake(++counter[0],w,h,closed,false);
        }, UiBackdropTargetsTest::initialize);
        var plan = new UiBackdropPlan(3,5);
        var first = pool.prepare(plan);
        assertTrue(first.isOk());
        var value = first.unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(3,value.scene().width());
        assertEquals(5,value.scene().height());
        assertEquals(2,value.horizontal().width());
        assertEquals(3,value.vertical().height());
        assertNotSame(value.horizontal(),value.vertical());
        assertEquals(108,budget.reservedBytes());
        assertSame(first,pool.prepare(new UiBackdropPlan(3,5)));
        assertEquals(3,counter[0]);
        assertTrue(closed.isEmpty());
        assertTrue(pool.prepare(new UiBackdropPlan(100,100)).isErr());
        assertEquals(List.of(3,2,1),closed);
        assertEquals(0,budget.reservedBytes());
        assertEquals(3,counter[0]);
        assertTrue(pool.prepare(new UiBackdropPlan(2,2)).isOk());
        assertEquals(24,budget.reservedBytes());
        pool.close();
        pool.close();
        assertEquals(List.of(3,2,1,6,5,4),closed);
        assertEquals(0,budget.reservedBytes());
        assertEquals(108,budget.peakBytes());
    }

    @Test
    void partialAllocationRollsBackAndCanBeRetried() {
        for (int failAt : new int[]{1,2,3}) {
            var budget = new MemoryBudget(108);
            var closed = new ArrayList<Integer>();
            int[] counter = {0};
            var pool = new UiBackdropTargets<>(budget,(w,h) -> {
                int id = ++counter[0];
                if (id == failAt) {
                    throw new IllegalStateException("fixture allocation");
                }
                return new Fake(id,w,h,closed,false);
            }, UiBackdropTargetsTest::initialize);
            assertThrows(IllegalStateException.class, () -> pool.prepare(new UiBackdropPlan(3,5)));
            var expected = new ArrayList<Integer>();
            for (int id = failAt - 1; id > 0; id--) {
                expected.add(id);
            }
            assertEquals(expected,closed);
            assertEquals(0,budget.reservedBytes());
            assertTrue(pool.prepare(new UiBackdropPlan(3,5)).isOk());
            pool.close();
            assertEquals(0,budget.reservedBytes());
        }
    }

    @Test
    void failedPhysicalCleanupRetainsChargeAndPreventsReuse() {
        var budget = new MemoryBudget(108);
        var closed = new ArrayList<Integer>();
        int[] counter = {0};
        var pool = new UiBackdropTargets<>(budget,(w,h) -> new Fake(++counter[0],w,h,closed,counter[0]==2), UiBackdropTargetsTest::initialize);
        assertTrue(pool.prepare(new UiBackdropPlan(3,5)).isOk());
        assertThrows(RuntimeException.class,pool::close);
        assertEquals(List.of(3,2,1),closed);
        assertEquals(108,budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> pool.prepare(new UiBackdropPlan(2,2)));
        assertEquals(3,counter[0]);

        var otherBudget = new MemoryBudget(108);
        var other = new UiBackdropTargets<>(otherBudget,(w,h) -> {
            if (w == 2) {
                throw new AssertionError("fixture allocation");
            }
            return new Fake(1,w,h,new ArrayList<>(),true);
        }, UiBackdropTargetsTest::initialize);
        var failure = assertThrows(AssertionError.class, () -> other.prepare(new UiBackdropPlan(3,5)));
        assertEquals(1,failure.getSuppressed().length);
        assertEquals(108,otherBudget.reservedBytes());
    }

    @Test
    void initializationFailureRetiresEvenThePartiallyAllocatedTarget() {
        for (int failAt : new int[]{1,2,3}) {
            var budget = new MemoryBudget(108);
            var closed = new ArrayList<Integer>();
            int[] counter = {0};
            var pool = new UiBackdropTargets<>(budget,
                    (w,h) -> new Fake(++counter[0],w,h,closed,false),
                    (target,w,h) -> {
                        assertEquals(108,budget.reservedBytes());
                        initialize(target,w,h);
                        if (target.id() == failAt) {
                            throw new IllegalStateException("partial initialization");
                        }
                    });
            var failure = assertThrows(IllegalStateException.class, () -> pool.prepare(new UiBackdropPlan(3,5)));
            assertEquals("partial initialization",failure.getMessage());
            var expected = new ArrayList<Integer>();
            for (int id = failAt; id > 0; id--) {
                expected.add(id);
            }
            assertEquals(expected,closed);
            assertEquals(0,budget.reservedBytes());
            assertEquals(0L,budget.snapshot().activeReservations());
            assertTrue(pool.prepare(new UiBackdropPlan(3,5)).isOk());
            pool.close();
            assertEquals(0,budget.reservedBytes());
        }
    }

    @Test
    void partialInitializationAndFailedRollbackKeepGenerationCharged() {
        var budget = new MemoryBudget(108);
        var closed = new ArrayList<Integer>();
        int[] counter = {0};
        var pool = new UiBackdropTargets<>(budget,
                (w,h) -> new Fake(++counter[0],w,h,closed,counter[0]==2),
                (target,w,h) -> {
                    if (target.id() == 2) {
                        throw new IllegalStateException("partial initialization");
                    }
                    initialize(target,w,h);
                });
        var failure = assertThrows(IllegalStateException.class, () -> pool.prepare(new UiBackdropPlan(3,5)));
        assertEquals("partial initialization",failure.getMessage());
        assertEquals(1,failure.getSuppressed().length);
        assertEquals(List.of(2,1),closed);
        assertEquals(108,budget.reservedBytes());
        assertEquals(1L,budget.snapshot().activeReservations());
        assertThrows(IllegalStateException.class, () -> pool.prepare(new UiBackdropPlan(2,2)));
        assertThrows(IllegalStateException.class,pool::close);
        assertEquals(2,counter[0]);
    }

    @Test
    void replacementRendererWaitsForPreviousGenerationEvenWithSpareCapacity() {
        var root = new MemoryBudget(UiBackdropPlan.MAX_BYTES);
        var oldBudget = root.child(UiBackdropPlan.MAX_BYTES);
        var replacementBudget = root.child(UiBackdropPlan.MAX_BYTES);
        var closed = new ArrayList<Integer>();
        int[] counter = {0};
        UiBackdropTargets.Factory<Fake> factory =
                (w,h) -> new Fake(++counter[0],w,h,closed,false);
        var old = new UiBackdropTargets<>(oldBudget.child(UiBackdropPlan.MAX_BYTES), factory,
                UiBackdropTargetsTest::initialize);
        var replacement = new UiBackdropTargets<>(replacementBudget.child(UiBackdropPlan.MAX_BYTES),
                factory, UiBackdropTargetsTest::initialize);
        var plan = new UiBackdropPlan(3,5);
        assertTrue(UiBackdropTargets.generationAvailable(root));
        assertTrue(old.prepare(plan).isOk());
        assertEquals(plan.bytes(), oldBudget.reservedBytes());
        assertEquals(0, replacementBudget.reservedBytes());
        assertTrue(root.availableBytes() > plan.bytes());
        assertFalse(UiBackdropTargets.generationAvailable(root));
        assertEquals(3,counter[0]);

        assertFalse(UiBackdropRetirement.finish(() -> false, () -> fail("fence"), old::close));
        assertFalse(UiBackdropTargets.generationAvailable(root));
        assertTrue(UiBackdropRetirement.finish(() -> true, () -> {}, old::close));
        assertTrue(UiBackdropTargets.generationAvailable(root));
        assertEquals(0, oldBudget.reservedBytes());
        assertTrue(replacement.prepare(plan).isOk());
        assertEquals(plan.bytes(), root.reservedBytes());
        replacement.close();
        assertEquals(0, root.reservedBytes());
        assertEquals(plan.bytes(), root.peakBytes());
        assertEquals(List.of(3,2,1,6,5,4),closed);
    }

    @Test
    void uncertainCleanupRetainsSharedChargeAndBlocksFreshRenderer() {
        var root = new MemoryBudget(UiBackdropPlan.MAX_BYTES);
        var old = new UiBackdropTargets<>(root.child(UiBackdropPlan.MAX_BYTES),
                (w,h) -> new Fake(1,w,h,new ArrayList<>(),true), UiBackdropTargetsTest::initialize);
        var plan = new UiBackdropPlan(3,5);
        assertTrue(old.prepare(plan).isOk());
        assertThrows(RuntimeException.class, old::close);
        var freshBudget = root.child(UiBackdropPlan.MAX_BYTES);
        assertEquals(0, freshBudget.reservedBytes());
        assertEquals(plan.bytes(), root.reservedBytes());
        assertEquals(1, root.snapshot().activeReservations());
        assertFalse(UiBackdropTargets.generationAvailable(root));
        assertThrows(NullPointerException.class, () -> UiBackdropTargets.generationAvailable(null));
    }

    @Test
    void ownerAndNullContracts() throws InterruptedException {
        var budget = new MemoryBudget(108);
        UiBackdropTargets.Factory<Fake> factory = (w,h) -> new Fake(1,w,h,new ArrayList<>(),false);
        assertThrows(NullPointerException.class, () -> new UiBackdropTargets<>(null,factory,UiBackdropTargetsTest::initialize));
        assertThrows(NullPointerException.class, () -> new UiBackdropTargets<Fake>(budget,null,UiBackdropTargetsTest::initialize));
        assertThrows(NullPointerException.class, () -> new UiBackdropTargets<>(budget,factory,null));
        var pool = new UiBackdropTargets<>(budget,factory,UiBackdropTargetsTest::initialize);
        assertThrows(NullPointerException.class, () -> pool.prepare(null));
        var failure = new AtomicReference<Throwable>();
        var worker = Thread.ofPlatform().start(() -> {
            try {
                pool.prepare(new UiBackdropPlan(3,5));
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        worker.join();
        assertInstanceOf(IllegalStateException.class,failure.get());
        assertEquals(0,budget.reservedBytes());
        pool.close();
    }
}
