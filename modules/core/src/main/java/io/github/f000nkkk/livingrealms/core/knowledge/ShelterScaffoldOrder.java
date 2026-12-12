package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.util.HashSet;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Cold immutable scaffold-order descriptor. The trusted owner must authenticate
 * the complete selected schedule, exclude competing claims, own the durable
 * progress cursor, and distinguish its own physical blocks from foreign ones.
 * A decision is not a native permit, stock hold, or acknowledgement.
 */
public final class ShelterScaffoldOrder {
    public record Identity(UUID order, UUID settlement, UUID worker, Revision approval, NamespacedId dimension) {}
    public record Progress(int installed, boolean permanentComplete, int removed) {}
    public enum Observation { ABSENT, OWNED, FOREIGN, UNKNOWN }
    public enum Failure { INVALID_SCHEDULE, STALE_ORDER, INVALID_PROGRESS, UNVERIFIED, STOCK_SHORTAGE, STALE_CHECKPOINT, INVALID_CONFIRMATION }
    public enum Kind { INSTALL, REPAIR, BUILD, REMOVE, ACKNOWLEDGE_ABSENT, COMPLETE }
    public record Decision(Kind kind, Option<ShelterBuildSite.SupportAction> target) {}

    @FunctionalInterface
    public interface Reader {
        /** OWNED requires independently authenticated ownership, not merely a matching block type. */
        Observation read(BlockPoint point);
    }

    private final Identity identity;
    private final ShelterBuildSite.Schedule schedule;
    private final BlockPoint refuge;

    private ShelterScaffoldOrder(Identity identity, ShelterBuildSite.Schedule schedule, BlockPoint refuge) {
        this.identity = identity;
        this.schedule = schedule;
        this.refuge = refuge;
    }

    /** At most sixteen immutable support entries; no population store or tick scratch. */
    public static Result<ShelterScaffoldOrder, Failure> bind(ShelterPlacementJournal.SavedPlan approved,
            BlockPoint refuge, Cuboid territory, ShelterBuildSite.Schedule schedule) {
        requireNonNull(approved);
        requireNonNull(refuge);
        requireNonNull(territory);
        requireNonNull(schedule);
        var bounds = approved.requirements().plan().bounds();
        int count = schedule.install().size();
        if (count == 0 || count > ShelterBuildSite.MAX_TEMPORARY_SUPPORTS
                || schedule.remove().size() != count || !territory.contains(bounds.min())
                || !territory.contains(bounds.max()) || !territory.contains(refuge)) {
            return err(Failure.INVALID_SCHEDULE);
        }
        try {
            ShelterPlacementJournal.validateSchedule(approved,
                    new ShelterPlacementJournal.SavedSchedule(refuge, schedule.permanent()));
        } catch (IOException | IllegalArgumentException rejected) {
            return err(Failure.INVALID_SCHEDULE);
        }
        var unique = new HashSet<BlockPoint>(count);
        for (int i = 0; i < count; i++) {
            var install = schedule.install().get(i);
            var remove = schedule.remove().get(count - 1 - i);
            var point = requireNonNull(install.point());
            if (!point.equals(remove.point()) || !unique.add(point) || bounds.contains(point)
                    || !territory.contains(point) || !validStance(territory, install)
                    || !validStance(territory, remove)) return err(Failure.INVALID_SCHEDULE);
        }
        return ok(new ShelterScaffoldOrder(new Identity(approved.order(), approved.settlement(),
                approved.worker(), approved.approval(), approved.dimension()), schedule, refuge));
    }

    private static boolean validStance(Cuboid territory, ShelterBuildSite.SupportAction action) {
        var feet = requireNonNull(action.stance());
        var point = action.point();
        long distance = Math.abs((long) feet.x() - point.x()) + Math.abs((long) feet.y() - point.y())
                + Math.abs((long) feet.z() - point.z());
        return territory.contains(feet) && feet.y() > territory.min().y() && feet.y() < territory.max().y()
                && distance <= ShelterConstructionOrder.MAX_REACH && !feet.equals(point)
                && !new BlockPoint(feet.x(), feet.y() + 1, feet.z()).equals(point);
    }

    public Identity identity() { return identity; }
    public BlockPoint refuge() { return refuge; }
    ShelterBuildSite.Schedule schedule() { return schedule; }
    public int supportCount() { return schedule.install().size(); }

    /**
     * Read-only next-action proposal. Recheck the whole small support set
     * before building; a broken, still-required section takes precedence.
     * During cleanup never repair a missing section. The host must replan or
     * revalidate the physical route, actual reach, stock and safe egress.
     * Cursor advancement requires a separate durable acknowledgement.
     */
    public Result<Decision, Failure> next(Identity current, Progress progress, int available, Reader reader) {
        requireNonNull(current);
        requireNonNull(progress);
        requireNonNull(reader);
        if (!identity.equals(current)) return err(Failure.STALE_ORDER);
        int size = schedule.install().size();
        if (progress.installed() < 0 || progress.installed() > size || progress.removed() < 0
                || progress.removed() > size || available < 0
                || (progress.permanentComplete() && progress.installed() != size)
                || (!progress.permanentComplete() && progress.removed() != 0)) return err(Failure.INVALID_PROGRESS);
        if (progress.permanentComplete()) {
            if (progress.removed() == size) return ok(new Decision(Kind.COMPLETE, none()));
            var action = schedule.remove().get(progress.removed());
            return switch (requireNonNull(reader.read(action.point()))) {
                case OWNED -> ok(new Decision(Kind.REMOVE, some(action)));
                case ABSENT -> ok(new Decision(Kind.ACKNOWLEDGE_ABSENT, some(action)));
                case FOREIGN, UNKNOWN -> err(Failure.UNVERIFIED);
            };
        }
        for (int i = 0; i < progress.installed(); i++) {
            var action = schedule.install().get(i);
            switch (requireNonNull(reader.read(action.point()))) {
                case OWNED -> {}
                case ABSENT -> { return supplied(Kind.REPAIR, action, available); }
                case FOREIGN, UNKNOWN -> { return err(Failure.UNVERIFIED); }
            }
        }
        if (progress.installed() == size) return ok(new Decision(Kind.BUILD, none()));
        var action = schedule.install().get(progress.installed());
        // An unacknowledged existing block is not safe to adopt or debit again.
        if (reader.read(action.point()) != Observation.ABSENT) return err(Failure.UNVERIFIED);
        return supplied(Kind.INSTALL, action, available);
    }


    /**
     * Detached checkpoint for the trusted host to persist atomically with its
     * recovery evidence. The serial changes even for a repair which leaves
     * both positional cursors unchanged. This record itself is not evidence.
     */
    public record Checkpoint(Identity identity, Progress progress, long serial) {}

    /** Host-attested durable effect, not a native observation or disk receipt. */
    public enum Confirmation { SUPPORT_PRESENT, SUPPORT_ABSENT, PERMANENT_VERIFIED }

    /** Exact proposal bound to this descriptor instance and prior checkpoint. */
    public static final class Prepared {
        private final ShelterScaffoldOrder owner;
        private final Checkpoint before;
        private final Decision decision;

        private Prepared(ShelterScaffoldOrder owner, Checkpoint before, Decision decision) {
            this.owner = owner;
            this.before = before;
            this.decision = decision;
        }

        public Decision decision() { return decision; }
    }

    /** Exact install/repair route bound to this live descriptor and cursor.
     * This is not a durable intent, stock admission or permission to write. */
    public Option<ShelterBuildSite.SupportAction> pendingInstallation(Checkpoint current, Prepared prepared) {
        requireNonNull(current);
        requireNonNull(prepared);
        if (prepared.owner != this || !prepared.before.equals(current)) return none();
        return switch (prepared.decision.kind()) {
            case INSTALL, REPAIR -> prepared.decision.target();
            default -> none();
        };
    }

    /** Prepare without changing state. The host must serialize all native work. */
    public Result<Prepared, Failure> prepare(Checkpoint current, int available, Reader reader) {
        requireNonNull(current);
        if (current.serial() < 0 || current.serial() == Long.MAX_VALUE) {
            return err(Failure.INVALID_PROGRESS);
        }
        return next(current.identity(), current.progress(), available, reader)
                .map(decision -> new Prepared(this, current, decision));
    }

    /**
     * Derive a successor only after the owner has independently verified the
     * exact effect and its durable native/stock or permanent-order evidence.
     * The owner must compare and persist against its actual current checkpoint,
     * retain exclusion until publication, and reconcile uncertain writes.
     * This pure operation neither mutates the world nor persists a checkpoint.
     */
    public Result<Checkpoint, Failure> confirm(Checkpoint current, Prepared prepared, Confirmation evidence) {
        requireNonNull(current);
        requireNonNull(prepared);
        requireNonNull(evidence);
        if (prepared.owner != this || !prepared.before.equals(current)) {
            return err(Failure.STALE_CHECKPOINT);
        }
        var progress = current.progress();
        var decision = prepared.decision;
        Progress after;
        switch (decision.kind()) {
            case INSTALL -> {
                if (evidence != Confirmation.SUPPORT_PRESENT) return err(Failure.INVALID_CONFIRMATION);
                after = new Progress(progress.installed() + 1, false, 0);
            }
            case REPAIR -> {
                if (evidence != Confirmation.SUPPORT_PRESENT) return err(Failure.INVALID_CONFIRMATION);
                after = progress;
            }
            case BUILD -> {
                if (evidence != Confirmation.PERMANENT_VERIFIED) return err(Failure.INVALID_CONFIRMATION);
                after = new Progress(progress.installed(), true, 0);
            }
            case REMOVE, ACKNOWLEDGE_ABSENT -> {
                if (evidence != Confirmation.SUPPORT_ABSENT) return err(Failure.INVALID_CONFIRMATION);
                after = new Progress(progress.installed(), true, progress.removed() + 1);
            }
            case COMPLETE -> { return err(Failure.INVALID_CONFIRMATION); }
            default -> throw new IllegalStateException("Unknown scaffold action");
        }
        return ok(new Checkpoint(identity, after, current.serial() + 1));
    }

    private static Result<Decision, Failure> supplied(Kind kind, ShelterBuildSite.SupportAction action, int available) {
        return available == 0 ? err(Failure.STOCK_SHORTAGE) : ok(new Decision(kind, some(action)));
    }
}
