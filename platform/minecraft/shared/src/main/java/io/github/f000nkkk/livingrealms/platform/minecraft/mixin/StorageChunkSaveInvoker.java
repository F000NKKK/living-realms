package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Use vanilla's owner-thread snapshot and ordinary asynchronous terrain write. */
@Mixin(ChunkMap.class)
public interface StorageChunkSaveInvoker {
    @Invoker("save")
    boolean livingRealms$queueStorageChunk(ChunkAccess chunk);
}
