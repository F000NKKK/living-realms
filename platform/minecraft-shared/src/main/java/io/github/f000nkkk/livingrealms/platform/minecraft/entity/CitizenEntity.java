package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.level.Level;

import static java.util.Objects.requireNonNull;

/**
 * Native projection of a logical citizen, not a population admission owner.
 * Stationary and transient; logical settlement identity is bound once by the server adapter.
 */
public final class CitizenEntity extends PathfinderMob {

    private UUID projectionSettlement;

    public CitizenEntity(EntityType<? extends CitizenEntity> type, Level level) {
        super(type, level);
        setNoAi(true);
        setPersistenceRequired();
    }

    /** Server-only transient ownership, never read from client data or native entity saves. */
    public void bindProjection(UUID settlement) {
        requireNonNull(settlement);
        if (projectionSettlement != null) {
            throw new IllegalStateException("Citizen projection already bound");
        }
        projectionSettlement = settlement;
    }

    public boolean belongsToProjection(UUID settlement) {
        return requireNonNull(settlement).equals(projectionSettlement);
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes();
    }
}
