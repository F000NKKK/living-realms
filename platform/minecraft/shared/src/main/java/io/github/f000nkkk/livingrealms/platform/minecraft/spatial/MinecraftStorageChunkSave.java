package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.minecraft.mixin.StorageChunkSaveInvoker;
import net.minecraft.server.level.ServerLevel;

final class MinecraftStorageChunkSave {
    private MinecraftStorageChunkSave() {}

    static List<ShelterPlacementSaveCoverage.Chunk> chunks(ShelterStorageTransferJournal.Selection current) {
        var move = current.move();
        // Queue destination before source. This is not a transaction; the journal
        // is still required even if every native save request is accepted.
        return Stream.of(move.target().footprint().min(), move.target().footprint().max(),
                        move.source().footprint().min(), move.source().footprint().max())
                .map(point -> ShelterPlacementSaveCoverage.chunkAt(current.dimension(), point))
                .distinct().toList();
    }

    /** Resolve at most four existing chunks on the owner thread; never add tickets or load a chunk. */
    static BooleanSupplier prepare(ServerLevel level, ShelterStorageTransferJournal.Selection selection) {
        return prepare(level, selection.dimension(), chunks(selection));
    }

    /** Queue the live target before checking its archived emptiness. This
     * resolves one loaded chunk only; it neither claims nor places a block. */
    static boolean queueScaffoldObservation(ServerLevel level, NamespacedId expected, BlockPoint target) {
        var save = prepare(level, expected, List.of(ShelterPlacementSaveCoverage.chunkAt(expected, target)));
        return save != null && save.getAsBoolean();
    }

    /** Snapshot only exact loaded terrain chunks, for the matching native save lane. */
    static BooleanSupplier prepare(ServerLevel level, NamespacedId expected,
            List<ShelterPlacementSaveCoverage.Chunk> exact) {
        if (!level.getServer().isSameThread() || exact.isEmpty() || exact.size() > 4
                || exact.stream().anyMatch(chunk -> !chunk.dimension().equals(expected))) return null;
        var dimension = level.dimension().identifier();
        if (!expected.namespace().equals(dimension.getNamespace())
                || !expected.path().equals(dimension.getPath())) return null;
        var source = level.getChunkSource();
        if (!(source.chunkMap instanceof StorageChunkSaveInvoker save)) return null;
        return prepare(exact, at -> source.getChunkNow(at.x(), at.z()), chunk -> {
            // The other half of a double chest may be unchanged but is part of the proof.
            chunk.markUnsaved();
            boolean queued = false;
            try {
                queued = save.livingRealms$queueStorageChunk(chunk);
                return queued;
            } finally {
                if (!queued) chunk.markUnsaved(); // Leave vanilla's next save eligible.
            }
        });
    }

    static <C> BooleanSupplier prepare(ShelterStorageTransferJournal.Selection selection,
            Function<ShelterPlacementSaveCoverage.Chunk, C> loaded, Predicate<C> queue) {
        return prepare(chunks(selection), loaded, queue);
    }

    private static <C> BooleanSupplier prepare(List<ShelterPlacementSaveCoverage.Chunk> exact,
            Function<ShelterPlacementSaveCoverage.Chunk, C> loaded, Predicate<C> queue) {
        var resolved = new ArrayList<C>(exact.size());
        for (var at : exact) {
            C chunk = loaded.apply(at);
            if (chunk == null) return null;
            resolved.add(chunk);
        }
        // apply and queue are synchronous on the same tick, but revalidate in
        // case native inventory hooks changed an endpoint before snapshotting.
        return () -> {
            for (int i = 0; i < exact.size(); i++) {
                if (loaded.apply(exact.get(i)) != resolved.get(i)) return false;
            }
            return resolved.stream().allMatch(queue);
        };
    }
}
