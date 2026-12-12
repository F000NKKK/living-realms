package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import java.util.SequencedMap;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.util.thread.PriorityConsecutiveExecutor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exact 26.3 native chunk serialization lane, shared by every loader. */
@Mixin(IOWorker.class)
public interface StorageIoWorkerAccess {
    @Accessor("consecutiveExecutor")
    PriorityConsecutiveExecutor livingRealms$storageLane();

    @Accessor("shutdownRequested")
    AtomicBoolean livingRealms$storageClosing();

    @Accessor("pendingWrites")
    SequencedMap<ChunkPos, ?> livingRealms$storageWrites();

    @Accessor("storage")
    RegionFileStorage livingRealms$regionStorage();
}
