package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import static java.util.Objects.requireNonNull;

/**
 * Loader integration boundary, not a permission fallback. Implementations must
 * authenticate independent, explicit designations of both exact ordinary stock
 * endpoints and permission to withdraw/deposit the requested resource/count.
 * They must account for native and installed protection integrations without
 * requiring a live player, and revoke current immediately when authority changes.
 * All calls are read-only and on the server owner. A location inside a polity,
 * a construction stock marker, or the private scaffold capability is not enough.
 */
@FunctionalInterface
public interface MinecraftTransportAuthority {
    MinecraftTransportAuthority NONE = (server, order, settlement) -> Optional.empty();

    Optional<Grant> authorize(MinecraftServer server, CitizenTransportOrders.Order order,
            SettlementRegistry.Settlement settlement);

    /** Exact order-bound capability with a live revocation and per-cell policy. */
    record Grant(CitizenTransportOrders.Order order, UUID founder, ServerLevel level,
            BooleanSupplier current, Predicate<BlockPoint> cellAllowed) {
        public Grant {
            requireNonNull(order);
            requireNonNull(founder);
            requireNonNull(level);
            requireNonNull(current);
            requireNonNull(cellAllowed);
        }

        boolean matches(MinecraftServer server, CitizenTransportOrders.Order expected, UUID owner) {
            return level.getServer() == server && order.equals(expected) && founder.equals(owner)
                    && expected.dimension().toString().equals(level.dimension().identifier().toString());
        }
    }
}
