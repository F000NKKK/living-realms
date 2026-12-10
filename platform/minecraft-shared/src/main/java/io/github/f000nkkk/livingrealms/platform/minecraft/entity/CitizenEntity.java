package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.ai.attributes.Attributes;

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

    private static final EntityDataAccessor<Long> GENOME = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> PROFILE = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> VISUAL_STYLE = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.INT);
    private static final int UNKNOWN_PROFILE = -1;
    private static final int STAGE_BITS = 3;
    private static final CitizenLifeProfile.Sex[] SEXES = CitizenLifeProfile.Sex.values();
    private static final CitizenLifeProfile.Stage[] STAGES = CitizenLifeProfile.Stage.values();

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

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GENOME, 0L);
        builder.define(PROFILE, UNKNOWN_PROFILE);
        builder.define(VISUAL_STYLE, CitizenVisualStyle.NO_STYLE);
    }

    /** Invoked by the authoritative server projection adapter only. */
    public void applyAppearance(CitizenAppearance appearance, CitizenWardrobe.Context wardrobe) {
        requireNonNull(appearance);
        var scale = getAttribute(Attributes.SCALE);
        if (scale != null && scale.getBaseValue() != appearance.scale()) {
            scale.setBaseValue(appearance.scale());
        }
        entityData.set(GENOME, appearance.genome().packed());
        entityData.set(PROFILE, (appearance.sex().ordinal() << STAGE_BITS) | appearance.stage().ordinal());
        entityData.set(VISUAL_STYLE, CitizenVisualStyle.derive(appearance.genome(), getUUID(),
                appearance.sex(), appearance.stage(), wardrobe));
    }

    public boolean hasAppearance() {
        return entityData.get(PROFILE) != UNKNOWN_PROFILE;
    }

    public CitizenGenetics.Genome visualGenome() {
        return new CitizenGenetics.Genome(entityData.get(GENOME));
    }

    /** Call only for a projection with an authoritative appearance. */
    public CitizenLifeProfile.Sex visualSex() {
        return SEXES[entityData.get(PROFILE) >>> STAGE_BITS];
    }

    public CitizenLifeProfile.Stage visualStage() {
        return STAGES[entityData.get(PROFILE) & ((1 << STAGE_BITS) - 1)];
    }

    public int visualStyleKey() {
        return entityData.get(VISUAL_STYLE);
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes();
    }
}
