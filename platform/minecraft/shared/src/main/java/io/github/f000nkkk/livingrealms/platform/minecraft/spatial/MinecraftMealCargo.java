package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Durable custody of exact ordinary food types; no visual stack or native entity owns this cargo. */
record MinecraftMealCargo(UUID settlement, UUID carrier, UUID beneficiary, long pickupDay,
        BlockPos source, List<Portion> portions) {
    static final int CAPACITY = 256;
    private static final int FULL = CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN;

    enum Food {
        BREAD, BAKED_POTATO, APPLE, MELON_SLICE, BEETROOT, CARROT, POTATO;

        Item item() {
            return switch (this) {
                case BREAD -> Items.BREAD;
                case BAKED_POTATO -> Items.BAKED_POTATO;
                case APPLE -> Items.APPLE;
                case MELON_SLICE -> Items.MELON_SLICE;
                case BEETROOT -> Items.BEETROOT;
                case CARROT -> Items.CARROT;
                case POTATO -> Items.POTATO;
            };
        }
    }

    record Portion(Food food, int count) {}

    private static final Codec<Food> FOOD = Codec.STRING.comapFlatMap(name -> {
        try {
            return com.mojang.serialization.DataResult.success(Food.valueOf(name));
        } catch (IllegalArgumentException invalid) {
            return com.mojang.serialization.DataResult.error(() -> "Unknown meal cargo food");
        }
    }, Food::name);
    private static final Codec<Portion> PORTION = RecordCodecBuilder.create(instance -> instance.group(
            FOOD.fieldOf("food").forGetter(Portion::food),
            Codec.INT.fieldOf("count").forGetter(Portion::count)
    ).apply(instance, Portion::new));
    static final Codec<MinecraftMealCargo> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(MinecraftMealCargo::settlement),
            UUIDUtil.CODEC.fieldOf("carrier").forGetter(MinecraftMealCargo::carrier),
            UUIDUtil.CODEC.fieldOf("beneficiary").forGetter(MinecraftMealCargo::beneficiary),
            Codec.LONG.fieldOf("pickup_day").forGetter(MinecraftMealCargo::pickupDay),
            BlockPos.CODEC.fieldOf("source").forGetter(MinecraftMealCargo::source),
            PORTION.listOf(1, FULL).fieldOf("portions").forGetter(MinecraftMealCargo::portions)
    ).apply(instance, MinecraftMealCargo::new));

    MinecraftMealCargo {
        portions = List.copyOf(portions);
    }

    boolean valid() {
        if (settlement == null || carrier == null || beneficiary == null || source == null
                || carrier.equals(beneficiary) || pickupDay < 0 || portions.isEmpty() || portions.size() > FULL)
            return false;
        int total = 0;
        var seen = new HashSet<Food>();
        for (var portion : portions) {
            if (portion.food() == null || portion.count() < 1 || portion.count() > FULL
                    || !seen.add(portion.food())) return false;
            total += portion.count();
        }
        return total <= FULL;
    }

    int units() {
        return portions.stream().mapToInt(Portion::count).sum();
    }
}
