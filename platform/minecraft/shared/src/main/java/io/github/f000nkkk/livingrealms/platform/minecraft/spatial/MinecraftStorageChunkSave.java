package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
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
        if (!level.getServer().isSameThread()) return null;
        var dimension = level.dimension().identifier();
        if (!selection.dimension().namespace().equals(dimension.getNamespace())
                || !selection.dimension().path().equals(dimension.getPath())) return null;
        var source = level.getChunkSource();
        if (!(source.chunkMap instanceof StorageChunkSaveInvoker save)) return null;
        return prepare(selection, at -> source.getChunkNow(at.x(), at.z()), chunk -> {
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
        var exact = chunks(selection);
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
