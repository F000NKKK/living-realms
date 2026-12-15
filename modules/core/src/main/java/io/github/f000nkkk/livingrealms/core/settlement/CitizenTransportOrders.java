package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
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
    public enum Phase { QUEUED, TO_SOURCE, CARRYING, RECOVERY, UNCERTAIN, DELIVERY_CONFIRMED, RELEASE_CONFIRMED }
    public enum Transfer { PICKUP, DEPOSIT }
    public enum NativeOutcome { APPLIED, NO_EFFECT, UNCERTAIN }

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

    /** Detached persistence row, never an executable phase capability. */
    public record SavedOrder(Order order, UUID worker, Phase phase, Optional<Transfer> uncertainTransfer) {
        public SavedOrder(Order order, UUID worker, Phase phase) {
            this(order, worker, phase, Optional.empty());
        }
        public SavedOrder {
            requireNonNull(order);
            requireNonNull(phase);
            requireNonNull(uncertainTransfer);
            if (uncertainTransfer.isPresent() && phase != Phase.UNCERTAIN)
                throw new IllegalArgumentException("Transfer direction requires quarantine");
            if ((phase == Phase.QUEUED) != (worker == null))
                throw new IllegalArgumentException("Invalid saved transport worker");
        }
    }

    private record Endpoint(NamespacedId dimension, BlockPoint point) {}
    private final LinkedHashMap<UUID, Ticket> entries = new LinkedHashMap<>();
    private final Map<UUID, ScopedWorkQuota.Lease> leases = new HashMap<>();
    private final Map<ScopedWorkQuota.Scope, LinkedHashSet<UUID>> scopes = new HashMap<>();
    private final Map<Endpoint, UUID> endpoints = new HashMap<>();
    private final Map<UUID, UUID> workers = new HashMap<>();
    private final ScopedWorkQuota quota;
    private final ScopedWorkQuota.Limits limits;
    private final Set<UUID> publishing = new HashSet<>();
    private final LinkedHashSet<UUID> releasedOrders = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> reviewOrders = new LinkedHashSet<>();
    // Cold TO_SOURCE rows without any admission/intent/receipt, still holding all claims.
    private final LinkedHashSet<UUID> coldUnstarted = new LinkedHashSet<>();
    private boolean coldJournalReconciled;
    private final LinkedHashMap<UUID, Integer> carryingProbes = new LinkedHashMap<>();
    private final EnumMap<Priority, LinkedHashSet<UUID>> queuedOrders = new EnumMap<>(Priority.class);
    // Weighted round robin: urgent gets more turns, but normal and low never starve.
    private static final List<Priority> DISPATCH_TURNS = List.of(
            Priority.URGENT, Priority.NORMAL, Priority.URGENT, Priority.LOW,
            Priority.URGENT, Priority.NORMAL, Priority.URGENT);
    private int dispatchTurn;
    // One transient cursor per queued order; removed on every exit from QUEUED.
    private final Map<UUID, Long> dispatchProbes = new HashMap<>();
    private final Map<UUID, Transfer> uncertainTransfers = new HashMap<>();
    private long revision;

    public CitizenTransportOrders() { this(DEFAULT_LIMITS); }

    public CitizenTransportOrders(ScopedWorkQuota.Limits limits) {
        this.limits = requireNonNull(limits);
        quota = new ScopedWorkQuota(limits);
        for (var priority : Priority.values()) queuedOrders.put(priority, new LinkedHashSet<>());
    }

    public ScopedWorkQuota.Limits limits() { return limits; }

    /** Owner-independent immutable capture, allocated only after a metadata change. */
    public record Checkpoint(long revision, List<SavedOrder> rows) {}

    public synchronized Optional<Checkpoint> checkpointAfter(long previous) {
        return previous == revision ? Optional.empty() : Optional.of(new Checkpoint(revision, snapshot()));
    }

    /** Selection is retained independently of the journal; unknown direction never grants a guess. */
    public synchronized Optional<CitizenTransportJournal.Selection> recoverySelection(Ticket ticket) {
        if (!held(ticket, Phase.UNCERTAIN)) return Optional.empty();
        return Optional.ofNullable(uncertainTransfers.get(ticket.order().id()))
                .map(transfer -> new CitizenTransportJournal.Selection(ticket.order(), ticket.worker(), transfer));
    }

    /**
     * Resume delivery after the host has just authenticated the exact pickup after-images
     * of both inventories against sealed evidence. This changes metadata only; it cannot
     * withdraw items, release custody, retire an order or authorize a pickup replay.
     * The host must perform observation and confirmation on the same native owner turn.
     */
    public synchronized Optional<Ticket> recoverConfirmedPickup(Ticket expected,
            CitizenTransportJournal.Selection selected) {
        if (selected == null || selected.transfer() != Transfer.PICKUP
                || !recoverySelection(expected).filter(selected::equals).isPresent()) {
            return Optional.empty();
        }
        uncertainTransfers.remove(expected.order().id());
        return Optional.of(replace(expected, expected.worker(), Phase.CARRYING));
    }

    /**
     * Record exact confirmed deposit after-images on the same native owner turn.
     * Hold all claims until a separate durable retirement protocol can prove that
     * stock, resident inventory and order metadata have been saved. This is not
     * retirement, and no new transfer is executable from DELIVERY_CONFIRMED.
     */
    public synchronized Optional<Ticket> recoverConfirmedDeposit(Ticket expected,
            CitizenTransportJournal.Selection selected) {
        if (selected == null || selected.transfer() != Transfer.DEPOSIT
                || !recoverySelection(expected).filter(selected::equals).isPresent()) {
            return Optional.empty();
        }
        uncertainTransfers.remove(expected.order().id());
        return Optional.of(replace(expected, expected.worker(), Phase.DELIVERY_CONFIRMED));
    }

    /**
     * Host has authenticated the exact durable completion and persisted released
     * native cells. Record that fact without freeing the logical worker/endpoints.
     * A separate durable checkpoint and restart-safe journal retirement must follow.
     */
    public synchronized Optional<Ticket> confirmReleasedDeposit(Ticket expected,
            CitizenTransportJournal.Selection selected) {
        if (expected == null || selected == null || selected.transfer() != Transfer.DEPOSIT
                || !held(expected, Phase.DELIVERY_CONFIRMED)
                || !expected.order().equals(selected.order()) || !expected.worker().equals(selected.worker())) {
            return Optional.empty();
        }
        return Optional.of(replace(expected, expected.worker(), Phase.RELEASE_CONFIRMED));
    }

    /**
     * Final metadata retirement. The host must bind the successful cleanup
     * receipt to this world's current ticket and revalidate live custody.
     * No inventory mutation or filesystem access under the domain lock.
     */
    public synchronized boolean retireReleased(Ticket expected, CitizenTransportJournal.CleanupReceipt receipt) {
        if (expected == null || receipt == null || !held(expected, Phase.RELEASE_CONFIRMED)
                || !receipt.released().equals(new SavedOrder(expected.order(), expected.worker(),
                        Phase.RELEASE_CONFIRMED))) return false;
        releaseAssignment(expected);
        retire(expected);
        return true;
    }

    /** Includes quarantined and confirmed-but-not-retired workers. */
    public synchronized boolean ownsWorker(UUID worker) {
        return workers.containsKey(worker);
    }

    /** Stable insertion order. In-flight native effects are never persisted as retryable. */
    public synchronized List<SavedOrder> snapshot() {
        var result = new ArrayList<SavedOrder>(entries.size());
        for (var entry : entries.values()) {
            var phase = publishing.contains(entry.order().id()) ? Phase.UNCERTAIN
                    : coldUnstarted.contains(entry.order().id()) ? Phase.TO_SOURCE : entry.phase();
            result.add(new SavedOrder(entry.order(), entry.worker(), phase,
                    Optional.ofNullable(uncertainTransfers.get(entry.order().id()))));
        }
        return List.copyOf(result);
    }

    /**
     * Cold all-or-nothing reconstruction; only queued rows are immediately executable.
     * Every assigned row is quarantined until the host reconciles physical custody.
     * No inventory mutation, identity authentication or cross-file crash guarantee.
     */
    public static Optional<CitizenTransportOrders> restore(ScopedWorkQuota.Limits limits, List<SavedOrder> saved) {
        return restoreInternal(limits, saved, false);
    }

    /**
     * Only for cold rows returned by a successful complete CitizenTransportRecovery.reconcile
     * scan, before any native publication can run. A remaining TO_SOURCE row without a
     * transfer selection has no matching journal records. Keep it quarantined until the
     * host proves the exact resident's reservation absent or exclusively empty.
     * Plain checkpoint decode never grants this capability.
     */
    public static Optional<CitizenTransportOrders> restoreReconciled(ScopedWorkQuota.Limits limits, List<SavedOrder> saved) {
        return restoreInternal(limits, saved, true);
    }

    private static Optional<CitizenTransportOrders> restoreInternal(ScopedWorkQuota.Limits limits,
            List<SavedOrder> saved, boolean reconciled) {
        requireNonNull(saved);
        var domain = new CitizenTransportOrders(limits);
        domain.coldJournalReconciled = reconciled;
        if (saved.size() > limits.world()) return Optional.empty();
        for (var row : saved) {
            var order = row.order();
            if (!domain.submit(order)) return Optional.empty();
            if (row.phase() == Phase.QUEUED) continue;
            // These counts reconstruct logical claims, not proof of available physical stock.
            var ticket = domain.assign(order.id(), row.worker(), order.units(), order.units(), order.units());
            if (ticket.isEmpty()) return Optional.empty();
            // A saved release-confirmed row is an inert retirement candidate only.
            // Keep every logical claim. It cannot authorize cleanup or transfer replay.
            if (row.phase() == Phase.RELEASE_CONFIRMED) {
                domain.replace(ticket.orElseThrow(), row.worker(), Phase.RELEASE_CONFIRMED);
                continue;
            }
            domain.replace(ticket.orElseThrow(), row.worker(), Phase.UNCERTAIN);
            if (reconciled && row.phase() == Phase.TO_SOURCE && row.uncertainTransfer().isEmpty()) {
                domain.coldUnstarted.add(order.id());
                domain.reviewOrders.remove(order.id());
            }
            // A confirmed in-memory delivery is not proof of durable native custody.
            // Re-observe the independently selected deposit after cold restore.
            if (row.phase() == Phase.DELIVERY_CONFIRMED) {
                domain.uncertainTransfers.put(order.id(), Transfer.DEPOSIT);
            } else {
                row.uncertainTransfer().ifPresent(transfer -> domain.uncertainTransfers.put(order.id(), transfer));
            }
        }
        return Optional.of(domain);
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
        queuedOrders.get(order.priority()).add(order.id());
        scopes.computeIfAbsent(scope(order), ignored -> new LinkedHashSet<>()).add(order.id());
        revision++;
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

    /**
     * One queued proposal per call. Bounded by the fixed priority schedule,
     * not the number of orders or residents. Rotation is not a persisted
     * state change and grants no right to mutate native inventory.
     */
    public synchronized Optional<Ticket> nextDispatchCandidate() {
        for (int attempt = 0; attempt < DISPATCH_TURNS.size(); attempt++) {
            var priority = DISPATCH_TURNS.get(dispatchTurn);
            dispatchTurn = (dispatchTurn + 1) % DISPATCH_TURNS.size();
            var ids = queuedOrders.get(priority);
            var cursor = ids.iterator();
            if (!cursor.hasNext()) continue;
            var id = cursor.next();
            cursor.remove();
            ids.add(id);
            return Optional.of(entries.get(id));
        }
        return Optional.empty();
    }

    /** Constant-time empty check over the fixed priority lanes. */
    public synchronized boolean hasQueued() {
        for (var priority : Priority.values()) if (!queuedOrders.get(priority).isEmpty()) return true;
        return false;
    }

    /** A detached observation choice, not assignment or permission authority. */
    public record DispatchProbe(Ticket queued, int residentIndex, int variant) {}

    /**
     * Rotate orders by priority and residents independently per order. For a stable
     * resident count and variant count, every pair is visited exactly once per cycle.
     * No Cartesian-product allocation; at most one cursor per queued order.
     * Count changes normalize the existing cursor; progress is deliberately transient.
     */
    public synchronized Optional<DispatchProbe> nextDispatchProbe(int residents, int variants) {
        if (residents < 0 || variants < 1) throw new IllegalArgumentException("Invalid dispatch dimensions");
        if (residents == 0) return Optional.empty();
        var ticket = nextDispatchCandidate().orElse(null);
        if (ticket == null) return Optional.empty();
        var id = ticket.order().id();
        long combinations = (long) residents * variants;
        long cursor = dispatchProbes.getOrDefault(id, 0L) % combinations;
        dispatchProbes.put(id, (cursor + 1) % combinations);
        return Optional.of(new DispatchProbe(ticket, (int) (cursor % residents), (int) (cursor / residents)));
    }

    /** Only the completed cold journal scan can establish absence of reconstructed
     * custody. Any currently assigned ticket, including confirmed release, blocks
     * this path. Native code must additionally establish original cold empty cells
     * and exclusive ownership, without invoking any callback under this lock. */
    public synchronized boolean coldOrphanEligible(UUID order) {
        requireNonNull(order);
        if (!coldJournalReconciled) return false;
        var current = entries.get(order);
        return current == null || held(current, Phase.QUEUED);
    }

    /** One fair cold no-publication candidate, without a world scan. */
    public synchronized Optional<Ticket> nextUnstartedCandidate() {
        var cursor = coldUnstarted.iterator();
        if (!cursor.hasNext()) return Optional.empty();
        var id = cursor.next();
        cursor.remove();
        coldUnstarted.add(id);
        return Optional.of(entries.get(id));
    }

    public synchronized boolean unstartedRecoveryReady(Ticket expected) {
        return expected != null && held(expected, Phase.UNCERTAIN)
                && coldUnstarted.contains(expected.order().id())
                && !uncertainTransfers.containsKey(expected.order().id());
    }

    /**
     * Host has proved all physical claims for the exact order absent on the same
     * owner turn (after releasing only exclusive, empty cold reservations).
     * No item or filesystem mutation here, no pickup replay, and no new ticket
     * for the previous worker. All subsequent dispatch must preflight again.
     */
    public synchronized boolean requeueUnstarted(Ticket expected) {
        if (!unstartedRecoveryReady(expected)) return false;
        releaseAssignment(expected);
        replace(expected, null, Phase.QUEUED);
        return true;
    }

    /** One bounded recovery observation; the selected direction remains independent of disk content. */
    public synchronized Optional<Ticket> nextReviewCandidate() {
        var cursor = reviewOrders.iterator();
        if (!cursor.hasNext()) return Optional.empty();
        var id = cursor.next();
        cursor.remove();
        reviewOrders.add(id);
        return Optional.of(entries.get(id));
    }

    public record CarryingProbe(Ticket ticket, int variant) {}

    /** One fair carrying-route continuation candidate; no full-domain scan or new pickup. */
    public synchronized Optional<CarryingProbe> nextCarryingProbe(int variants) {
        if (variants < 1) throw new IllegalArgumentException("Invalid carrying variants");
        var entry = carryingProbes.pollFirstEntry();
        if (entry == null) return Optional.empty();
        int variant = entry.getValue() % variants;
        carryingProbes.put(entry.getKey(), (variant + 1) % variants);
        return Optional.of(new CarryingProbe(entries.get(entry.getKey()), variant));
    }

    /** One fair retirement candidate, without a world scan or snapshot allocation. */
    public synchronized Optional<Ticket> nextReleasedCandidate() {
        var cursor = releasedOrders.iterator();
        if (!cursor.hasNext()) return Optional.empty();
        var id = cursor.next();
        cursor.remove();
        releasedOrders.add(id);
        return Optional.of(entries.get(id));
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
        releasedOrders.remove(order.id());
        reviewOrders.remove(order.id());
        coldUnstarted.remove(order.id());
        carryingProbes.remove(order.id());
        queuedOrders.get(order.priority()).remove(order.id());
        dispatchProbes.remove(order.id());
        var key = scope(order);
        var ids = scopes.get(key);
        ids.remove(order.id());
        if (ids.isEmpty()) scopes.remove(key);
        leases.remove(order.id()).close();
        revision++;
    }

    /**
     * Admission of a current proposal, never a reused order UUID or a stale
     * preflight. Host must revalidate all physical observations on this owner turn.
     */
    public synchronized Optional<Ticket> assign(Ticket expected, UUID worker,
            int available, int room, int carrierRoom) {
        if (expected == null || !held(expected, Phase.QUEUED)) return Optional.empty();
        return assign(expected.order().id(), worker, available, room, carrierRoom);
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
        return entries.get(expected.order().id()) == expected && expected.phase() == phase
                && !publishing.contains(expected.order().id());
    }

    private Ticket replace(Ticket previous, UUID worker, Phase phase) {
        var next = new Ticket(previous.order(), worker, phase);
        entries.put(previous.order().id(), next);
        if (previous.phase() == Phase.QUEUED) {
            queuedOrders.get(previous.order().priority()).remove(previous.order().id());
            dispatchProbes.remove(previous.order().id());
        }
        if (phase == Phase.QUEUED) queuedOrders.get(previous.order().priority()).add(previous.order().id());
        if (previous.phase() == Phase.RELEASE_CONFIRMED) releasedOrders.remove(previous.order().id());
        if (phase == Phase.RELEASE_CONFIRMED) releasedOrders.add(previous.order().id());
        if (previous.phase() == Phase.UNCERTAIN) {
            reviewOrders.remove(previous.order().id());
            coldUnstarted.remove(previous.order().id());
        }
        if (phase == Phase.UNCERTAIN) reviewOrders.add(previous.order().id());
        if (previous.phase() == Phase.CARRYING) carryingProbes.remove(previous.order().id());
        if (phase == Phase.CARRYING) carryingProbes.put(previous.order().id(), 0);
        revision++;
        return next;
    }

    /** Exact source assignment with no accepted native publication in flight.
     * This is not proof of empty cargo or absence of historical journals. */
    public synchronized boolean unstartedSource(Ticket ticket) {
        return ticket != null && held(ticket, Phase.TO_SOURCE);
    }

    /** Exact executable transfer phase without an accepted publication in flight. */
    public synchronized boolean transferReady(Ticket ticket) {
        return ticket != null && (held(ticket, Phase.TO_SOURCE) || held(ticket, Phase.CARRYING));
    }

    /** A single in-memory capability spanning detached preparation and native publication. */
    public static final class Publication {
        private final CitizenTransportOrders domain;
        private final Ticket ticket;
        private final Transfer transfer;
        private boolean consumed;

        private Publication(CitizenTransportOrders domain, Ticket ticket, Transfer transfer) {
            this.domain = domain;
            this.ticket = ticket;
            this.transfer = transfer;
        }
    }

    /** Hold worker and endpoints before starting any detached journal write. */
    public synchronized Optional<Publication> holdPublication(Ticket expected, Transfer transfer) {
        requireNonNull(expected);
        requireNonNull(transfer);
        return begin(expected, transfer) ? Optional.of(new Publication(this, expected, transfer)) : Optional.empty();
    }

    /** Identity check for owner-side detached work; does not consume publication. */
    public synchronized boolean isPublicationCurrent(Publication publication,
            CitizenTransportJournal.Selection selected) {
        return publication != null && selected != null && publication.domain == this && !publication.consumed
                && publication.ticket.order().equals(selected.order())
                && publication.ticket.worker().equals(selected.worker()) && publication.transfer == selected.transfer()
                && entries.get(selected.order().id()) == publication.ticket && publishing.contains(selected.order().id());
    }

    /** Abandon accepted detached work without touching either inventory or releasing custody. */
    public boolean abandonPublication(Publication publication) {
        if (!claimPublication(publication)) return false;
        finish(publication.ticket, publication.transfer, NativeOutcome.UNCERTAIN);
        return true;
    }

    private synchronized boolean claimPublication(Publication publication) {
        requireNonNull(publication);
        if (publication.domain != this || publication.consumed
                || entries.get(publication.ticket.order().id()) != publication.ticket
                || !publishing.contains(publication.ticket.order().id())) return false;
        publication.consumed = true;
        return true;
    }

    /** Only for a refusal before any write was accepted; never for an admitted journal. */
    public boolean refuseUnstarted(Publication publication) {
        if (!claimPublication(publication)) return false;
        finish(publication.ticket, publication.transfer, NativeOutcome.NO_EFFECT);
        return true;
    }

    private synchronized boolean begin(Ticket expected, Transfer transfer) {
        boolean ready = switch (transfer) {
            case PICKUP -> held(expected, Phase.TO_SOURCE);
            case DEPOSIT -> held(expected, Phase.CARRYING) || held(expected, Phase.RECOVERY);
        };
        if (!ready || !publishing.add(expected.order().id())) return false;
        uncertainTransfers.put(expected.order().id(), transfer);
        revision++;
        return true;
    }

    private void finish(Ticket expected, Transfer transfer, NativeOutcome outcome) {
        finish(expected, transfer, outcome, false);
    }

    private synchronized void finish(Ticket expected, Transfer transfer, NativeOutcome outcome,
            boolean retainDelivery) {
        publishing.remove(expected.order().id());
        if (outcome != NativeOutcome.UNCERTAIN) uncertainTransfers.remove(expected.order().id());
        revision++;
        switch (outcome) {
            case NO_EFFECT -> { }
            case UNCERTAIN -> replace(expected, expected.worker(), Phase.UNCERTAIN);
            case APPLIED -> {
                if (transfer == Transfer.PICKUP) {
                    replace(expected, expected.worker(), Phase.CARRYING);
                } else if (retainDelivery) {
                    replace(expected, expected.worker(), Phase.DELIVERY_CONFIRMED);
                } else {
                    releaseAssignment(expected);
                    retire(expected);
                }
            }
        }
    }

    /**
     * Claim the current phase before invoking native work. The callback runs outside
     * the domain monitor; other orders can progress, but this order cannot be
     * cancelled, confirmed, or executed again until publication finishes.
     * Empty means stale or in-flight ticket, with no callback. A thrown runtime
     * exception is ambiguous, not a clean refusal. The host must authenticate
     * native endpoints, custody and arrival, and report APPLIED only for all units.
     */
    public Optional<NativeOutcome> execute(Ticket expected, Transfer transfer, Supplier<NativeOutcome> nativeWork) {
        requireNonNull(expected);
        requireNonNull(transfer);
        requireNonNull(nativeWork);
        var publication = holdPublication(expected, transfer);
        return publication.isEmpty() ? Optional.empty() : execute(publication.orElseThrow(), nativeWork);
    }

    /** Immediate retirement requires a host that has already established durable custody. */
    public Optional<NativeOutcome> execute(Publication publication, Supplier<NativeOutcome> nativeWork) {
        return execute(publication, nativeWork, false);
    }

    /** Native deposit retains all claims until durable retirement, just as recovery does. */
    public Optional<NativeOutcome> executeRetainingDelivery(Publication publication,
            Supplier<NativeOutcome> nativeWork) {
        return execute(publication, nativeWork, true);
    }

    private Optional<NativeOutcome> execute(Publication publication, Supplier<NativeOutcome> nativeWork,
            boolean retainDelivery) {
        requireNonNull(nativeWork);
        if (!claimPublication(publication)) return Optional.empty();
        NativeOutcome outcome = NativeOutcome.UNCERTAIN;
        try {
            outcome = requireNonNull(nativeWork.get());
        } catch (RuntimeException error) {
            outcome = NativeOutcome.UNCERTAIN;
        } finally {
            finish(publication.ticket, publication.transfer, outcome, retainDelivery);
        }
        return Optional.of(outcome);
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
