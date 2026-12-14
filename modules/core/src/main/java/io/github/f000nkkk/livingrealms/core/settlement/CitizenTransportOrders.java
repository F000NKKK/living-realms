package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/**
 * Bounded, per-world transfer order domain with short synchronized metadata operations. No world access, native
 * inventory mutation or persistence. The host must authenticate endpoints,
 * worker, physical arrival and current inventory before confirming any effect.
 * One domain must be shared by all competing transfer orders.
 */
public final class CitizenTransportOrders {
    public static final ScopedWorkQuota.Limits DEFAULT_LIMITS = new ScopedWorkQuota.Limits(32768, 4096, 256, 1);

    public enum Priority { URGENT, NORMAL, LOW }
    public enum Phase { QUEUED, TO_SOURCE, CARRYING, RECOVERY, UNCERTAIN }

    public record Order(UUID id, UUID kingdom, UUID settlement, NamespacedId dimension, BlockPoint source,
            BlockPoint destination, NamespacedId resource, int units, Priority priority) {
        public Order {
            requireNonNull(id);
            requireNonNull(kingdom);
            requireNonNull(settlement);
            requireNonNull(dimension);
            requireNonNull(source);
            requireNonNull(destination);
            requireNonNull(resource);
            requireNonNull(priority);
            if (source.equals(destination) || units < 1)
                throw new IllegalArgumentException("Invalid transport order");
        }
    }

    /** Identity is a capability for this domain and phase only, not native authority. */
    public record Ticket(Order order, UUID worker, Phase phase) {}

    private record Endpoint(NamespacedId dimension, BlockPoint point) {}
    private final LinkedHashMap<UUID, Ticket> entries = new LinkedHashMap<>();
    private final Map<UUID, ScopedWorkQuota.Lease> leases = new HashMap<>();
    private final Map<ScopedWorkQuota.Scope, LinkedHashSet<UUID>> scopes = new HashMap<>();
    private final Map<Endpoint, UUID> endpoints = new HashMap<>();
    private final Map<UUID, UUID> workers = new HashMap<>();
    private final ScopedWorkQuota quota;

    public CitizenTransportOrders() { this(DEFAULT_LIMITS); }

    public CitizenTransportOrders(ScopedWorkQuota.Limits limits) {
        quota = new ScopedWorkQuota(limits);
    }

    private static ScopedWorkQuota.Scope scope(Order order) {
        return new ScopedWorkQuota.Scope(order.kingdom(), order.settlement());
    }

    private static Endpoint endpoint(Order order, BlockPoint point) {
        return new Endpoint(order.dimension(), point);
    }

    public synchronized boolean submit(Order order) {
        requireNonNull(order);
        if (entries.containsKey(order.id())) return false;
        var lease = quota.acquire(scope(order));
        if (lease.isEmpty()) return false;
        leases.put(order.id(), lease.orElseThrow());
        entries.put(order.id(), new Ticket(order, null, Phase.QUEUED));
        scopes.computeIfAbsent(scope(order), ignored -> new LinkedHashSet<>()).add(order.id());
        return true;
    }

    /** Priority then insertion order; a blocked order need not prevent later candidates. */
    public synchronized List<Order> pending() {
        var result = new ArrayList<Order>();
        for (var entry : entries.values()) {
            if (entry.phase() == Phase.QUEUED) result.add(entry.order());
        }
        result.sort(Comparator.comparing(Order::priority));
        return List.copyOf(result);
    }

    /** Indexed local queue; independent settlements need not traverse the whole world. */
    public synchronized List<Order> pending(ScopedWorkQuota.Scope scope) {
        var ids = scopes.get(requireNonNull(scope));
        if (ids == null) return List.of();
        var result = new ArrayList<Order>();
        for (var id : ids) {
            var entry = entries.get(id);
            if (entry.phase() == Phase.QUEUED) result.add(entry.order());
        }
        result.sort(Comparator.comparing(Order::priority));
        return List.copyOf(result);
    }

    public synchronized Optional<Ticket> current(UUID id) {
        return Optional.ofNullable(entries.get(id));
    }

    /** Physical exclusion is shared across every kingdom and settlement in this world. */
    private boolean conflicts(Order order, UUID worker) {
        return workers.containsKey(worker) || endpoints.containsKey(endpoint(order, order.source()))
                || endpoints.containsKey(endpoint(order, order.destination()));
    }

    private void releaseAssignment(Ticket ticket) {
        var order = ticket.order();
        workers.remove(ticket.worker());
        endpoints.remove(endpoint(order, order.source()));
        endpoints.remove(endpoint(order, order.destination()));
        leases.get(order.id()).unbindResident();
    }

    private void retire(Ticket ticket) {
        var order = ticket.order();
        entries.remove(order.id());
        var key = scope(order);
        var ids = scopes.get(key);
        ids.remove(order.id());
        if (ids.isEmpty()) scopes.remove(key);
        leases.remove(order.id()).close();
    }

    /** Fresh exact-resource stock, destination and resident capacity from the host; not a native inventory lock. */
    public synchronized Optional<Ticket> assign(UUID id, UUID worker, int available, int room, int carrierRoom) {
        requireNonNull(worker);
        var entry = entries.get(id);
        if (entry == null || entry.phase() != Phase.QUEUED
                || available < entry.order().units() || room < entry.order().units()
                || carrierRoom < entry.order().units()
                || conflicts(entry.order(), worker) || !leases.get(id).bindResident(worker)) return Optional.empty();
        var order = entry.order();
        workers.put(worker, id);
        endpoints.put(endpoint(order, order.source()), id);
        endpoints.put(endpoint(order, order.destination()), id);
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

    /** Report only a fully confirmed physical withdrawal into the assigned resident inventory. */
    public synchronized Optional<Ticket> pickedUp(Ticket expected, int confirmedUnits) {
        if (!held(expected, Phase.TO_SOURCE) || confirmedUnits != expected.order().units())
            return Optional.empty();
        return Optional.of(replace(expected, expected.worker(), Phase.CARRYING));
    }

    /** A delivery or recovery may retire only after the entire real cargo is deposited. */
    public synchronized boolean deposited(Ticket expected, int confirmedUnits) {
        if (!(held(expected, Phase.CARRYING) || held(expected, Phase.RECOVERY))
                || confirmedUnits != expected.order().units()) return false;
        releaseAssignment(expected);
        retire(expected);
        return true;
    }

    /** Before pickup the host must prove no effect. After pickup retain worker and endpoints. */
    public synchronized boolean interrupt(Ticket expected) {
        if (held(expected, Phase.TO_SOURCE)) {
            releaseAssignment(expected);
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
    public synchronized boolean uncertain(Ticket expected) {
        if (!(held(expected, Phase.TO_SOURCE) || held(expected, Phase.CARRYING)
                || held(expected, Phase.RECOVERY))) return false;
        replace(expected, expected.worker(), Phase.UNCERTAIN);
        return true;
    }

    public synchronized boolean cancelQueued(Ticket expected) {
        if (!held(expected, Phase.QUEUED)) return false;
        retire(expected);
        return true;
    }
}
