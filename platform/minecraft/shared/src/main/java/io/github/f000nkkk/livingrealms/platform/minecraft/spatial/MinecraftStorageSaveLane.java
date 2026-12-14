package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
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
        return verifyChunks(worker, current.dimension(), MinecraftStorageChunkSave.chunks(current),
                region -> MinecraftSavedShelterObservation.forceStoragePhysicalSave(
                        region, version, current.dimension(), journal, current, identity, registries, host));
    }

    /** Only the destination terrain lane may produce transport stock persistence evidence. */
    static CompletableFuture<Option<MinecraftSavedShelterObservation.TransportStockPhysicalEvidence>> verifyTransportStock(
            IOWorker worker, Path journal,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected,
            int version, HolderLookup.Provider registries, DirectorySync host) {
        if (selected.transfer() != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT) {
            return CompletableFuture.completedFuture(none());
        }
        var dimension = selected.order().dimension();
        var chunk = ShelterPlacementSaveCoverage.chunkAt(dimension, selected.order().destination());
        return verifyChunks(worker, dimension, List.of(chunk),
                region -> MinecraftSavedShelterObservation.forceTransportStock(
                        region, version, dimension, journal, selected, registries, host));
    }

    @FunctionalInterface
    interface SavedRead<T> {
        Option<T> read(Path region) throws IOException;
    }

    /** Run against an exact, small set of chunks; never load terrain or use a foreign worker. */
    static <T> CompletableFuture<Option<T>> verifyChunks(IOWorker worker, NamespacedId expected,
            List<ShelterPlacementSaveCoverage.Chunk> chunks, SavedRead<T> read) {
        var exact = List.copyOf(chunks);
        if (exact.isEmpty() || exact.size() > 4 || exact.stream().anyMatch(chunk -> !chunk.dimension().equals(expected))
                || !(worker instanceof StorageIoWorkerAccess access) || access.livingRealms$storageClosing().get()) {
            return CompletableFuture.completedFuture(none());
        }
        var storage = access.livingRealms$regionStorage();
        var info = storage.info();
        var actual = info.dimension().identifier();
        if (!TERRAIN.equals(info.type()) || !expected.namespace().equals(actual.getNamespace())
                || !expected.path().equals(actual.getPath())
                || !((Object) storage instanceof StorageRegionDirectoryAccess address)) {
            return CompletableFuture.completedFuture(none());
        }
        Path region = address.livingRealms$regionDirectory();
        var result = new CompletableFuture<Option<T>>();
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
                access.livingRealms$storageLane().<Option<T>>scheduleWithResult(
                        FOREGROUND, scheduled -> {
                    if (!claimed.compareAndSet(false, true) || access.livingRealms$storageClosing().get()
                            || pending(access, exact)) {
                        scheduled.complete(none());
                        return;
                    }
                    try {
                        scheduled.complete(read.read(region));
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

    private static boolean pending(StorageIoWorkerAccess access, List<ShelterPlacementSaveCoverage.Chunk> chunks) {
        return chunks.stream()
                .anyMatch(chunk -> access.livingRealms$storageWrites().containsKey(new ChunkPos(chunk.x(), chunk.z())));
    }
}
