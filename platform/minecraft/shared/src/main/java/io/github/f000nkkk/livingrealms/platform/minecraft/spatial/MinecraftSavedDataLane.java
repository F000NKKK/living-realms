package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.SavedDataWriteAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import static java.util.Objects.requireNonNull;

/**
 * Append one detached cold operation to a quiescent native SavedData write chain.
 * Only the storage owner may inspect or replace its tail. No owner callbacks or
 * storage references reach the worker. Future native saves chain after the
 * barrier, which completes on the worker itself, not on the next owner tick.
 */
final class MinecraftSavedDataLane implements Executor {
    private final Thread owner = Thread.currentThread();
    private final SavedDataWriteAccess access;
    private final Executor worker;

    static Optional<MinecraftSavedDataLane> open(MinecraftServer server) {
        if (!server.isSameThread()) {
            throw new IllegalStateException("SavedData lane must be opened on the server owner");
        }
        if (!((Object) server.getDataStorage() instanceof SavedDataWriteAccess access)) {
            return Optional.empty();
        }
        Path expected = server.getWorldPath(LevelResource.DATA).toAbsolutePath().normalize();
        if (!expected.equals(access.livingRealms$savedDataFolder().toAbsolutePath().normalize())) {
            return Optional.empty();
        }
        return Optional.of(new MinecraftSavedDataLane(access, Thread::startVirtualThread));
    }

    MinecraftSavedDataLane(SavedDataWriteAccess access, Executor worker) {
        this.access = requireNonNull(access);
        this.worker = requireNonNull(worker);
    }

    boolean isReady() {
        checkOwner();
        return !access.livingRealms$savedDataClosed() && ready(access.livingRealms$savedDataTail());
    }

    private static boolean ready(CompletableFuture<?> tail) {
        return tail.isDone() && !tail.isCompletedExceptionally();
    }

    /**
     * Refuse before accepting work if a native save is pending or the chain has
     * failed. The trusted worker executor must not run inline or discard work.
     * The caller observes its own task result; task failures do not poison
     * future vanilla saves. Never replace a failed native tail.
     */
    @Override public void execute(Runnable command) {
        checkOwner();
        requireNonNull(command);
        var previous = access.livingRealms$savedDataTail();
        if (access.livingRealms$savedDataClosed() || !ready(previous)) {
            throw new RejectedExecutionException("Native SavedData write chain is unavailable");
        }
        var barrier = new CompletableFuture<Void>();
        access.livingRealms$setSavedDataTail(barrier);
        try {
            worker.execute(() -> {
                try {
                    command.run();
                } finally {
                    barrier.complete(null);
                }
            });
        } catch (RuntimeException | Error failure) {
            // Admission was rejected, so no task owns this barrier.
            access.livingRealms$setSavedDataTail(previous);
            barrier.complete(null);
            throw failure;
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("SavedData lane belongs to another thread");
        }
    }
}
