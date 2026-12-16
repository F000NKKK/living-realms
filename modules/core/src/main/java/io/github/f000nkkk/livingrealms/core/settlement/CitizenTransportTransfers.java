package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Owner-confined bounded handoff from an arrived route to a sealed transfer,
 * then to a new carrying route. No filesystem waits or native world access here.
 * The host owns authentication and the one-use native publication handle. */
public final class CitizenTransportTransfers implements AutoCloseable {
    private static final int CAPACITY = CitizenMotionReservations.CAPACITY;

    public interface Host {
        /** False means no publication was accepted. */
        boolean prepare();
        /** Empty means waiting; a terminal result consumes the accepted publication. */
        Optional<CitizenTransportOrders.NativeOutcome> finish();
        /** Retry registration of this exact carrying ticket without replaying pickup. */
        boolean resume(CitizenTransportOrders.Ticket carrying);
        /** Abandon any still-held publication without applying it. */
        void abandon();
        void requestSave();
        void failed(RuntimeException failure);
    }

    private static final class Active {
        final CitizenTransportOrders.Ticket ticket;
        final Host host;
        CitizenTransportOrders.Ticket carrying;
        Active(CitizenTransportOrders.Ticket ticket, Host host) {
            this.ticket = ticket;
            this.host = host;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final CitizenTransportOrders orders;
    private final LinkedHashMap<UUID, Active> active = new LinkedHashMap<>();
    private boolean closed;

    public CitizenTransportTransfers(CitizenTransportOrders orders) {
        this.orders = requireNonNull(orders);
    }

    public boolean begin(CitizenTransportOrders.Ticket ticket, Host host) {
        checkOwner();
        requireNonNull(host);
        if (closed || active.size() >= CAPACITY || !orders.transferReady(ticket)
                || active.containsKey(ticket.worker())) return false;
        var entry = new Active(ticket, host);
        try {
            boolean accepted = host.prepare();
            boolean current = orders.current(ticket.order().id()).orElse(null) == ticket;
            boolean ready = orders.transferReady(ticket);
            if (!accepted && current && ready) return false;
            if (!accepted || !current || ready) {
                abandon(entry);
                save(entry);
                return false;
            }
            active.put(ticket.worker(), entry);
            save(entry);
            return true;
        } catch (RuntimeException failure) {
            // Preparation can accept a publication before throwing. Its abandonment
            // may change persistent custody even though no lane entry was admitted.
            abandon(entry);
            save(entry);
            report(entry, failure);
            return false;
        }
    }

    public boolean owns(UUID worker) {
        checkOwner();
        return active.containsKey(worker);
    }

    /** At most limit distinct resident handles per tick; waiting I/O cannot block others. */
    public void tick(int limit) {
        checkOwner();
        if (limit < 0) throw new IllegalArgumentException("Negative transfer budget");
        int remaining = Math.min(limit, active.size());
        while (!closed && remaining-- > 0) {
            var row = active.pollFirstEntry();
            if (row == null) break;
            var entry = row.getValue();
            if (advance(entry)) active.put(row.getKey(), entry);
        }
    }

    private boolean advance(Active entry) {
        var original = entry.ticket;
        var current = orders.current(original.order().id()).orElse(null);
        if (entry.carrying != null) {
            if (current != entry.carrying) return false;
            try {
                return !entry.host.resume(entry.carrying);
            } catch (RuntimeException failure) {
                report(entry, failure);
                return true;
            }
        }
        if (current != original) {
            abandon(entry);
            save(entry);
            return false;
        }
        if (orders.transferReady(original)) {
            // An accepted publication disappeared without a terminal receipt.
            orders.uncertain(original);
            abandon(entry);
            save(entry);
            return false;
        }
        try {
            var outcome = entry.host.finish();
            current = orders.current(original.order().id()).orElse(null);
            if (outcome.isEmpty()) {
                // WAITING is meaningful only while the original publication is held.
                if (current == original && !orders.transferReady(original)) return true;
                abandon(entry);
                if (current == original) orders.uncertain(original);
                save(entry);
                return false;
            }
            if (outcome.orElseThrow() == CitizenTransportOrders.NativeOutcome.APPLIED
                    && original.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                    && current != null && current.phase() == CitizenTransportOrders.Phase.CARRYING
                    && current.order().equals(original.order()) && current.worker().equals(original.worker())) {
                entry.carrying = current;
                save(entry);
                return true;
            }
            // Native sealed transfers must not finish as a retryable same-phase ticket.
            if (current == original) {
                abandon(entry);
                orders.uncertain(original);
            }
            save(entry);
            return false;
        } catch (RuntimeException failure) {
            abandon(entry);
            orders.uncertain(original);
            save(entry);
            report(entry, failure);
            return false;
        }
    }

    private static void abandon(Active entry) {
        try { entry.host.abandon(); }
        catch (RuntimeException failure) { report(entry, failure); }
    }

    private static void save(Active entry) {
        try { entry.host.requestSave(); }
        catch (RuntimeException failure) { report(entry, failure); }
    }

    private static void report(Active entry, RuntimeException failure) {
        try { entry.host.failed(failure); }
        catch (RuntimeException ignored) { /* independent residents must still progress */ }
    }

    @Override public void close() {
        checkOwner();
        closed = true;
        for (var entry : active.values()) {
            abandon(entry);
            if (entry.carrying == null) orders.uncertain(entry.ticket);
        }
        active.clear();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Transport transfers belong to another thread");
    }
}
