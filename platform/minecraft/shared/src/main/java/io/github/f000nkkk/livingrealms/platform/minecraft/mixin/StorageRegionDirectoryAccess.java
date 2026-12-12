package io.github.f000nkkk.livingrealms.platform.minecraft.mixin;

import java.nio.file.Path;

import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Use the directory the native terrain worker actually owns, not a caller path. */
@Mixin(RegionFileStorage.class)
public interface StorageRegionDirectoryAccess {
    @Accessor("folder")
    Path livingRealms$regionDirectory();
}
