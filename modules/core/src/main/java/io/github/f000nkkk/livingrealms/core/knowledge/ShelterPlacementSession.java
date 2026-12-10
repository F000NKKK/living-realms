package io.github.f000nkkk.livingrealms.core.knowledge;

import java.nio.file.Path;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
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
 * Owner-side lifecycle of one stock domain's active journal transaction.
 * The host owns the reservation domain, physical exclusion and trusted
 * persistence port. This session never closes those resources or grants
 * native authority. A quarantined transaction is deliberately retained.
 */
public final class ShelterPlacementSession {
    private record Active(ShelterPlacementDispatch dispatch, ShelterPlacementIo io, Option<SaveProof> proof) {}

    /** One transaction only; reference identity prevents stale or reconstructed acknowledgements. */
    private static final class SaveProof implements ShelterPlacementDurability.CheckpointProof {
        private volatile ShelterWorkReservations.AppliedCheckpoint saved;

        @Override
        public boolean confirmed(ShelterWorkReservations.AppliedCheckpoint checkpoint) {
            return saved == checkpoint;
        }

        void publish(ShelterWorkReservations.AppliedCheckpoint checkpoint) {
            saved = checkpoint;
        }
    }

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
                    active = new Active(dispatch, new ShelterPlacementIo(dispatch, writer), none());
                    return true;
                });
    }

    /**
     * File-backed admission with a fresh, private save proof per transaction.
     * The owner must authenticate the plan, predecessor, paths and physical
     * exclusion. No checkpoint I/O is submitted until confirmSaved succeeds.
     */
    public Result<Boolean, ShelterWorkReservations.Failure> beginFileBacked(
            ShelterWorkReservations.PendingStep expected, ShelterPlacementIntent intent,
            NamespacedId dimension, UUID actor, Revision approval, BlockPoint standing,
            Path pendingPath, Path receiptPath, ShelterPlacementJournal.SavedPlan approved,
            Option<ShelterWorkReservations.AppliedCheckpoint> previous) {
        checkOwner();
        return beginFileBacked(expected, intent, dimension, actor, approval, standing,
                pendingPath, receiptPath, approved, previous, ShelterPlacementSession::directoryDurability);
    }

    @FunctionalInterface
    interface DurabilityFactory {
        ShelterPlacementFiles.Durability create(Path pending, Path receipt,
                ShelterPlacementDurability.CheckpointProof proof);
    }

    private static ShelterPlacementFiles.Durability directoryDurability(Path pending, Path receipt,
            ShelterPlacementDurability.CheckpointProof proof) {
        return new ShelterPlacementDurability(pending, receipt, proof);
    }

    Result<Boolean, ShelterWorkReservations.Failure> beginFileBacked(
            ShelterWorkReservations.PendingStep expected, ShelterPlacementIntent intent,
            NamespacedId dimension, UUID actor, Revision approval, BlockPoint standing,
            Path pendingPath, Path receiptPath, ShelterPlacementJournal.SavedPlan approved,
            Option<ShelterWorkReservations.AppliedCheckpoint> previous, DurabilityFactory factory) {
        checkOwner();
        if (stopping || active != null) {
            return err(ShelterWorkReservations.Admission.BUSY);
        }
        var proof = new SaveProof();
        var writer = new ShelterPlacementFiles(pendingPath, receiptPath, approved, intent, previous,
                factory.create(pendingPath, receiptPath, proof));
        return ShelterPlacementDispatch.begin(work, expected, intent, dimension, actor, approval, standing,
                proof::confirmed).map(dispatch -> {
                    active = new Active(dispatch, new ShelterPlacementIo(dispatch, writer), some(proof));
                    return true;
                });
    }

    /**
     * Trusted owner notification after actual physical and logical durability
     * is independently established. The host must also obtain a fresh observation
     * of the exact target and source slot under its still-held exclusion.
     * Only the live checkpoint, complete physical/logical save coverage and
     * matching applied state may be published.
     * Observation equality alone does not establish save durability or authorship.
     * May be called during orderly stop to finish an already applied step.
     */
    public Result<Boolean, ShelterWorkReservations.Failure> confirmSaved(
            ShelterWorkReservations.AppliedCheckpoint checkpoint,
            Option<ShelterPlacementIntent.Observation> observation,
            ShelterPlacementSaveCoverage coverage) {
        checkOwner();
        requireNonNull(observation);
        requireNonNull(coverage);
        return unconfirmed(checkpoint).andThen(proof -> {
            if (!coverage.covers(checkpoint)
                    || checkpoint.intent().classify(observation) != ShelterPlacementIntent.Recovery.APPLIED) {
                return err(ShelterWorkReservations.Admission.UNCERTAIN);
            }
            proof.publish(checkpoint);
            return ok(true);
        });
    }

    /**
     * Definitive failure/ambiguity reported by the trusted save authority.
     * Unlike waiting for an observation, this permanently quarantines the
     * exact unconfirmed placement. Never issue a receipt, retry or refund.
     */
    public Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> failSaved(
            ShelterWorkReservations.AppliedCheckpoint checkpoint) {
        checkOwner();
        return unconfirmed(checkpoint).andThen(proof -> active.dispatch().failCheckpointSave());
    }

    private Result<SaveProof, ShelterWorkReservations.Failure> unconfirmed(
            ShelterWorkReservations.AppliedCheckpoint checkpoint) {
        requireNonNull(checkpoint);
        if (active == null || active.proof().isNone()) {
            return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
        }
        return active.dispatch().checkpoint().andThen(current -> {
            if (current != checkpoint) {
                return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
            }
            var proof = active.proof().toOptional().orElseThrow();
            if (proof.confirmed(current)) {
                return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
            }
            return ok(proof);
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
