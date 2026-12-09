package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.ChunkPos;

/** Experimental, stationary visual proxy. ECS remains the authoritative identity and position store. */
final class MinecraftCitizenProjection {

    private static final String PROXY_TAG = "livingrealms_citizen_proxy_v1";
    private static final String LABEL = "entity.livingrealms.citizen_proxy";
    private final ServerLevel level;
    private final ServerPlayer player;
    private final MinecraftCitizenSpawnProbe probe;

    enum Outcome { CREATED, PRESENT, DEFERRED }

    MinecraftCitizenProjection(ServerLevel level, ServerPlayer player) {
        this.level = level;
        this.player = player;
        probe = new MinecraftCitizenSpawnProbe(level);
    }

    Outcome ensure(UUID citizen, BlockPoint feet, boolean allowCreate) {
        var existing = level.getEntityInAnyDimension(citizen);
        var position = new BlockPos(feet.x(), feet.y(), feet.z());
        if (existing != null) {
            return existing instanceof Mannequin && existing.getTags().contains(PROXY_TAG)
                    && existing.level() == level && existing.blockPosition().equals(position)
                    ? Outcome.PRESENT : Outcome.DEFERRED;
        }
        if (!allowCreate || !level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(position))
                || !level.getWorldBorder().isWithinBounds(position)
                || !level.mayInteract(player, position) || !level.mayInteract(player, position.above())
                || !level.mayInteract(player, position.below())
                || probe.read(feet) != CitizenSpawnSearch.Observation.CANDIDATE) {
            return Outcome.DEFERRED;
        }
        // Vanilla NBT is used only to set the private immovable property; no client-supplied data.
        var tag = new CompoundTag();
        tag.putBoolean("immovable", true);
        var entity = EntityType.loadEntityRecursive(EntityType.MANNEQUIN, tag, level, EntitySpawnReason.COMMAND,
                loaded -> loaded);
        if (!(entity instanceof Mannequin proxy)) {
            return Outcome.DEFERRED;
        }
        proxy.setUUID(citizen);
        proxy.addTag(PROXY_TAG);
        proxy.setInvulnerable(true);
        proxy.setNoGravity(true);
        proxy.setCustomName(Component.translatable(LABEL));
        proxy.snapTo(feet.x() + 0.5, feet.y(), feet.z() + 0.5, 0.0F, 0.0F);
        if (!level.noCollision(proxy) || !level.getEntities(proxy, proxy.getBoundingBox(), candidate -> true).isEmpty()) {
            return Outcome.DEFERRED;
        }
        return level.addFreshEntity(proxy) ? Outcome.CREATED : Outcome.DEFERRED;
    }
}
