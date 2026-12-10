package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Owner-side lifecycle of one stock domain's active journal transaction.
 * The host owns the reservation domain, physical exclusion and trusted
 * persistence port. This session never closes those resources or grants
 * native authority. A quarantined transaction is deliberately retained.
 */
public final class ShelterPlacementSession {
    private record Active(ShelterPlacementDispatch dispatch, ShelterPlacementIo io) {}

    private final Thread owner = Thread.currentThread();
    private final ShelterWorkReservations work;
    private Active active;
    private boolean stopping;

    public ShelterPlacementSession(ShelterWorkReservations work) {
        this.work = requireNonNull(work);
    }

    /** At most one active placement; no queued order or implicit replay. */
    public Result<Boolean, ShelterWorkReservations.Failure> begin(
            ShelterWorkReservations.PendingStep expected, ShelterPlacementIntent intent,
            NamespacedId dimension, UUID actor, Revision approval, BlockPoint standing,
            ShelterPlacementIo.Writer writer) {
        checkOwner();
        requireNonNull(writer);
        if (stopping || active != null) {
            return err(ShelterWorkReservations.Admission.BUSY);
        }
        return ShelterPlacementDispatch.begin(work, expected, intent, dimension, actor, approval, standing)
                .map(dispatch -> {
                    active = new Active(dispatch, new ShelterPlacementIo(dispatch, writer));
                    return true;
                });
    }

    /** One nonblocking persistence action. Native execution is separately admitted. */
    public Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> tick() {
        checkOwner();
        if (active == null) {
            return ok(none());
        }
        return observe(stopping ? active.io().stopTick() : active.io().tick());
    }

    public Result<ShelterConstructionOrder.Progress, ShelterWorkReservations.Failure> advance(
            UUID actor, Revision approval, BlockPoint standing, ShelterWorkReservations.NativePlacement nativePlacement) {
        checkOwner();
        if (stopping) {
            return err(ShelterWorkReservations.Admission.BUSY);
        }
        if (active == null) {
            return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
        }
        return active.dispatch().advance(actor, approval, standing, nativePlacement);
    }

    /**
     * Owner-only snapshot for an independent save proof. The caller must
     * establish actual native and logical durability before acknowledging it.
     * This read neither submits I/O nor changes the transaction phase.
     */
    public Result<ShelterWorkReservations.AppliedCheckpoint, ShelterWorkReservations.Failure> checkpoint() {
        checkOwner();
        if (active == null) {
            return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
        }
        return active.dispatch().checkpoint();
    }

    /** Sticky stop; a reentrant native callback may not start shutdown. */
    public Result<Boolean, ShelterWorkReservations.Failure> beginStop() {
        checkOwner();
        if (active == null) {
            stopping = true;
            return ok(true);
        }
        return active.dispatch().beginStop().map(phase -> {
            stopping = true;
            return true;
        });
    }

    /** Only the shutdown path may block waiting for an already submitted write. */
    public Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> awaitPending() {
        checkOwner();
        if (!stopping) {
            return err(ShelterWorkReservations.Admission.BUSY);
        }
        if (active == null) {
            return ok(none());
        }
        return observe(active.io().awaitPending());
    }

    private Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> observe(
            Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> result) {
        return result.inspect(phase -> {
            if (phase.isSomeAnd(value -> value == ShelterPlacementProtocol.Phase.RELEASED)) {
                active = null;
            }
        });
    }

    /** No active hold remains. Quarantine is not a clean stop. */
    public boolean stopped() {
        checkOwner();
        return stopping && active == null;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Shelter placement session belongs to another thread");
        }
    }
}
