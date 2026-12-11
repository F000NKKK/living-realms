package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe;
import net.minecraft.core.BlockPos;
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
    private static final EntityDataAccessor<Long> REHEARSAL = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> REHEARSAL_ORIGIN = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final int REHEARSAL_HEIGHT_SCALE = 1024;
    private static final int REHEARSAL_HEIGHT_BITS = 11;
    private static final int REHEARSAL_DIRECTION_SHIFT = 32 + REHEARSAL_HEIGHT_BITS;

    private static final int TERRAIN_SOURCE_SHIFT = REHEARSAL_DIRECTION_SHIFT + 2;
    private static final long TERRAIN_VISUAL = (long) CitizenPosition.REST_UNITS_PER_BLOCK << TERRAIN_SOURCE_SHIFT;
    private static final int VISUAL_SETTLE_TICKS = 3;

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
        builder.define(REHEARSAL, 0L);
        builder.define(REHEARSAL_ORIGIN, 0L);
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

    /** Transient render-only rehearsal of a previously checked step from an integer rest height. */
    public boolean showStepRehearsal(BlockPos source, int dx, int dz, double rise) {
        return publishStepPose(source, dx, dz, rise, 0);
    }

    /** Publish the visual reference frame of a motion after its corridor is reserved. */
    public void beginStepVisual(CitizenStepMotion motion) {
        if (!motion.terrain()) {
            entityData.set(REHEARSAL, 0L);
            return;
        }
        var from = motion.startRest();
        var to = motion.endRest();
        var cell = from.point();
        var source = new BlockPos(cell.x(), cell.y(), cell.z());
        long metadata = TERRAIN_VISUAL | ((long) from.offset() << TERRAIN_SOURCE_SHIFT);
        publishStepPose(source, to.point().x() - cell.x(), to.point().z() - cell.z(),
                to.feet().y() - from.feet().y(), metadata);
    }

    /** Stop the interrupted terrain animation without removing its entity. */
    public void stopStepVisual() {
        entityData.set(REHEARSAL, 0L);
    }

    private boolean publishStepPose(BlockPos source, int dx, int dz, double rise, long metadata) {
        double units = rise * REHEARSAL_HEIGHT_SCALE;
        if (projectionSettlement == null || Math.abs(dx) + Math.abs(dz) != 1
                || !(Math.abs(rise) <= 0.5) || units != Math.rint(units)) return false;
        int direction = dz != 0 ? (dz > 0 ? 0 : 2) : (dx < 0 ? 1 : 3);
        long height = (long) units + REHEARSAL_HEIGHT_SCALE / 2;
        long start = Integer.toUnsignedLong((int) level().getGameTime());
        entityData.set(REHEARSAL_ORIGIN, source.asLong());
        entityData.set(REHEARSAL, Long.MIN_VALUE | start | (height << 32)
                | ((long) direction << REHEARSAL_DIRECTION_SHIFT) | metadata);
        return true;
    }

    public record StepRehearsal(float yaw, double rise, int age) {}

    public StepRehearsal visualStepRehearsal() {
        long packed = entityData.get(REHEARSAL);
        int age = (int) level().getGameTime() - (int) packed;
        if (packed == 0 || (packed & TERRAIN_VISUAL) != 0
                || age < 0 || age >= CitizenAscentRehearsal.VISUAL_REHEARSAL_TICKS) return null;
        var source = BlockPos.of(entityData.get(REHEARSAL_ORIGIN));
        if (getX() != source.getX() + 0.5 || getY() != source.getY() || getZ() != source.getZ() + 0.5) {
            return null;
        }
        return new StepRehearsal(stepDirection(packed) * 90F, stepRise(packed), age);
    }

    public record TerrainVisual(int direction, double rise, int age, double originX, double originY, double originZ) {}

    public TerrainVisual visualTerrainStep() {
        long packed = entityData.get(REHEARSAL);
        int age = (int) level().getGameTime() - (int) packed;
        if ((packed & TERRAIN_VISUAL) == 0 || age < 0 || age >= CitizenStepMotion.TERRAIN_TICKS + VISUAL_SETTLE_TICKS) {
            return null;
        }
        var source = BlockPos.of(entityData.get(REHEARSAL_ORIGIN));
        int offset = (int) ((packed >>> TERRAIN_SOURCE_SHIFT) & (CitizenPosition.REST_UNITS_PER_BLOCK - 1));
        return new TerrainVisual(stepDirection(packed), stepRise(packed), age,
                source.getX() + .5, source.getY() + (double) offset / CitizenPosition.REST_UNITS_PER_BLOCK,
                source.getZ() + .5);
    }

    private static int stepDirection(long packed) {
        return (int) ((packed >>> REHEARSAL_DIRECTION_SHIFT) & 3);
    }

    private static double stepRise(long packed) {
        int height = (int) ((packed >>> 32) & ((1 << REHEARSAL_HEIGHT_BITS) - 1));
        return (double) height / REHEARSAL_HEIGHT_SCALE - 0.5;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes();
    }
}
