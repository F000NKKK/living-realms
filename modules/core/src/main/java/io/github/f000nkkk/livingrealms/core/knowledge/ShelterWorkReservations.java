package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScopeState;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * One owner-confined logical claim domain for a disjoint group of authorized
 * physical stock sources. No inventory is extracted or modified here.
 * All reservations competing for those sources must share this instance.
 * The host supplies a fresh complete physical stock read on every admission;
 * previously committed consumption must already be reflected in that read.
 */
public final class ShelterWorkReservations implements AutoCloseable {
    public static final int CAPACITY = 16;
    public static final int MEMORY_BYTES = CAPACITY * (ShelterMaterialRequirements.MAX_ITEMS + 1) * Integer.BYTES;

    public sealed interface Failure permits Admission, StockRejected, Shortage, StepRejected, JournalRejected, PrefixRejected, MemoryRejected, RecoveryRejected, SiteRejected {}
    public enum Admission implements Failure { CAPACITY, DUPLICATE_ORDER, WORKER_BUSY, UNKNOWN_ORDER, BUSY, UNCERTAIN, STALE_PREVIEW, UNRESOLVED_JOURNAL, MISSING_CHECKPOINT, OVERLAPPING_PLAN, INVALID_SCAFFOLD, SCAFFOLD_NO_EFFECT }
    public record StockRejected(PlacementMaterialAvailability.Failure cause) implements Failure {}
    public record Shortage(PlacementMaterialAvailability.Line line) implements Failure {}
    public record StepRejected(ShelterConstructionOrder.Failure cause) implements Failure {}
    public record PrefixRejected(ShelterPlacementJournal.PrefixCheck check) implements Failure {}
    public record MemoryRejected(MemoryError cause) implements Failure {}
    public record RecoveryRejected(UUID order, Failure cause) implements Failure {}
    public record SiteRejected(ShelterSiteClaims.Failure cause) implements Failure {}

    @FunctionalInterface
    public interface Committer {
        /** Same atomic contract as ShelterConstructionOrder.Committer, with frozen exact cost. */
        ShelterConstructionOrder.Outcome commit(ShelterConstructionOrder.Step step,
                Option<PlacementMaterialDemand.Cost> cost);
    }

    public enum NativeOutcome { APPLIED, NO_EFFECT, UNCERTAIN }

    @FunctionalInterface
    public interface NativePlacement {
        /**
         * Execute only the exact persisted intent after fresh authorization,
         * worker, collision, terrain and slot admission. APPLIED means both
         * physical effects are known to have occurred, not that they are saved.
         * NO_EFFECT requires proof that neither side changed.
         */
        NativeOutcome apply(ShelterPlacementIntent intent, PendingStep step);
    }

    private record Claim(UUID order, UUID worker, NamespacedId dimension, ShelterMaterialRequirements requirements,
            ShelterConstructionOrder construction) {}

    private final MemoryScope scope;
    private final IntColumn remaining;
    // Fixed bounded reference metadata, not a population or second ECS.
    private final Claim[] claims = new Claim[CAPACITY];
    private final ScaffoldStock[] scaffoldStocks = new ScaffoldStock[CAPACITY];
    // At most CAPACITY authenticated restored footprints. No material plans,
    // workers or stock claims are retained for these completed buildings.
    /** Detached index metadata only; never proof of completion or placement authority. */
    public record CompletedFootprint(UUID order, NamespacedId dimension, Cuboid bounds) {
        public CompletedFootprint {
            requireNonNull(order);
            requireNonNull(dimension);
            requireNonNull(bounds);
        }
    }

    /** Immutable snapshot for cold persistence by the host; no disk I/O here. */
    public List<CompletedFootprint> completedSnapshot() {
        checkOpen();
        return completedFootprints;
    }
    private List<CompletedFootprint> completedFootprints = List.of();
    private boolean busy;
    private PlacementHold placement;

    public record JournalRejected(ShelterPlacementProtocol.Failure cause) implements Failure {}

    /** Identity token confined to this domain; never a physical inventory lock. */
    public static final class PlacementHold {
        private final PendingStep expected;
        private boolean attempted;
        private ShelterPlacementProtocol protocol;
        private ShelterPlacementProtocol.Ticket ticket;
        private AppliedCheckpoint checkpoint;

        private PlacementHold(PendingStep expected) {
            this.expected = expected;
        }
    }

    private ShelterWorkReservations(MemoryScope scope, IntColumn remaining) {
        this.scope = scope;
        this.remaining = remaining;
    }

    public static Result<ShelterWorkReservations, MemoryError> open(MemoryBudget budget, MemoryBackend backend) {
        var scope = new MemoryScope(budget, backend);
        boolean retained = false;
        try {
            var result = scope.allocateIntArray(MEMORY_BYTES / Integer.BYTES)
                    .map(column -> new ShelterWorkReservations(scope, column));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) scope.close();
        }
    }

    /**
     * Cold all-or-nothing publication of a new claim domain. All inputs must
     * have been independently authenticated and reconciled; the host supplies
     * one stable authorized stock snapshot and excludes native mutations.
     * The input is the complete set of incomplete orders for this domain,
     * not a directory scan. Plans in this batch must have disjoint inclusive
     * bounds within each dimension. The host must exclude conflicting external
     * domains and any previously completed buildings. A failed admission discards all provisional claims
     * and returns the memory budget. No world writes or disk I/O occur here.
     */
    public static Result<ShelterWorkReservations, Failure> recoverDomain(MemoryBudget budget,
            MemoryBackend backend, List<ShelterPlacementJournal.ApprovedRecovery> orders,
            ShelterPlacementJournal.PrefixReader prefix, PlacementMaterialAvailability.Reader stock) {
        return recoverDomain(budget, backend, orders, List.of(), prefix, stock);
    }

    /**
     * Mixed cold recovery: verify up to CAPACITY explicitly supplied completed
     * buildings alongside up to CAPACITY incomplete orders. Completed buildings
     * participate in identity and geometry checks, not worker exclusivity or
     * stock claims. The host supplies the relevant complete set, authenticates
     * all records, and maintains exclusion. Verified completed footprints
     * remain protected for the lifetime of the returned domain. This is not a
     * persistent registry or a registration path for newly finished buildings;
     * the host still protects other completed buildings and external domains.
     */
    public static Result<ShelterWorkReservations, Failure> recoverDomain(MemoryBudget budget,
            MemoryBackend backend, List<ShelterPlacementJournal.ApprovedRecovery> orders,
            List<ShelterPlacementJournal.ApprovedRecovery> completed,
            ShelterPlacementJournal.PrefixReader prefix, PlacementMaterialAvailability.Reader stock) {
        requireNonNull(orders);
        requireNonNull(completed);
        requireNonNull(prefix);
        requireNonNull(stock);
        if (orders.size() > CAPACITY || completed.size() > CAPACITY) {
            return err(Admission.CAPACITY);
        }
        var input = List.copyOf(orders);
        var terminal = List.copyOf(completed);
        // Reject inconsistent geometry before memory allocation or foreign reads.
        for (int i = 0; i < input.size(); i++) {
            var current = input.get(i).plan();
            for (int j = 0; j < i; j++) {
                var previous = input.get(j).plan();
                if (current.order().equals(previous.order())) {
                    return err(new RecoveryRejected(current.order(), Admission.DUPLICATE_ORDER));
                }
                if (current.worker().equals(previous.worker())) {
                    return err(new RecoveryRejected(current.order(), Admission.WORKER_BUSY));
                }
                if (current.dimension().equals(previous.dimension())
                        && current.requirements().plan().geometry().bounds()
                                .intersects(previous.requirements().plan().geometry().bounds())) {
                    return err(new RecoveryRejected(current.order(), Admission.OVERLAPPING_PLAN));
                }
            }
        }
        // Completed orders may share former workers, but not identities or
        // occupied geometry with any incomplete or other completed order.
        var preceding = new ArrayList<ShelterPlacementJournal.ApprovedRecovery>(input);
        for (var building : terminal) {
            var current = building.plan();
            for (var other : preceding) {
                var previous = other.plan();
                if (current.order().equals(previous.order())) {
                    return err(new RecoveryRejected(current.order(), Admission.DUPLICATE_ORDER));
                }
                if (current.dimension().equals(previous.dimension())
                        && current.requirements().plan().geometry().bounds()
                                .intersects(previous.requirements().plan().geometry().bounds())) {
                    return err(new RecoveryRejected(current.order(), Admission.OVERLAPPING_PLAN));
                }
            }
            preceding.add(building);
        }
        // Preflight every detached record before any claim allocation, world
        // read or stock query. A later unresolved order cannot cause reads
        // for an earlier valid order in a batch that must be rejected.
        for (var order : input) {
            var rejected = incompleteRecoveryFailure(order);
            if (rejected.isSome()) {
                return err(new RecoveryRejected(order.plan().order(), rejected.toOptional().orElseThrow()));
            }
        }
        for (var building : terminal) {
            var rejected = completedRecoveryFailure(building);
            if (rejected.isSome()) {
                return err(new RecoveryRejected(building.plan().order(), rejected.toOptional().orElseThrow()));
            }
        }
        return open(budget, backend).<Failure>mapErr(MemoryRejected::new).andThen(domain -> {
            boolean published = false;
            try {
                // The domain has not been published. Validate every acknowledged
                // physical prefix before any stock query or provisional claim.
                // Each prefix is read exactly once under host-owned exclusion.
                for (var order : input) {
                    var receipt = order.evidence().receipt().toOptional().orElseThrow();
                    var checked = ShelterPlacementJournal.verifyPrefix(order.plan(),
                            receipt.progress().verifiedCells(), prefix);
                    if (checked.observation() != ShelterPlacementJournal.PrefixObservation.MATCH) {
                        return err(new RecoveryRejected(order.plan().order(), new PrefixRejected(checked)));
                    }
                }
                for (var building : terminal) {
                    var checked = verifyCompleted(building, prefix);
                    if (checked.isErr()) {
                        return err(new RecoveryRejected(building.plan().order(), checked.err().toOptional().orElseThrow()));
                    }
                }
                // Keep only verified immutable footprints, not full archived plans.
                domain.completedFootprints = terminal.stream().map(building -> {
                    var plan = building.plan();
                    return new CompletedFootprint(plan.order(), plan.dimension(),
                            plan.requirements().plan().geometry().bounds());
                }).toList();
                // Geometry, exact receipts and physical prefixes have all passed.
                // Read each distinct suffix item once for this cold batch; all
                // claims subtract from the same authorized quantity. This detached
                // temporary map is bounded by CAPACITY * MAX_ITEMS and discarded
                // on return. It is not a live stock ledger or a physical lock.
                var quantities = new TreeMap<NamespacedId, Option<Integer>>();
                PlacementMaterialAvailability.Reader snapshot = item ->
                        quantities.computeIfAbsent(item, key -> requireNonNull(stock.available(key)));
                // The local domain cannot escape until every reservation succeeds.
                for (var order : input) {
                    var plan = order.plan();
                    var receipt = order.evidence().receipt().toOptional().orElseThrow();
                    var restored = domain.availableSlot(plan.order(), plan.worker(), plan.dimension(), plan.requirements())
                            .andThen(slot -> domain.reserveInSlot(slot, plan.order(), plan.settlement(), plan.worker(),
                                    plan.approval(), plan.dimension(), plan.requirements(), snapshot,
                                    receipt.progress().verifiedCells()));
                    if (restored.isErr()) {
                        return err(new RecoveryRejected(plan.order(), restored.err().toOptional().orElseThrow()));
                    }
                }
                published = true;
                return ok(domain);
            } finally {
                if (!published) {
                    domain.close();
                }
            }
        });
    }

    private void checkOpen() {
        if (scope.state() != MemoryScopeState.OPEN) throw new IllegalStateException("Reservation domain is closed");
    }

    private int find(UUID order) {
        for (int slot = 0; slot < CAPACITY; slot++) {
            var claim = claims[slot];
            if (claim != null && claim.order().equals(order)) return slot;
        }
        return -1;
    }

    private static int offset(int slot, int item) {
        return slot * ShelterMaterialRequirements.MAX_ITEMS + item;
    }

    /** Total outstanding logical claims, including quarantined orders. */
    public int reserved(NamespacedId item) {
        checkOpen();
        requireNonNull(item);
        int total = 0;
        for (int slot = 0; slot < CAPACITY; slot++) {
            var scaffold = scaffoldStocks[slot];
            if (scaffold != null && scaffold.cost.item().equals(item)) {
                total += remaining.get(scaffoldOffset(slot));
            }
            var claim = claims[slot];
            if (claim == null) continue;
            var demand = claim.requirements().demand();
            for (int i = 0; i < demand.size(); i++) {
                if (demand.get(i).item().equals(item)) total += remaining.get(offset(slot, i));
            }
        }
        return total;
    }


    /** Fixed cold lease metadata; outstanding item counters share LRMS storage. */
    public static final class ScaffoldStock {
        private final ShelterScaffoldOrder order;
        private final PlacementMaterialDemand.Cost cost;
        private long lastSerial = -1;
        private boolean uncertain;

        private ScaffoldStock(ShelterScaffoldOrder order, PlacementMaterialDemand.Cost cost) {
            this.order = order;
            this.cost = cost;
        }
    }

    @FunctionalInterface
    public interface ScaffoldCommitter {
        /**
         * Execute only the exact prepared install/repair and frozen cost.
         * COMMITTED requires independently durable block, inventory and
         * checkpoint effects; BLOCKED proves no effects; otherwise UNCERTAIN.
         * This synchronous boundary is not the eventual native journal.
         */
        ShelterConstructionOrder.Outcome commit(ShelterBuildSite.SupportAction action,
                PlacementMaterialDemand.Cost cost, ShelterScaffoldOrder.Checkpoint successor);
    }

    private static int scaffoldOffset(int slot) {
        return CAPACITY * ShelterMaterialRequirements.MAX_ITEMS + slot;
    }

    private int scaffoldSlot(ScaffoldStock lease) {
        for (int i = 0; i < CAPACITY; i++) {
            if (scaffoldStocks[i] == lease) return i;
        }
        return -1;
    }

    /**
     * Add the initial temporary-block allowance to an already admitted exact
     * permanent order. The owner must acquire both before work begins and
     * roll back the untouched permanent admission if this admission fails.
     * The material is a trusted ordinary-item cost, not a scaffold block item.
     */
    public Result<ScaffoldStock, Failure> reserveScaffoldStock(ShelterPlacementJournal.SavedPlan approved,
            ShelterScaffoldOrder order, PlacementMaterialDemand.Cost cost,
            PlacementMaterialAvailability.Reader stock) {
        checkOpen();
        requireNonNull(approved);
        requireNonNull(order);
        requireNonNull(cost);
        requireNonNull(stock);
        if (busy || placement != null) return err(Admission.BUSY);
        var identity = order.identity();
        if (!identity.equals(new ShelterScaffoldOrder.Identity(approved.order(), approved.settlement(),
                approved.worker(), approved.approval(), approved.dimension()))) return err(Admission.INVALID_SCAFFOLD);
        var target = routingTarget(approved);
        if (target.isErr()) return err(target.err().toOptional().orElseThrow());
        int free = -1;
        for (int i = 0; i < CAPACITY; i++) {
            var existing = scaffoldStocks[i];
            if (existing == null) {
                if (free < 0) free = i;
            } else if (existing.order.identity().order().equals(identity.order())) {
                return err(Admission.DUPLICATE_ORDER);
            }
        }
        if (free < 0) return err(Admission.CAPACITY);
        int quantity = order.supportCount() * cost.itemsPerCell();
        busy = true;
        try {
            var admission = checkScaffoldStock(cost.item(), quantity, stock);
            if (admission.isErr()) return err(admission.err().toOptional().orElseThrow());
            var lease = new ScaffoldStock(order, cost);
            remaining.set(scaffoldOffset(free), quantity);
            scaffoldStocks[free] = lease;
            return ok(lease);
        } finally {
            busy = false;
        }
    }

    private Result<Boolean, Failure> checkScaffoldStock(NamespacedId item, int quantity,
            PlacementMaterialAvailability.Reader stock) {
        var availability = PlacementMaterialAvailability.compare(
                List.of(new PlacementMaterialDemand.ItemCount(item, quantity)), key ->
                        requireNonNull(stock.available(key)).map(count -> count < 0 ? count
                                : Math.max(0, count - reserved(key))));
        if (availability.isErr()) return err(new StockRejected(availability.err().toOptional().orElseThrow()));
        var line = availability.ok().toOptional().orElseThrow().getFirst();
        return line.missing() == 0 ? ok(true) : err(new Shortage(line));
    }

    /** Replenish an allowance after breakage, without taking another order's stock. */
    public Result<Boolean, Failure> replenishScaffoldStock(ScaffoldStock lease,
            PlacementMaterialAvailability.Reader stock) {
        checkOpen();
        requireNonNull(lease);
        requireNonNull(stock);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = scaffoldSlot(lease);
        if (slot < 0) return err(Admission.STALE_PREVIEW);
        if (lease.uncertain) return err(Admission.UNCERTAIN);
        int index = scaffoldOffset(slot);
        int count = remaining.get(index);
        int cost = lease.cost.itemsPerCell();
        if (count >= lease.order.supportCount() * cost) return err(Admission.INVALID_SCAFFOLD);
        busy = true;
        try {
            return checkScaffoldStock(lease.cost.item(), cost, stock).inspect(ignored ->
                    remaining.set(index, count + cost));
        } finally {
            busy = false;
        }
    }

    /**
     * Synchronous durable debit only for an exact order-bound install or
     * repair proposal. The host owns the authoritative current checkpoint,
     * native inventory and world exclusion. A reused proposal is refused.
     * On unknown effects keep the allowance quarantined; no automatic retry.
     */
    public Result<ShelterScaffoldOrder.Checkpoint, Failure> spendScaffoldStock(ScaffoldStock lease,
            ShelterScaffoldOrder.Checkpoint current, ShelterScaffoldOrder.Prepared prepared,
            ScaffoldCommitter committer) {
        checkOpen();
        requireNonNull(lease);
        requireNonNull(current);
        requireNonNull(prepared);
        requireNonNull(committer);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = scaffoldSlot(lease);
        if (slot < 0) return err(Admission.STALE_PREVIEW);
        if (lease.uncertain) return err(Admission.UNCERTAIN);
        var kind = prepared.decision().kind();
        if (kind != ShelterScaffoldOrder.Kind.INSTALL && kind != ShelterScaffoldOrder.Kind.REPAIR) {
            return err(Admission.INVALID_SCAFFOLD);
        }
        if (current.serial() <= lease.lastSerial) return err(Admission.STALE_PREVIEW);
        var confirmed = lease.order.confirm(current, prepared, ShelterScaffoldOrder.Confirmation.SUPPORT_PRESENT);
        if (confirmed.isErr()) return err(Admission.STALE_PREVIEW);
        int index = scaffoldOffset(slot);
        int count = remaining.get(index);
        if (count < lease.cost.itemsPerCell()) {
            return err(new Shortage(new PlacementMaterialAvailability.Line(lease.cost.item(),
                    lease.cost.itemsPerCell(), count, lease.cost.itemsPerCell() - count)));
        }
        var successor = confirmed.ok().toOptional().orElseThrow();
        busy = true;
        try {
            var outcome = requireNonNull(committer.commit(prepared.decision().target().toOptional().orElseThrow(),
                    lease.cost, successor));
            return switch (outcome) {
                case COMMITTED -> {
                    remaining.set(index, subtractClaim(count, lease.cost.itemsPerCell()));
                    lease.lastSerial = current.serial();
                    yield ok(successor);
                }
                case BLOCKED -> err(Admission.SCAFFOLD_NO_EFFECT);
                case UNCERTAIN -> {
                    lease.uncertain = true;
                    yield err(Admission.UNCERTAIN);
                }
            };
        } catch (RuntimeException | Error failure) {
            lease.uncertain = true;
            throw failure;
        } finally {
            busy = false;
        }
    }

    /** Release only unused logical stock after durable site handoff, never refund consumed items. */
    public Result<Boolean, Failure> releaseScaffoldStock(ScaffoldStock lease, ShelterSiteClaims.Release evidence) {
        checkOpen();
        requireNonNull(lease);
        requireNonNull(evidence);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = scaffoldSlot(lease);
        if (slot < 0) return err(Admission.STALE_PREVIEW);
        if (lease.uncertain) return err(Admission.UNCERTAIN);
        if (evidence != ShelterSiteClaims.Release.CLEARED_AND_HANDED_OFF) return err(Admission.INVALID_SCAFFOLD);
        remaining.set(scaffoldOffset(slot), 0);
        scaffoldStocks[slot] = null;
        return ok(true);
    }


    /** One admitted site and permanent order, with an optional temporary material allowance. */
    public record SiteAdmission(ShelterSiteClaims.Lease site, ShelterConstructionOrder.Progress permanent,
            Option<ScaffoldStock> scaffold) {}

    /**
     * All-or-nothing initial logical admission on the shared owner thread.
     * The owner supplies the exact authenticated planning grid and sequence,
     * one stable authorized stock snapshot and a single shared site domain.
     * All stock reads precede publication, and no callbacks occur between
     * the site lease and the stock claims. The combined demand is checked
     * once per item even when permanent and temporary costs use the same item.
     * No disk I/O, native stock lock or physical work is performed here.
     */
    public Result<SiteAdmission, Failure> reserveSiteOrder(ShelterSiteClaims sites,
            ShelterPlacementJournal.SavedPlan approved, Cuboid site, BlockPoint refuge,
            ShelterBuildSite.Schedule schedule, Option<PlacementMaterialDemand.Cost> scaffoldCost,
            PlacementMaterialAvailability.Reader stock) {
        checkOpen();
        requireNonNull(sites);
        requireNonNull(approved);
        requireNonNull(site);
        requireNonNull(refuge);
        requireNonNull(schedule);
        requireNonNull(scaffoldCost);
        requireNonNull(stock);
        if (busy || placement != null) return err(Admission.BUSY);
        if (schedule.install().isEmpty() != scaffoldCost.isNone()) return err(Admission.INVALID_SCAFFOLD);
        ScaffoldStock temporary = null;
        int temporarySlot = -1;
        int temporaryCount = 0;
        if (scaffoldCost.isSome()) {
            var bound = ShelterScaffoldOrder.bind(approved, refuge, site, schedule);
            if (bound.isErr()) return err(Admission.INVALID_SCAFFOLD);
            var cost = scaffoldCost.toOptional().orElseThrow();
            temporary = new ScaffoldStock(bound.ok().toOptional().orElseThrow(), cost);
            temporaryCount = temporary.order.supportCount() * cost.itemsPerCell();
            for (int i = 0; i < CAPACITY; i++) {
                if (scaffoldStocks[i] == null) {
                    temporarySlot = i;
                    break;
                }
            }
            if (temporarySlot < 0) return err(Admission.CAPACITY);
        }
        var available = availableSlot(approved.order(), approved.worker(), approved.dimension(), approved.requirements());
        if (available.isErr()) return err(available.err().toOptional().orElseThrow());
        int slot = available.ok().toOptional().orElseThrow();
        // Full planning grid (not just the permanent blueprint) must avoid
        // protected completed structures already known to this stock domain.
        for (var building : completedFootprints) {
            if (building.dimension().equals(approved.dimension()) && building.bounds().intersects(site)) {
                return err(Admission.OVERLAPPING_PLAN);
            }
        }
        var demand = approved.requirements().demand();
        var totals = new TreeMap<NamespacedId, Integer>();
        for (var entry : demand) totals.put(entry.item(), entry.count());
        if (temporary != null) totals.merge(temporary.cost.item(), temporaryCount, Integer::sum);
        var combined = totals.entrySet().stream()
                .map(entry -> new PlacementMaterialDemand.ItemCount(entry.getKey(), entry.getValue())).toList();
        var construction = new ShelterConstructionOrder(approved.order(), approved.settlement(),
                approved.worker(), approved.approval(), approved.requirements().plan(), 0);
        var claim = new Claim(approved.order(), approved.worker(), approved.dimension(),
                approved.requirements(), construction);
        busy = true;
        try {
            var availability = PlacementMaterialAvailability.compare(combined, item ->
                    requireNonNull(stock.available(item)).map(count -> count < 0 ? count
                            : Math.max(0, count - reserved(item))));
            if (availability.isErr()) return err(new StockRejected(availability.err().toOptional().orElseThrow()));
            for (var line : availability.ok().toOptional().orElseThrow()) {
                if (line.missing() != 0) return err(new Shortage(line));
            }
            // All foreign reads are finished. Site admission is itself a
            // callback-free owner operation. No claims are installed on refusal.
            var spatial = sites.reserve(approved, site, refuge, schedule);
            if (spatial.isErr()) return err(new SiteRejected(spatial.err().toOptional().orElseThrow()));
            var lease = spatial.ok().toOptional().orElseThrow();
            for (int i = 0; i < demand.size(); i++) {
                remaining.set(offset(slot, i), demand.get(i).count());
            }
            if (temporary != null) {
                remaining.set(scaffoldOffset(temporarySlot), temporaryCount);
                scaffoldStocks[temporarySlot] = temporary;
            }
            claims[slot] = claim;
            return ok(new SiteAdmission(lease, construction.progress(),
                    temporary == null ? none() : some(temporary)));
        } finally {
            busy = false;
        }
    }

    /** Access the exact immutable scaffold descriptor admitted with this lease. */
    public Result<ShelterScaffoldOrder, Failure> scaffoldOrder(ScaffoldStock lease) {
        checkOpen();
        requireNonNull(lease);
        if (scaffoldSlot(lease) < 0) return err(Admission.STALE_PREVIEW);
        return ok(lease.order);
    }

    public Result<ShelterConstructionOrder.Progress, Failure> reserve(UUID order, UUID settlement,
            UUID worker, Revision approval, NamespacedId dimension, ShelterMaterialRequirements requirements,
            PlacementMaterialAvailability.Reader stock) {
        checkOpen();
        requireNonNull(order);
        requireNonNull(settlement);
        requireNonNull(worker);
        requireNonNull(approval);
        requireNonNull(dimension);
        requireNonNull(requirements);
        requireNonNull(stock);
        if (busy || placement != null) return err(Admission.BUSY);
        return availableSlot(order, worker, dimension, requirements).andThen(slot ->
                reserveInSlot(slot, order, settlement, worker, approval, dimension, requirements, stock, 0));
    }

    /**
     * Cold terminal verification, separate from incomplete-order admission.
     * A cleared journal and exact terminal receipt are prerequisites; verify
     * every cell including entrance and clearance. No stock reservation,
     * native write, claim creation or receipt retirement takes place.
     * The host still authenticates the approval, excludes competing changes,
     * and establishes logical/native durability before publishing completion.
     */
    public static Result<ShelterConstructionOrder.Progress, Failure> verifyCompleted(
            ShelterPlacementJournal.ApprovedRecovery recovery, ShelterPlacementJournal.PrefixReader prefix) {
        requireNonNull(recovery);
        requireNonNull(prefix);
        var failure = completedRecoveryFailure(recovery);
        if (failure.isSome()) return err(failure.toOptional().orElseThrow());
        var progress = recovery.evidence().receipt().toOptional().orElseThrow().progress();
        var checked = ShelterPlacementJournal.verifyPrefix(recovery.plan(), progress.totalCells(), prefix);
        return checked.observation() == ShelterPlacementJournal.PrefixObservation.MATCH
                ? ok(progress) : err(new PrefixRejected(checked));
    }

    /**
     * Register a newly completed, independently authenticated and reconciled
     * building after its pending intent has been durably cleared. The host
     * keeps physical exclusion and establishes logical/native durability.
     * This method never creates a claim, touches stock, deletes records or
     * grants world-write authority. On failure the host must retain external
     * protection; in particular a full index cannot silently forget buildings.
     */
    public Result<ShelterConstructionOrder.Progress, Failure> registerCompleted(
            ShelterPlacementJournal.ApprovedRecovery recovery, ShelterPlacementJournal.PrefixReader prefix) {
        checkOpen();
        requireNonNull(recovery);
        requireNonNull(prefix);
        if (busy || placement != null) return err(Admission.BUSY);
        var failure = completedRecoveryFailure(recovery);
        if (failure.isSome()) return err(failure.toOptional().orElseThrow());
        var plan = recovery.plan();
        var bounds = plan.requirements().plan().geometry().bounds();
        if (find(plan.order()) >= 0) return err(Admission.DUPLICATE_ORDER);
        for (var building : completedFootprints) {
            if (building.order().equals(plan.order())) return err(Admission.DUPLICATE_ORDER);
            if (building.dimension().equals(plan.dimension()) && building.bounds().intersects(bounds)) {
                return err(Admission.OVERLAPPING_PLAN);
            }
        }
        for (var claim : claims) {
            if (claim != null && claim.dimension().equals(plan.dimension())
                    && claim.requirements().plan().geometry().bounds().intersects(bounds)) {
                return err(Admission.OVERLAPPING_PLAN);
            }
        }
        if (completedFootprints.size() >= CAPACITY) return err(Admission.CAPACITY);
        busy = true;
        try {
            var checked = verifyCompleted(recovery, prefix);
            if (checked.isOk()) {
                var next = new ArrayList<>(completedFootprints);
                next.add(new CompletedFootprint(plan.order(), plan.dimension(), bounds));
                completedFootprints = List.copyOf(next);
            }
            return checked;
        } finally {
            busy = false;
        }
    }

    static Option<Admission> completedRecoveryFailure(ShelterPlacementJournal.ApprovedRecovery recovery) {
        var evidence = recovery.evidence();
        if (evidence.pending().isSome()) return some(Admission.UNRESOLVED_JOURNAL);
        if (evidence.receipt().isNone()) return some(Admission.MISSING_CHECKPOINT);
        var receipt = evidence.receipt().toOptional().orElseThrow();
        var plan = recovery.plan();
        var total = plan.requirements().plan().cellCount();
        var progress = receipt.progress();
        if (progress.status() != ShelterConstructionOrder.Status.COMPLETE
                || progress.totalCells() != total || progress.verifiedCells() != total
                || receipt.intent().cellIndex() != total - 1 || !plan.matches(receipt.intent())) {
            return some(Admission.STALE_PREVIEW);
        }
        return none();
    }

    private static boolean validIncompleteCheckpoint(AppliedCheckpoint checkpoint,
            ShelterPlacementJournal.SavedPlan plan) {
        var progress = checkpoint.progress();
        var intent = checkpoint.intent();
        return progress.status() == ShelterConstructionOrder.Status.READY
                && progress.totalCells() == plan.requirements().plan().cellCount()
                && progress.verifiedCells() == intent.cellIndex() + 1
                && progress.verifiedCells() < progress.totalCells()
                && plan.matches(intent);
    }

    private static Option<Admission> incompleteRecoveryFailure(ShelterPlacementJournal.ApprovedRecovery recovery) {
        var evidence = recovery.evidence();
        if (evidence.pending().isSome()) return some(Admission.UNRESOLVED_JOURNAL);
        if (evidence.receipt().isNone()) return some(Admission.MISSING_CHECKPOINT);
        return validIncompleteCheckpoint(evidence.receipt().toOptional().orElseThrow(), recovery.plan())
                ? none() : some(Admission.STALE_PREVIEW);
    }

    /**
     * Cold host entry point for an independently reconciled, incomplete order.
     * The host must authenticate the archive and confirm that the journal
     * removal, logical progress, world and inventory are durable, with no
     * competing physical changes between the disk and owner-thread reads.
     * A pending intent always blocks admission, even with a matching receipt.
     * Absence of a receipt is not evidence that an approved order is new.
     */
    public Result<ShelterConstructionOrder.Progress, Failure> resumeCleared(
            ShelterPlacementJournal.ApprovedRecovery recovery, ShelterPlacementJournal.PrefixReader prefix,
            PlacementMaterialAvailability.Reader stock) {
        checkOpen();
        requireNonNull(recovery);
        requireNonNull(prefix);
        requireNonNull(stock);
        var evidence = recovery.evidence();
        if (evidence.pending().isSome()) {
            return err(Admission.UNRESOLVED_JOURNAL);
        }
        if (evidence.receipt().isNone()) {
            return err(Admission.MISSING_CHECKPOINT);
        }
        return restore(evidence.receipt().toOptional().orElseThrow(), recovery.plan(), prefix, stock);
    }

    /**
     * Cold restoration only, after independently reconciled durable state.
     * The host must supply the original approved materialized plan and frozen
     * costs, not a newly selected palette. Verify the complete acknowledged
     * prefix before admitting the remaining claim. A matching prefix and
     * receipt are evidence, not proof of durable inventory or native authority.
     * The host must exclude competing physical changes throughout both reads.
     * Completed orders are not re-admitted. No native writes or replay occur.
     */
    Result<ShelterConstructionOrder.Progress, Failure> restore(AppliedCheckpoint checkpoint,
            ShelterPlacementJournal.SavedPlan approvedPlan, ShelterPlacementJournal.PrefixReader prefix,
            PlacementMaterialAvailability.Reader stock) {
        checkOpen();
        requireNonNull(checkpoint);
        requireNonNull(approvedPlan);
        requireNonNull(prefix);
        requireNonNull(stock);
        if (busy || placement != null) return err(Admission.BUSY);
        var requirements = approvedPlan.requirements();
        var progress = checkpoint.progress();
        if (!validIncompleteCheckpoint(checkpoint, approvedPlan)) {
            return err(Admission.STALE_PREVIEW);
        }
        // Reject conflicting claims before calling a foreign world reader.
        var admission = availableSlot(approvedPlan.order(), approvedPlan.worker(),
                approvedPlan.dimension(), requirements);
        if (admission.isErr()) {
            return err(admission.err().toOptional().orElseThrow());
        }
        // Block reentrant claim changes during the external prefix reader.
        // Physical exclusion remains the responsibility of the server host.
        busy = true;
        try {
            var checked = ShelterPlacementJournal.verifyPrefix(approvedPlan, progress.verifiedCells(), prefix);
            if (checked.observation() != ShelterPlacementJournal.PrefixObservation.MATCH) {
                return err(new PrefixRejected(checked));
            }
        } finally {
            busy = false;
        }
        // Owner confinement and the busy guard preserve the admitted slot.
        return reserveInSlot(admission.ok().toOptional().orElseThrow(), approvedPlan.order(),
                approvedPlan.settlement(), approvedPlan.worker(), approvedPlan.approval(),
                approvedPlan.dimension(), requirements, stock, progress.verifiedCells());
    }

    private Result<Integer, Failure> availableSlot(UUID order, UUID worker, NamespacedId dimension,
            ShelterMaterialRequirements requirements) {
        if (find(order) >= 0) return err(Admission.DUPLICATE_ORDER);
        for (var scaffold : scaffoldStocks) {
            if (scaffold == null) continue;
            if (scaffold.order.identity().order().equals(order)) return err(Admission.DUPLICATE_ORDER);
            if (scaffold.order.identity().worker().equals(worker)) return err(Admission.WORKER_BUSY);
        }
        for (var building : completedFootprints) {
            if (building.order().equals(order)) return err(Admission.DUPLICATE_ORDER);
            if (building.dimension().equals(dimension)
                    && building.bounds().intersects(requirements.plan().geometry().bounds())) {
                return err(Admission.OVERLAPPING_PLAN);
            }
        }
        int free = -1;
        for (int slot = 0; slot < CAPACITY; slot++) {
            var claim = claims[slot];
            if (claim == null) {
                if (free < 0) free = slot;
            } else if (claim.worker().equals(worker)) {
                return err(Admission.WORKER_BUSY);
            } else if (claim.dimension().equals(dimension)
                    && claim.requirements().plan().geometry().bounds()
                            .intersects(requirements.plan().geometry().bounds())) {
                return err(Admission.OVERLAPPING_PLAN);
            }
        }
        return free < 0 ? err(Admission.CAPACITY) : ok(free);
    }

    private Result<ShelterConstructionOrder.Progress, Failure> reserveInSlot(int free, UUID order,
            UUID settlement, UUID worker, Revision approval, NamespacedId dimension,
            ShelterMaterialRequirements requirements, PlacementMaterialAvailability.Reader stock, int verified) {
        busy = true;
        try {
            // Cold bounded reconstruction; no world reads while computing the suffix.
            var needed = new TreeMap<NamespacedId, Integer>();
            for (int i = verified; i < requirements.plan().cellCount(); i++) {
                requirements.costAt(i).inspect(cost -> needed.merge(cost.item(), cost.itemsPerCell(), Integer::sum));
            }
            var suffix = new ArrayList<PlacementMaterialDemand.ItemCount>(needed.size());
            needed.forEach((item, count) -> suffix.add(new PlacementMaterialDemand.ItemCount(item, count)));
            var availability = PlacementMaterialAvailability.compare(suffix, item ->
                    requireNonNull(stock.available(item)).map(count -> count < 0 ? count
                            : Math.max(0, count - reserved(item))));
            if (availability.isErr()) return err(new StockRejected(availability.err().toOptional().orElseThrow()));
            for (var line : availability.ok().toOptional().orElseThrow()) {
                if (line.missing() != 0) return err(new Shortage(line));
            }
            var construction = new ShelterConstructionOrder(order, settlement, worker, approval,
                    requirements.plan(), verified);
            var demand = requirements.demand();
            for (int i = 0; i < demand.size(); i++) {
                remaining.set(offset(free, i), needed.getOrDefault(demand.get(i).item(), 0));
            }
            claims[free] = new Claim(order, worker, dimension, requirements, construction);
            return ok(construction.progress());
        } finally {
            busy = false;
        }
    }

    public Option<ShelterConstructionOrder.Progress> progress(UUID order) {
        checkOpen();
        int slot = find(requireNonNull(order));
        return slot < 0 ? none() : some(claims[slot].construction().progress());
    }

    public record PendingStep(ShelterConstructionOrder.Step step, Option<PlacementMaterialDemand.Cost> cost) {}

    /** Immutable movement proposal bound to the exact live order cursor, not a placement hold. */
    public record RoutingTarget(PendingStep pending, Cuboid footprint) {}

    /**
     * Read the next cell before the worker reaches it, without a fake standing
     * position, stock debit or native call. The host must authenticate the
     * current settlement/approval and revalidate the proposal after movement.
     */
    public Result<RoutingTarget, Failure> routingTarget(UUID order, UUID worker, Revision approval,
            NamespacedId dimension) {
        checkOpen();
        requireNonNull(order);
        requireNonNull(worker);
        requireNonNull(approval);
        requireNonNull(dimension);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = find(order);
        if (slot < 0) return err(Admission.UNKNOWN_ORDER);
        var claim = claims[slot];
        if (!dimension.equals(claim.dimension())) return err(Admission.STALE_PREVIEW);
        return claim.construction().nextForRouting(worker, approval).<Failure>mapErr(StepRejected::new)
                .map(step -> new RoutingTarget(new PendingStep(step, claim.requirements().costAt(step.index())),
                        claim.requirements().plan().bounds()));
    }

    /** Require the exact archived layout and costs before a selected approach can be routed. */
    Result<RoutingTarget, Failure> routingTarget(ShelterPlacementJournal.SavedPlan approved) {
        requireNonNull(approved);
        return routingTarget(approved.order(), approved.worker(), approved.approval(), approved.dimension())
                .andThen(target -> {
                    var requirements = claims[find(approved.order())].requirements();
                    return requirements.samePlan(approved.requirements()) ? ok(target) : err(Admission.STALE_PREVIEW);
                });
    }

    /**
     * Revalidate a route's exact cell, cost and approved footprint at the
     * actual committed standing position. No stock debit, placement hold or
     * world access. The caller still verifies physical support and occupancy.
     */
    public Result<PendingStep, Failure> arrivedAtWork(RoutingTarget expected, UUID worker,
            Revision approval, NamespacedId dimension, BlockPoint standing) {
        requireNonNull(expected);
        requireNonNull(standing);
        var order = expected.pending().step().order();
        return routingTarget(order, worker, approval, dimension).andThen(current -> {
            if (!expected.equals(current)) return err(Admission.STALE_PREVIEW);
            return preview(order, worker, approval, standing);
        });
    }

    /**
     * Detached logical evidence for the host's checkpoint writer. The exact
     * intent identifies the approved cell and debit; progress includes the
     * final completed cursor even after its active claim has been retired.
     * This is not a full settlement archive or proof of native durability.
     */
    public record AppliedCheckpoint(ShelterPlacementIntent intent, ShelterConstructionOrder.Progress progress) {}

    /**
     * Hold the entire logical stock domain across asynchronous journal I/O.
     * The owner must acquire before scheduling persistence and retain the hold
     * until a proven no-effect or durable applied outcome and journal removal.
     * The token is not transferable and never grants native write authority.
     */
    public Result<PlacementHold, Failure> holdPlacement(PendingStep expected, UUID actor,
            Revision approval, BlockPoint standing) {
        requireNonNull(expected);
        var current = preview(expected.step().order(), actor, approval, standing);
        if (current.isErr()) {
            return err(current.err().toOptional().orElseThrow());
        }
        if (!expected.equals(current.ok().toOptional().orElseThrow())) {
            return err(Admission.STALE_PREVIEW);
        }
        placement = new PlacementHold(expected);
        return ok(placement);
    }

    /**
     * Bind a new protocol ticket to the held exact intent. The caller must
     * establish exclusive journal-path ownership and absence of an unresolved
     * record before invoking this method. The hold owns the protocol thereafter.
     */
    public Result<PlacementHold, Failure> holdJournalPlacement(PendingStep expected,
            ShelterPlacementIntent intent, NamespacedId dimension, UUID actor,
            Revision approval, BlockPoint standing) {
        requireNonNull(intent);
        if (!intent.matches(expected, dimension)) {
            return err(Admission.STALE_PREVIEW);
        }
        return holdPlacement(expected, actor, approval, standing).andThen(hold -> {
            var claim = claims[find(expected.step().order())];
            if (!claim.dimension().equals(dimension)) {
                placement = null;
                return err(Admission.STALE_PREVIEW);
            }
            hold.protocol = new ShelterPlacementProtocol();
            hold.ticket = hold.protocol.begin(intent).ok().toOptional().orElseThrow();
            return ok(hold);
        });
    }

    /**
     * Read the authoritative phase of an exact active journal hold on its
     * owner thread. A server coordinator uses this to distinguish retryable
     * admission refusal, pending persistence and terminal uncertainty without
     * repeating a native callback. Released, foreign and ordinary holds are
     * stale; the release acknowledgement itself is the evidence of RELEASED.
     * Reentrant inspection during a native or stock callback is refused.
     */
    public Result<ShelterPlacementProtocol.Phase, Failure> journalPhase(PlacementHold hold) {
        checkOpen();
        requireNonNull(hold);
        if (busy) {
            return err(Admission.BUSY);
        }
        if (placement != hold || hold.protocol == null) {
            return err(Admission.STALE_PREVIEW);
        }
        return hold.protocol.phase(hold.ticket).<Failure>mapErr(JournalRejected::new);
    }

    /**
     * Capture the immutable applied-step checkpoint while the domain is held.
     * The owner may pass this detached value to a persistence worker. Neither
     * an unapplied intent nor a quarantined placement can produce a checkpoint.
     */
    public Result<AppliedCheckpoint, Failure> journalCheckpoint(PlacementHold hold) {
        checkOpen();
        requireNonNull(hold);
        if (busy) {
            return err(Admission.BUSY);
        }
        if (placement != hold || hold.protocol == null) {
            return err(Admission.STALE_PREVIEW);
        }
        var phase = hold.protocol.phase(hold.ticket).ok().toOptional().orElseThrow();
        if (phase != ShelterPlacementProtocol.Phase.CHECKPOINT_PENDING) {
            return err(new JournalRejected(phase == ShelterPlacementProtocol.Phase.QUARANTINED
                    ? ShelterPlacementProtocol.Failure.QUARANTINED : ShelterPlacementProtocol.Failure.INVALID_PHASE));
        }
        return ok(hold.checkpoint);
    }

    /**
     * Trusted host notifications only. Mutation outcomes are emitted only
     * by advanceJournalPlacement. CHECKPOINT_SAVED confirms that the physical
     * effects and provisional logical progress are durably persisted.
     * An unresolved or ambiguous journal retains the entire logical hold.
     */
    public Result<ShelterPlacementProtocol.Phase, Failure> acknowledgeJournal(PlacementHold hold,
            ShelterPlacementProtocol.Event event) {
        checkOpen();
        requireNonNull(hold);
        requireNonNull(event);
        if (busy) {
            return err(Admission.BUSY);
        }
        if (placement != hold || hold.protocol == null) {
            return err(Admission.STALE_PREVIEW);
        }
        switch (event) {
            case JOURNAL_SAVED, ABORT_BEFORE_WRITE, CHECKPOINT_SAVED, JOURNAL_REMOVED, UNCERTAIN -> {
                return hold.protocol.acknowledge(hold.ticket, event).<Failure>mapErr(JournalRejected::new)
                        .inspect(phase -> {
                            if (phase == ShelterPlacementProtocol.Phase.RELEASED) {
                                placement = null;
                            }
                        });
            }
            default -> {
                return err(new JournalRejected(ShelterPlacementProtocol.Failure.INVALID_PHASE));
            }
        }
    }

    /**
     * Perform one native mutation after intent persistence. A successful
     * result updates provisional in-memory progress and claims; the domain
     * stays exclusively held until the host separately acknowledges the
     * durable world/inventory/logical checkpoint and journal removal.
     * No disk I/O, scheduling or native mutation is performed by this class.
     */
    public Result<ShelterConstructionOrder.Progress, Failure> advanceJournalPlacement(PlacementHold hold,
            UUID actor, Revision approval, BlockPoint standing, NativePlacement committer) {
        checkOpen();
        requireNonNull(hold);
        requireNonNull(committer);
        if (busy) {
            return err(Admission.BUSY);
        }
        if (placement != hold || hold.protocol == null) {
            return err(Admission.STALE_PREVIEW);
        }
        var phase = hold.protocol.phase(hold.ticket).ok().toOptional().orElseThrow();
        if (phase != ShelterPlacementProtocol.Phase.READY) {
            return err(new JournalRejected(phase == ShelterPlacementProtocol.Phase.QUARANTINED
                    ? ShelterPlacementProtocol.Failure.QUARANTINED : ShelterPlacementProtocol.Failure.INVALID_PHASE));
        }
        try {
            var result = advanceHeldInternal(hold, actor, approval, standing, (step, cost) -> {
                journalEvent(hold, ShelterPlacementProtocol.Event.START_MUTATION);
                // The private adapter publishes only provisional in-memory progress.
                // Exclusive domain ownership prevents subsequent use until durable acknowledgement.
                return switch (requireNonNull(committer.apply(hold.ticket.intent(), new PendingStep(step, cost)))) {
                    case APPLIED -> ShelterConstructionOrder.Outcome.COMMITTED;
                    case NO_EFFECT -> ShelterConstructionOrder.Outcome.BLOCKED;
                    case UNCERTAIN -> ShelterConstructionOrder.Outcome.UNCERTAIN;
                };
            });
            if (hold.protocol.phase(hold.ticket).ok().toOptional().orElseThrow()
                    == ShelterPlacementProtocol.Phase.MUTATING) {
                if (result.isErr()) {
                    journalEvent(hold, ShelterPlacementProtocol.Event.UNCERTAIN);
                } else if (result.ok().toOptional().orElseThrow().status() == ShelterConstructionOrder.Status.BLOCKED) {
                    journalEvent(hold, ShelterPlacementProtocol.Event.NATIVE_NO_EFFECT);
                } else {
                    hold.checkpoint = new AppliedCheckpoint(hold.ticket.intent(), result.ok().toOptional().orElseThrow());
                    journalEvent(hold, ShelterPlacementProtocol.Event.NATIVE_APPLIED);
                }
            }
            return result;
        } catch (RuntimeException | Error failure) {
            journalEvent(hold, ShelterPlacementProtocol.Event.UNCERTAIN);
            throw failure;
        }
    }

    private static void journalEvent(PlacementHold hold, ShelterPlacementProtocol.Event event) {
        hold.protocol.acknowledge(hold.ticket, event).ok().toOptional().orElseThrow();
    }

    /**
     * Host acknowledgement after journal persistence and fresh native admission.
     * At most one attempt is admitted per hold. Even an ordinary blocked
     * result retains the hold until the host removes the journal safely.
     * The existing synchronous committer durability contract still applies.
     */
    public Result<ShelterConstructionOrder.Progress, Failure> advanceHeld(PlacementHold hold,
            UUID actor, Revision approval, BlockPoint standing, Committer committer) {
        checkOpen();
        requireNonNull(hold);
        if (hold.protocol != null) {
            return err(Admission.STALE_PREVIEW);
        }
        return advanceHeldInternal(hold, actor, approval, standing, committer);
    }

    private Result<ShelterConstructionOrder.Progress, Failure> advanceHeldInternal(PlacementHold hold,
            UUID actor, Revision approval, BlockPoint standing, Committer committer) {
        checkOpen();
        requireNonNull(hold);
        requireNonNull(committer);
        if (busy) {
            return err(Admission.BUSY);
        }
        if (placement != hold || hold.attempted) {
            return err(Admission.STALE_PREVIEW);
        }
        // No callback can run in the gap between owner-confined admission and advance.
        placement = null;
        try {
            var current = preview(hold.expected.step().order(), actor, approval, standing);
            if (current.isErr()) {
                return err(current.err().toOptional().orElseThrow());
            }
            // Exact step identity was checked when acquiring the hold. Since
            // then, domain exclusion has prevented any replacement or advance.
            // Preview above rechecks the actor, approval and current reach.
            hold.attempted = true;
            return advance(hold.expected.step().order(), actor, approval, standing, committer);
        } finally {
            placement = hold;
        }
    }

    /**
     * Release only after trusted host reconciliation and journal removal.
     * In particular, an uncertain outcome cannot release this hold.
     * There is intentionally no automatic unlock on timeout or exception.
     */
    public Result<Boolean, Failure> releasePlacement(PlacementHold hold) {
        checkOpen();
        requireNonNull(hold);
        if (busy) {
            return err(Admission.BUSY);
        }
        if (placement != hold || hold.protocol != null) {
            return err(Admission.STALE_PREVIEW);
        }
        var progress = progress(hold.expected.step().order());
        if (progress.isSomeAnd(value -> value.status() == ShelterConstructionOrder.Status.UNCERTAIN)) {
            return err(Admission.UNCERTAIN);
        }
        placement = null;
        return ok(true);
    }

    /** Read-only proposal; no mutation, claim debit, or physical inventory lock. */
    public Result<PendingStep, Failure> preview(UUID order, UUID actor, Revision approval, BlockPoint standing) {
        checkOpen();
        requireNonNull(order);
        requireNonNull(actor);
        requireNonNull(approval);
        requireNonNull(standing);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = find(order);
        if (slot < 0) return err(Admission.UNKNOWN_ORDER);
        var claim = claims[slot];
        return claim.construction().preview(actor, approval, standing).<Failure>mapErr(StepRejected::new)
                .map(step -> new PendingStep(step, claim.requirements().costAt(step.index())));
    }

    /**
     * Execute only the exact previously prepared logical step and frozen cost.
     * The owner must still revalidate native state and durability in the committer.
     * Rejection leaves progress and claims unchanged and never invokes the committer.
     */
    public Result<ShelterConstructionOrder.Progress, Failure> advancePrepared(PendingStep expected,
            UUID actor, Revision approval, BlockPoint standing, Committer committer) {
        requireNonNull(expected);
        requireNonNull(committer);
        var order = expected.step().order();
        var current = preview(order, actor, approval, standing);
        if (current.isErr()) return err(current.err().toOptional().orElseThrow());
        if (!expected.equals(current.ok().toOptional().orElseThrow())) return err(Admission.STALE_PREVIEW);
        // Owner confinement and absence of external callbacks between the check
        // and advance prevent another logical step from replacing this proposal.
        return advance(order, actor, approval, standing, committer);
    }

    public Result<ShelterConstructionOrder.Progress, Failure> advance(UUID order, UUID actor,
            Revision approval, BlockPoint standing, Committer committer) {
        checkOpen();
        requireNonNull(order);
        requireNonNull(actor);
        requireNonNull(approval);
        requireNonNull(standing);
        requireNonNull(committer);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = find(order);
        if (slot < 0) return err(Admission.UNKNOWN_ORDER);
        var claim = claims[slot];
        busy = true;
        try {
            var result = claim.construction().advance(actor, approval, standing, step ->
                    commitCell(slot, claim, step, committer)).<Failure>mapErr(StepRejected::new);
            result.inspect(progress -> {
                if (progress.status() == ShelterConstructionOrder.Status.COMPLETE) claims[slot] = null;
            });
            return result;
        } finally {
            busy = false;
        }
    }

    private ShelterConstructionOrder.Outcome commitCell(int slot, Claim claim,
            ShelterConstructionOrder.Step step, Committer committer) {
        var cost = claim.requirements().costAt(step.index());
        if (cost.isNone()) return committer.commit(step, cost);
        var value = cost.toOptional().orElseThrow();
        var demand = claim.requirements().demand();
        // The resolver built the demand and per-block costs together; this lookup
        // is bounded by the maximum twelve distinct shelter palette entries.
        int item = 0;
        while (!demand.get(item).item().equals(value.item())) item++;
        int index = offset(slot, item);
        int count = remaining.get(index);
        int after = subtractClaim(count, value.itemsPerCell());
        var outcome = requireNonNull(committer.commit(step, cost));
        if (outcome == ShelterConstructionOrder.Outcome.COMMITTED) {
            remaining.set(index, after);
        }
        return outcome;
    }

    static int subtractClaim(int remaining, int cost) {
        if (cost <= 0 || remaining < cost) throw new IllegalStateException("Invalid construction claim debit");
        return remaining - cost;
    }

    public Result<ShelterConstructionOrder.Progress, Failure> cancel(UUID order) {
        checkOpen();
        requireNonNull(order);
        if (busy || placement != null) return err(Admission.BUSY);
        int slot = find(order);
        if (slot < 0) return err(Admission.UNKNOWN_ORDER);
        var construction = claims[slot].construction();
        if (!construction.cancel()) return err(Admission.UNCERTAIN);
        claims[slot] = null;
        return ok(construction.progress());
    }

    /** Shutdown only: host must quiesce work and persist/reconcile uncertain
     * effects before discarding the domain. No inventory refunds are performed. */
    @Override
    public void close() {
        scope.state(); // owner check even after close
        if (busy) throw new IllegalStateException("Cannot close during a reservation callback");
        scope.close();
        placement = null;
        java.util.Arrays.fill(claims, null);
        java.util.Arrays.fill(scaffoldStocks, null);
        completedFootprints = List.of();
    }
}
