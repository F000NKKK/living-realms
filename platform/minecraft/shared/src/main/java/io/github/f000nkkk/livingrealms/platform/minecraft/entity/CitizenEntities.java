package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

import static java.util.Objects.requireNonNull;

/** Single definition shared by all loaders. Native projections must not be a second save authority. */
public final class CitizenEntities {

    public static final String PATH = "citizen";
    public static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE,
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));
    private static final float WIDTH = 0.6F;
    private static final float HEIGHT = 1.8F;
    private static final int TRACKING_RANGE_CHUNKS = 8;
    private static volatile EntityType<CitizenEntity> type;

    private CitizenEntities() {}

    /** Invoked once by the loader registry, before attribute/renderer callbacks. */
    public static EntityType<CitizenEntity> create() {
        var created = EntityType.Builder.<CitizenEntity>of(CitizenEntity::new, MobCategory.MISC)
                .sized(WIDTH, HEIGHT).clientTrackingRange(TRACKING_RANGE_CHUNKS)
                .noSave().noSummon().noLootTable().build(KEY);
        type = created;
        return created;
    }

    public static EntityType<CitizenEntity> type() {
        return requireNonNull(type, "Citizen entity registry is not initialized");
    }
}
