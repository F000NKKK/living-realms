package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/**
 * Bounded, owner-thread-confined transfer order domain. No world access, native
 * inventory mutation or persistence. The host must authenticate endpoints,
 * worker, physical arrival and current inventory before confirming any effect.
 * One domain must be shared by all competing transfer orders.
 */
public final class CitizenTransportOrders {
    public static final int CAPACITY = 32;
    public static final int MAX_UNITS = 64;

    public enum Priority { URGENT, NORMAL, LOW }
    public enum Phase { QUEUED, TO_SOURCE, CARRYING, RECOVERY, UNCERTAIN }

    public record Order(UUID id, UUID settlement, NamespacedId dimension, BlockPoint source,
            BlockPoint destination, NamespacedId resource, int units, Priority priority) {
        public Order {
            requireNonNull(id);
            requireNonNull(settlement);
            requireNonNull(dimension);
            requireNonNull(source);
            requireNonNull(destination);
            requireNonNull(resource);
            requireNonNull(priority);
            if (source.equals(destination) || units < 1 || units > MAX_UNITS)
                throw new IllegalArgumentException("Invalid transport order");
        }
    }

    /** Identity is a capability for this domain and phase only, not native authority. */
    public record Ticket(Order order, UUID worker, Phase phase) {}

    private final LinkedHashMap<UUID, Ticket> entries = new LinkedHashMap<>();

    public boolean submit(Order order) {
        requireNonNull(order);
        if (entries.size() >= CAPACITY || entries.containsKey(order.id())) return false;
        entries.put(order.id(), new Ticket(order, null, Phase.QUEUED));
        return true;
    }

    /** Priority then insertion order; a blocked order need not prevent later candidates. */
    public List<Order> pending() {
        var result = new ArrayList<Order>();
        for (var entry : entries.values()) {
            if (entry.phase() == Phase.QUEUED) result.add(entry.order());
        }
        result.sort(Comparator.comparing(Order::priority));
        return List.copyOf(result);
    }

    public Optional<Ticket> current(UUID id) {
        return Optional.ofNullable(entries.get(id));
    }

    /** Whole-endpoint exclusion is conservative even for unlike resources sharing slots. */
    private boolean conflicts(Order order, UUID worker) {
        for (var entry : entries.values()) {
            if (entry.phase() == Phase.QUEUED) continue;
            if (worker.equals(entry.worker())) return true;
            var other = entry.order();
            if (order.dimension().equals(other.dimension())
                    && (touches(other, order.source()) || touches(other, order.destination()))) return true;
        }
        return false;
    }

    private static boolean touches(Order order, BlockPoint point) {
        return order.source().equals(point) || order.destination().equals(point);
    }

    /** Fresh exact-resource counts from the host; not a native inventory lock. */
    public Optional<Ticket> assign(UUID id, UUID worker, int available, int room) {
        requireNonNull(worker);
        var entry = entries.get(id);
        if (entry == null || entry.phase() != Phase.QUEUED
                || available < entry.order().units() || room < entry.order().units()
                || conflicts(entry.order(), worker)) return Optional.empty();
        return Optional.of(replace(entry, worker, Phase.TO_SOURCE));
    }

    private boolean held(Ticket expected, Phase phase) {
        requireNonNull(expected);
        return entries.get(expected.order().id()) == expected && expected.phase() == phase;
    }

    private Ticket replace(Ticket previous, UUID worker, Phase phase) {
        var next = new Ticket(previous.order(), worker, phase);
        entries.put(previous.order().id(), next);
        return next;
    }

    /** Report only a fully confirmed physical withdrawal into the assigned resident slot. */
    public Optional<Ticket> pickedUp(Ticket expected, int confirmedUnits) {
        if (!held(expected, Phase.TO_SOURCE) || confirmedUnits != expected.order().units())
            return Optional.empty();
        return Optional.of(replace(expected, expected.worker(), Phase.CARRYING));
    }

    /** A delivery or recovery may retire only after the entire real cargo is deposited. */
    public boolean deposited(Ticket expected, int confirmedUnits) {
        if (!(held(expected, Phase.CARRYING) || held(expected, Phase.RECOVERY))
                || confirmedUnits != expected.order().units()) return false;
        entries.remove(expected.order().id());
        return true;
    }

    /** Before pickup the host must prove no effect. After pickup retain worker and endpoints. */
    public boolean interrupt(Ticket expected) {
        if (held(expected, Phase.TO_SOURCE)) {
            replace(expected, null, Phase.QUEUED);
            return true;
        }
        if (held(expected, Phase.CARRYING)) {
            replace(expected, expected.worker(), Phase.RECOVERY);
            return true;
        }
        return false;
    }

    /** Ambiguous native mutation never permits replay, reassignment or automatic release. */
    public boolean uncertain(Ticket expected) {
        if (!(held(expected, Phase.TO_SOURCE) || held(expected, Phase.CARRYING)
                || held(expected, Phase.RECOVERY))) return false;
        replace(expected, expected.worker(), Phase.UNCERTAIN);
        return true;
    }

    public boolean cancelQueued(Ticket expected) {
        if (!held(expected, Phase.QUEUED)) return false;
        entries.remove(expected.order().id());
        return true;
    }
}
