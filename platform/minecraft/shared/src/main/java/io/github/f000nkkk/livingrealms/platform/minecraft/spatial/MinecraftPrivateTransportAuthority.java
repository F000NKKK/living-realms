package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.TransportStockIdentity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

/**
 * Trusted vanilla/Fabric baseline only, in an unpublished integrated world.
 * Consent is explicit, independently saved and order-specific. Coordinates
 * alone never authorize a replacement barrel. No forced loads or retained
 * native container references, and no reconstruction from an order checkpoint.
 */
public final class MinecraftPrivateTransportAuthority implements MinecraftTransportAuthority {
    static final int CAPACITY = 256;
    private MinecraftTransportConsents consents;
    private MinecraftServer active;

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

    void open(MinecraftServer server) {
        clear();
        active = server;
        consents = MinecraftTransportConsents.open(server).orElse(null);
    }

    boolean approve(ServerPlayer owner, SettlementRegistry.Settlement settlement, CitizenTransportOrders.Order order) {
        var level = owner.level();
        var server = level.getServer();
        if (server != active || consents == null || !privateWorld(server) || server.getPlayerList().getPlayers().size() != 1
                || server.getPlayerList().getPlayer(owner.getUUID()) != owner
                || !server.isSingleplayerOwner(new NameAndId(owner.getGameProfile()))
                || owner.isSpectator() || !owner.mayBuild() || !settlement.founder().equals(owner.getUUID())
                || !settlement.id().equals(order.settlement()) || !settlement.dimension().equals(order.dimension())
                || !order.dimension().toString().equals(level.dimension().identifier().toString())
                || !consents.canAdd(order.id())) return false;
        var territory = settlement.territory();
        var source = MinecraftTransportPreflight.barrel(level, territory, order.source(),
                point -> level.mayInteract(owner, block(point)));
        var destination = MinecraftTransportPreflight.barrel(level, territory, order.destination(),
                point -> level.mayInteract(owner, block(point)));
        if (source == null || destination == null || source == destination) return false;
        var from = TransportStockIdentity.bind(source).orElse(null);
        var to = TransportStockIdentity.bind(destination).orElse(null);
        if (from == null || to == null || from.equals(to)) return false;
        return consents.add(new MinecraftTransportConsents.Consent(order, owner.getUUID(), territory, from, to));
    }

    @Override public Optional<Grant> authorize(MinecraftServer server, CitizenTransportOrders.Order order,
            SettlementRegistry.Settlement settlement) {
        if (server != active || consents == null || !privateWorld(server)) return Optional.empty();
        var grant = consents.get(order.id());
        if (grant == null || !grant.matches(order, settlement.founder(), settlement.territory())
                || !settlement.id().equals(order.settlement())) return Optional.empty();
        ServerLevel level = null;
        for (var candidate : server.getAllLevels()) {
            if (order.dimension().toString().equals(candidate.dimension().identifier().toString())) {
                level = candidate;
                break;
            }
        }
        if (level == null || !live(server, level, grant)) return Optional.empty();
        var grantedLevel = level;
        return Optional.of(new Grant(order, grant.founder(), level, () -> live(server, grantedLevel, grant),
                point -> cellAllowed(grantedLevel, grant.territory(), point)));
    }

    private boolean live(MinecraftServer server, ServerLevel level, MinecraftTransportConsents.Consent grant) {
        if (server != active || consents == null || !privateWorld(server) || level.getServer() != server
                || consents.get(grant.order().id()) != grant) return false;
        if (server.getPlayerList().getPlayers().stream()
                .anyMatch(player -> !player.getUUID().equals(grant.founder())
                        || player.isSpectator() || !player.mayBuild())) return false;
        var source = MinecraftTransportPreflight.barrel(level, grant.territory(), grant.order().source(),
                point -> cellAllowed(level, grant.territory(), point));
        var destination = MinecraftTransportPreflight.barrel(level, grant.territory(), grant.order().destination(),
                point -> cellAllowed(level, grant.territory(), point));
        return source != null && destination != null && source != destination
                && grant.sourceIdentity().equals(TransportStockIdentity.observe(source).orElse(null))
                && grant.destinationIdentity().equals(TransportStockIdentity.observe(destination).orElse(null));
    }

    private static boolean cellAllowed(ServerLevel level, Cuboid territory, BlockPoint point) {
        return territory.contains(point) && point.y() >= level.getMinY()
                && (long) point.y() < (long) level.getMinY() + level.getHeight()
                && level.getWorldBorder().isWithinBounds(block(point));
    }

    private static BlockPos block(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }

    void revoke(UUID order) { if (consents != null) consents.remove(order); }

    /** Do not revoke on chunk unload: authorization requires the exact identity again on load. */
    void maintain(CitizenTransportOrders orders, int budget) {
        if (consents != null && active != null) {
            consents.prune(budget, grant -> privateWorld(active)
                    && orders.current(grant.order().id()).filter(ticket -> ticket.order().equals(grant.order())).isPresent());
        }
    }

    /** Release runtime pointers only, not saved consent. */
    void clear() {
        active = null;
        consents = null;
    }
}
