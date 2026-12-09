package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.Level;

/**
 * Native projection of a logical citizen, not a population admission owner.
 * Until lifecycle integration, this type has no spawn path and no autonomous AI.
 */
public final class CitizenEntity extends PathfinderMob {

    public CitizenEntity(EntityType<? extends CitizenEntity> type, Level level) {
        super(type, level);
        setNoAi(true);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes();
    }
}
