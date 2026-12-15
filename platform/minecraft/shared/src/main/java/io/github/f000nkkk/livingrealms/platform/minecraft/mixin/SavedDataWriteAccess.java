package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Owner-thread access to the exact 26.3 native SavedData write chain. */
@Mixin(SavedDataStorage.class)
public interface SavedDataWriteAccess {
    @Accessor("pendingWriteFuture")
    CompletableFuture<?> livingRealms$savedDataTail();

    @Accessor("pendingWriteFuture")
    void livingRealms$setSavedDataTail(CompletableFuture<?> tail);

    @Accessor("dataFolder")
    Path livingRealms$savedDataFolder();

    @Accessor("closed")
    boolean livingRealms$savedDataClosed();
}
