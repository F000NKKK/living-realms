package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;

import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.SavedDataWriteAccess;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MinecraftSavedDataLaneTest {
    private static final class Storage implements SavedDataWriteAccess {
        private CompletableFuture<?> tail = CompletableFuture.completedFuture(null);
        private boolean closed;

        @Override public CompletableFuture<?> livingRealms$savedDataTail() { return tail; }
        @Override public void livingRealms$setSavedDataTail(CompletableFuture<?> value) { tail = value; }
        @Override public Path livingRealms$savedDataFolder() { return Path.of("data"); }
        @Override public boolean livingRealms$savedDataClosed() { return closed; }
    }

    @Test
    void nativeSaveWaitsForColdWorkButNeverForOwnerObservation() {
        var storage = new Storage();
        var tasks = new ArrayDeque<Runnable>();
        var lane = new MinecraftSavedDataLane(storage, tasks::add);
        var events = new ArrayDeque<String>();
        assertTrue(lane.isReady());
        lane.execute(() -> events.add("cold"));
        assertFalse(lane.isReady());
        var next = storage.tail.thenRun(() -> events.add("native"));
        storage.tail = next;
        assertFalse(next.isDone());
        assertThrows(RejectedExecutionException.class, () -> lane.execute(() -> fail("overlap")));
        tasks.removeFirst().run();
        assertTrue(next.isDone());
        assertEquals(java.util.List.of("cold", "native"), java.util.List.copyOf(events));
        assertTrue(lane.isReady());
    }

    @Test
    void refusesPendingExceptionalAndClosedStorageWithoutReplacingTail() {
        var storage = new Storage();
        var lane = new MinecraftSavedDataLane(storage, ignored -> fail("unexpected admission"));
        var pending = new CompletableFuture<Void>();
        storage.tail = pending;
        assertFalse(lane.isReady());
        assertThrows(RejectedExecutionException.class, () -> lane.execute(() -> {}));
        assertSame(pending, storage.tail);
        pending.completeExceptionally(new IllegalStateException("native write failed"));
        assertFalse(lane.isReady());
        assertThrows(RejectedExecutionException.class, () -> lane.execute(() -> {}));
        assertSame(pending, storage.tail);
        storage.tail = CompletableFuture.completedFuture(null);
        storage.closed = true;
        var last = storage.tail;
        assertFalse(lane.isReady());
        assertThrows(RejectedExecutionException.class, () -> lane.execute(() -> {}));
        assertSame(last, storage.tail);
    }

    @Test
    void rejectedWorkerRestoresNativeTailAndColdFailureDoesNotPoisonNextSave() {
        var storage = new Storage();
        var before = storage.tail;
        var rejected = new MinecraftSavedDataLane(storage, ignored -> {
            throw new RejectedExecutionException("worker closed");
        });
        assertThrows(RejectedExecutionException.class, () -> rejected.execute(() -> {}));
        assertSame(before, storage.tail);
        assertTrue(rejected.isReady());
        var tasks = new ArrayDeque<Runnable>();
        var lane = new MinecraftSavedDataLane(storage, tasks::add);
        var result = CompletableFuture.supplyAsync(() -> {
            throw new IllegalStateException("cold read failed");
        }, lane);
        var next = storage.tail.thenRun(() -> {});
        storage.tail = next;
        tasks.removeFirst().run();
        assertTrue(result.isCompletedExceptionally());
        assertTrue(next.isDone());
        assertFalse(next.isCompletedExceptionally());
        assertTrue(lane.isReady());
    }
}
