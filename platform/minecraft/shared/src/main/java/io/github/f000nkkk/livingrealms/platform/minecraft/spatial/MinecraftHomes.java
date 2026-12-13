package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Small registry of completed starter houses, not a grant of placement or bed ownership. */
final class MinecraftHomes extends SavedData {
    static final int CAPACITY = 32;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "completed_homes");

    record Home(UUID settlement, UUID founder, Identifier dimension, BlockPos marker, BlockPos origin) {
        Cuboid bounds() {
            var p = point(origin);
            return new Cuboid(p, new BlockPoint(Math.addExact(p.x(), StarterShelterBlueprint.SIDE - 1),
                    Math.addExact(p.y(), StarterShelterBlueprint.WALL_HEIGHT + 1),
                    Math.addExact(p.z(), StarterShelterBlueprint.SIDE - 1)));
        }

        Cuboid bedLayer() {
            var b = bounds();
            return new Cuboid(new BlockPoint(b.min().x() + 1, b.min().y() + 1, b.min().z() + 1),
                    new BlockPoint(b.max().x() - 1, b.min().y() + 1, b.max().z() - 1));
        }

        boolean matches(Settlement current, BlockPoint anchor) {
            var b = bounds();
            return settlement.equals(current.id()) && founder.equals(current.founder())
                    && dimension.toString().equals(current.dimension().toString()) && point(marker).equals(anchor)
                    && current.territory().contains(anchor) && current.territory().contains(b.min())
                    && current.territory().contains(b.max());
        }
    }

    private static final Codec<Home> HOME = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Home::settlement),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Home::founder),
            Identifier.CODEC.fieldOf("dimension").forGetter(Home::dimension),
            BlockPos.CODEC.fieldOf("marker").forGetter(Home::marker),
            BlockPos.CODEC.fieldOf("origin").forGetter(Home::origin)
    ).apply(instance, Home::new));

    static final Codec<MinecraftHomes> CODEC = HOME.listOf(0, CAPACITY)
            .fieldOf("homes").codec().comapFlatMap(MinecraftHomes::decode, registry -> List.copyOf(registry.homes));
    private static final SavedDataType<MinecraftHomes> TYPE =
            new SavedDataType<>(ID, MinecraftHomes::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final List<Home> homes = new ArrayList<>();

    private static DataResult<MinecraftHomes> decode(List<Home> saved) {
        var registry = new MinecraftHomes();
        for (var home : saved) {
            try {
                if (home.bounds().contains(point(home.marker())) || registry.overlaps(home)) {
                    return DataResult.error(() -> "Overlapping or invalid completed home");
                }
            } catch (ArithmeticException invalid) {
                return DataResult.error(() -> "Invalid completed home coordinates");
            }
            registry.homes.add(home);
        }
        return DataResult.success(registry);
    }

    static Option<MinecraftHomes> open(MinecraftServer server) {
        var stored = server.getDataStorage().get(TYPE);
        if (stored != null) return some(stored);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS) ? some(new MinecraftHomes()) : none();
    }

    private boolean overlaps(Home home) {
        return homes.stream().anyMatch(other -> other.dimension().equals(home.dimension())
                && other.bounds().intersects(home.bounds()));
    }

    /** Called only by the verified construction completion path. */
    boolean recordCompleted(Settlement settlement, BlockPoint marker, ShelterPlan plan) {
        var home = new Home(settlement.id(), settlement.founder(), Identifier.parse(settlement.dimension().toString()),
                block(marker), block(plan.bounds().min()));
        try {
            if (!home.bounds().equals(plan.bounds()) || !home.matches(settlement, marker)
                    || home.bounds().contains(marker) || homes.size() >= CAPACITY || overlaps(home)) return false;
        } catch (ArithmeticException invalid) {
            return false;
        }
        homes.add(home);
        return true;
    }

    List<Home> current(Settlement settlement, BlockPoint anchor) {
        return homes.stream().filter(home -> home.matches(settlement, anchor)).toList();
    }

    void queueSave(MinecraftServer server) {
        server.getDataStorage().set(TYPE, this);
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    private static BlockPoint point(BlockPos position) {
        return new BlockPoint(position.getX(), position.getY(), position.getZ());
    }
}
