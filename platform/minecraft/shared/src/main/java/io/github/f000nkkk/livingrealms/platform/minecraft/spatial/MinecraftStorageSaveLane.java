package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.StorageIoWorkerAccess;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.StorageRegionDirectoryAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

/** Save evidence runs in the exact native terrain I/O lane, never alongside its region writes. */
final class MinecraftStorageSaveLane {
    // IOWorker submits ordinary queries to foreground priority zero in 26.3.
    private static final int FOREGROUND = 0;
    private static final int WAIT_SECONDS = 10;
    private static final String TERRAIN = "chunk";

    private MinecraftStorageSaveLane() {}

    static CompletableFuture<Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence>> verify(
            IOWorker worker, Path journal, ShelterStorageTransferJournal.Selection current, String identity,
            int version, HolderLookup.Provider registries, DirectorySync host) {
        if (!(worker instanceof StorageIoWorkerAccess access) || access.livingRealms$storageClosing().get()) {
            return CompletableFuture.completedFuture(none());
        }
        var storage = access.livingRealms$regionStorage();
        var info = storage.info();
        var actual = info.dimension().identifier();
        var expected = current.dimension();
        if (!TERRAIN.equals(info.type()) || !expected.namespace().equals(actual.getNamespace())
                || !expected.path().equals(actual.getPath())
                || !((Object) storage instanceof StorageRegionDirectoryAccess address)) {
            return CompletableFuture.completedFuture(none());
        }
        Path region = address.livingRealms$regionDirectory();
        var result = new CompletableFuture<Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence>>();
        // The deadline applies only before the native task starts. Once inside
        // the lane, keep its caller's memory lease until the physical read ends.
        var claimed = new AtomicBoolean();
        CompletableFuture.delayedExecutor(WAIT_SECONDS, TimeUnit.SECONDS, Runnable::run).execute(() -> {
            if (claimed.compareAndSet(false, true)) result.complete(none());
        });
        worker.synchronize(false).whenComplete((ignored, failure) -> {
            if (result.isDone()) return;
            if (failure != null) {
                result.completeExceptionally(failure);
                return;
            }
            try {
                access.livingRealms$storageLane().<Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence>>scheduleWithResult(
                        FOREGROUND, scheduled -> {
                    if (!claimed.compareAndSet(false, true) || access.livingRealms$storageClosing().get()
                            || pending(access, current)) {
                        scheduled.complete(none());
                        return;
                    }
                    try {
                        scheduled.complete(MinecraftSavedShelterObservation.forceStoragePhysicalSave(
                                region, version, expected, journal, current, identity, registries, host));
                    } catch (IOException | RuntimeException error) {
                        scheduled.completeExceptionally(error);
                    }
                }).whenComplete((saved, error) -> {
                    if (error == null) {
                        result.complete(saved);
                    } else {
                        result.completeExceptionally(error);
                    }
                });
            } catch (RuntimeException rejected) {
                result.completeExceptionally(rejected);
            }
        });
        return result;
    }

    private static boolean pending(StorageIoWorkerAccess access, ShelterStorageTransferJournal.Selection current) {
        var move = current.move();
        return pending(access, current, move.source().footprint().min())
                || pending(access, current, move.source().footprint().max())
                || pending(access, current, move.target().footprint().min())
                || pending(access, current, move.target().footprint().max());
    }

    private static boolean pending(StorageIoWorkerAccess access, ShelterStorageTransferJournal.Selection current,
            BlockPoint point) {
        var chunk = ShelterPlacementSaveCoverage.chunkAt(current.dimension(), point);
        return access.livingRealms$storageWrites().containsKey(new ChunkPos(chunk.x(), chunk.z()));
    }
}
