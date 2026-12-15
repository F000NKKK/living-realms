package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/**
 * Trusted vanilla/Fabric baseline only, in an unpublished integrated world.
 * Consent is explicit and order-specific. Coordinates do not authorize a new
 * replacement container. Weak references avoid retaining unloaded chunks.
 * Runtime grants are deliberately not reconstructed from order checkpoints.
 */
public final class MinecraftPrivateTransportAuthority implements MinecraftTransportAuthority {
    static final int CAPACITY = 256;
    private final LinkedHashMap<UUID, Consent> grants = new LinkedHashMap<>();

    private record Consent(CitizenTransportOrders.Order order, UUID founder, ServerLevel level, Cuboid territory,
            WeakReference<BarrelBlockEntity> source, WeakReference<BarrelBlockEntity> destination) {}

    private MinecraftPrivateTransportAuthority() {}

    public static MinecraftTransportAuthority create(boolean trustedBaseline) {
        return trustedBaseline ? new MinecraftPrivateTransportAuthority() : NONE;
    }

    static boolean privateWorld(boolean ownerThread, boolean integrated, boolean dedicated, boolean published) {
        return ownerThread && integrated && !dedicated && !published;
    }

    private static boolean privateWorld(MinecraftServer server) {
        return privateWorld(server.isSameThread(), server.isSingleplayer(), server.isDedicatedServer(), server.isPublished());
    }

    boolean approve(ServerPlayer owner, SettlementRegistry.Settlement settlement, CitizenTransportOrders.Order order) {
        var level = owner.level();
        var server = level.getServer();
        if (!privateWorld(server) || server.getPlayerList().getPlayers().size() != 1
                || server.getPlayerList().getPlayer(owner.getUUID()) != owner
                || !server.isSingleplayerOwner(new NameAndId(owner.getGameProfile()))
                || owner.isSpectator() || !owner.mayBuild() || !settlement.founder().equals(owner.getUUID())
                || !settlement.id().equals(order.settlement()) || !settlement.dimension().equals(order.dimension())
                || !order.dimension().toString().equals(level.dimension().identifier().toString())
                || grants.size() >= CAPACITY || grants.containsKey(order.id())) return false;
        var territory = settlement.territory();
        var source = MinecraftTransportPreflight.barrel(level, territory, order.source(),
                point -> level.mayInteract(owner, block(point)));
        var destination = MinecraftTransportPreflight.barrel(level, territory, order.destination(),
                point -> level.mayInteract(owner, block(point)));
        if (source == null || destination == null || source == destination) return false;
        grants.put(order.id(), new Consent(order, owner.getUUID(), level, territory,
                new WeakReference<>(source), new WeakReference<>(destination)));
        return true;
    }

    @Override public Optional<Grant> authorize(MinecraftServer server, CitizenTransportOrders.Order order,
            SettlementRegistry.Settlement settlement) {
        var grant = grants.get(order.id());
        if (grant == null || !grant.order().equals(order) || !grant.founder().equals(settlement.founder())
                || !grant.territory().equals(settlement.territory()) || !settlement.id().equals(order.settlement())
                || !live(server, grant)) return Optional.empty();
        return Optional.of(new Grant(order, grant.founder(), grant.level(), () -> live(server, grant),
                point -> cellAllowed(grant, point)));
    }

    private boolean live(MinecraftServer server, Consent grant) {
        if (!privateWorld(server) || grant.level().getServer() != server
                || grants.get(grant.order().id()) != grant) return false;
        // An unpublished integrated world cannot have other players. The exact
        // consenting owner need not be nearby, in this dimension, or online.
        if (server.getPlayerList().getPlayers().stream()
                .anyMatch(player -> !player.getUUID().equals(grant.founder())
                        || player.isSpectator() || !player.mayBuild())) return false;
        var source = grant.source().get();
        var destination = grant.destination().get();
        return source != null && destination != null
                && source == MinecraftTransportPreflight.barrel(grant.level(), grant.territory(),
                        grant.order().source(), point -> cellAllowed(grant, point))
                && destination == MinecraftTransportPreflight.barrel(grant.level(), grant.territory(),
                        grant.order().destination(), point -> cellAllowed(grant, point));
    }

    private static boolean cellAllowed(Consent grant, BlockPoint point) {
        var level = grant.level();
        return grant.territory().contains(point) && point.y() >= level.getMinY()
                && (long) point.y() < (long) level.getMinY() + level.getHeight()
                && level.getWorldBorder().isWithinBounds(block(point));
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    void revoke(UUID order) { grants.remove(order); }

    /** Bounded fair pruning of retired orders and permanently invalid world grants. */
    void maintain(CitizenTransportOrders orders, int budget) {
        int remaining = Math.min(budget, grants.size());
        while (remaining-- > 0) {
            var entry = grants.pollFirstEntry();
            if (entry == null) break;
            var grant = entry.getValue();
            if (orders.current(entry.getKey()).filter(ticket -> ticket.order().equals(grant.order())).isPresent()
                    && privateWorld(grant.level().getServer())
                    && grant.source().get() != null && grant.destination().get() != null) {
                grants.put(entry.getKey(), grant);
            }
        }
    }

    void clear() { grants.clear(); }
}
