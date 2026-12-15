package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import static java.util.Objects.requireNonNull;

/** Independent owner consent. No implicit grant from a restored order or physical stock stamp. */
final class MinecraftTransportConsents extends SavedData {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "transport_consents");
    private static final Codec<BlockPoint> POINT = BlockPos.CODEC.xmap(
            p -> new BlockPoint(p.getX(), p.getY(), p.getZ()), p -> new BlockPos(p.x(), p.y(), p.z()));
    private record Bounds(BlockPoint min, BlockPoint max) {}
    private static final Codec<Bounds> BOUNDS = RecordCodecBuilder.create(instance -> instance.group(
            POINT.fieldOf("min").forGetter(Bounds::min), POINT.fieldOf("max").forGetter(Bounds::max)
    ).apply(instance, Bounds::new));
    private static final Codec<Cuboid> TERRITORY = BOUNDS.comapFlatMap(bounds -> {
        try {
            return DataResult.success(new Cuboid(bounds.min(), bounds.max()));
        } catch (IllegalArgumentException invalid) {
            return DataResult.error(() -> "Invalid consent territory");
        }
    }, bounds -> new Bounds(bounds.min(), bounds.max()));

    record Consent(CitizenTransportOrders.Order order, UUID founder, Cuboid territory,
            UUID sourceIdentity, UUID destinationIdentity) {
        Consent {
            requireNonNull(order);
            requireNonNull(founder);
            requireNonNull(territory);
            requireNonNull(sourceIdentity);
            requireNonNull(destinationIdentity);
        }

        boolean valid() {
            return !sourceIdentity.equals(destinationIdentity) && territory.contains(order.source())
                    && territory.contains(order.destination());
        }

        boolean matches(CitizenTransportOrders.Order expected, UUID owner, Cuboid bounds) {
            return order.equals(expected) && founder.equals(owner) && territory.equals(bounds);
        }
    }

    private static final Codec<Consent> CONSENT = RecordCodecBuilder.create(instance -> instance.group(
            MinecraftTransportArchive.ORDER_CODEC.fieldOf("order").forGetter(Consent::order),
            UUIDUtil.CODEC.fieldOf("founder").forGetter(Consent::founder),
            TERRITORY.fieldOf("territory").forGetter(Consent::territory),
            UUIDUtil.CODEC.fieldOf("source_identity").forGetter(Consent::sourceIdentity),
            UUIDUtil.CODEC.fieldOf("destination_identity").forGetter(Consent::destinationIdentity)
    ).apply(instance, Consent::new));

    static final Codec<MinecraftTransportConsents> CODEC = CONSENT
            .listOf(0, MinecraftPrivateTransportAuthority.CAPACITY).fieldOf("consents").codec()
            .comapFlatMap(MinecraftTransportConsents::decode, value -> new ArrayList<>(value.grants.values()));
    private static final SavedDataType<MinecraftTransportConsents> TYPE = new SavedDataType<>(
            ID, MinecraftTransportConsents::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final LinkedHashMap<UUID, Consent> grants = new LinkedHashMap<>();

    private static DataResult<MinecraftTransportConsents> decode(List<Consent> rows) {
        var result = new MinecraftTransportConsents();
        for (var row : rows) {
            if (!row.valid() || result.grants.putIfAbsent(row.order().id(), row) != null)
                return DataResult.error(() -> "Invalid or duplicate transport consent");
        }
        return DataResult.success(result);
    }

    static Optional<MinecraftTransportConsents> open(MinecraftServer server) {
        var storage = server.getDataStorage();
        var saved = storage.get(TYPE);
        if (saved != null) return Optional.of(saved);
        var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
        // Missing data is an empty grant set. Corrupt existing data must never be replaced.
        return Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                ? Optional.of(storage.computeIfAbsent(TYPE)) : Optional.empty();
    }

    boolean canAdd(UUID id) {
        return grants.size() < MinecraftPrivateTransportAuthority.CAPACITY && !grants.containsKey(id);
    }

    Consent get(UUID order) { return grants.get(order); }

    boolean add(Consent row) {
        if (!row.valid() || !canAdd(row.order().id())) return false;
        grants.put(row.order().id(), row);
        setDirty();
        return true;
    }

    void remove(UUID id) {
        if (grants.remove(id) != null) setDirty();
    }

    void prune(int budget, Predicate<Consent> keep) {
        int remaining = Math.min(Math.max(0, budget), grants.size());
        while (remaining-- > 0) {
            var entry = grants.pollFirstEntry();
            if (entry == null) break;
            boolean retained = false;
            try {
                retained = keep.test(entry.getValue());
                if (!retained) setDirty();
            } catch (RuntimeException failure) {
                retained = true; // A transient observation is not revocation authority.
                throw failure;
            } finally {
                if (retained) grants.put(entry.getKey(), entry.getValue());
            }
        }
    }
}
