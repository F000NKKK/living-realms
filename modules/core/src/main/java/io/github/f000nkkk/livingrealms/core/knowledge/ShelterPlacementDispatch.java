package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;
import java.util.function.Predicate;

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
 * Owner-thread dispatch for one journal-bound native placement. Only detached
 * immutable requests leave the owner thread; the host returns the exact
 * request reference with its trusted durability outcome. No executor, disk
 * access, native authority or automatic retries are provided here.
 */
public final class ShelterPlacementDispatch {
    public sealed interface Request permits SaveIntent, SaveCheckpoint, RemoveIntent {}
    public record SaveIntent(ShelterPlacementIntent intent) implements Request {}
    public record SaveCheckpoint(ShelterWorkReservations.AppliedCheckpoint checkpoint) implements Request {}
    public record RemoveIntent(ShelterPlacementIntent intent) implements Request {}

    public enum Persistence { DURABLE, UNCERTAIN }

    private final ShelterWorkReservations work;
    private final ShelterWorkReservations.PlacementHold hold;
    private final ShelterPlacementIntent intent;
    private final Predicate<ShelterWorkReservations.AppliedCheckpoint> checkpointAdmission;
    private Request pending;
    private boolean stopping;

    private ShelterPlacementDispatch(ShelterWorkReservations work,
            ShelterWorkReservations.PlacementHold hold, ShelterPlacementIntent intent,
            Predicate<ShelterWorkReservations.AppliedCheckpoint> checkpointAdmission) {
        this.work = work;
        this.hold = hold;
        this.intent = intent;
        this.checkpointAdmission = checkpointAdmission;
    }

    /** The host must already own the exclusive journal path and physical domain. */
    public static Result<ShelterPlacementDispatch, ShelterWorkReservations.Failure> begin(
            ShelterWorkReservations work, ShelterWorkReservations.PendingStep expected,
            ShelterPlacementIntent intent, NamespacedId dimension, UUID actor, Revision approval, BlockPoint standing) {
        return begin(work, expected, intent, dimension, actor, approval, standing, checkpoint -> true);
    }

    /** Internal gate must be a nonblocking, side-effect-free detached proof read. */
    static Result<ShelterPlacementDispatch, ShelterWorkReservations.Failure> begin(
            ShelterWorkReservations work, ShelterWorkReservations.PendingStep expected,
            ShelterPlacementIntent intent, NamespacedId dimension, UUID actor, Revision approval, BlockPoint standing,
            Predicate<ShelterWorkReservations.AppliedCheckpoint> checkpointAdmission) {
        requireNonNull(checkpointAdmission);
        return requireNonNull(work).holdJournalPlacement(expected, intent, dimension, actor, approval, standing)
                .map(hold -> new ShelterPlacementDispatch(work, hold, intent, checkpointAdmission));
    }

    /**
     * Issue at most one request per persistence phase. None means no new
     * request, not that the transaction is complete. A rejected or lost
     * submission must be reported as UNCERTAIN, never silently reissued.
     */
    public Result<Option<Request>, ShelterWorkReservations.Failure> poll() {
        return work.journalPhase(hold).andThen(phase -> {
            if (pending != null) {
                return ok(none());
            }
            return switch (phase) {
                case JOURNAL_PENDING -> issue(new SaveIntent(intent));
                case CHECKPOINT_PENDING -> work.journalCheckpoint(hold)
                        .andThen(checkpoint -> checkpointAdmission.test(checkpoint)
                                ? issue(new SaveCheckpoint(checkpoint)) : ok(none()));
                case CLEAR_PENDING -> issue(new RemoveIntent(intent));
                default -> ok(none());
            };
        });
    }

    private Result<Option<Request>, ShelterWorkReservations.Failure> issue(Request request) {
        pending = request;
        return ok(some(request));
    }

    /**
     * Consume only the original outstanding request, not an equal copy or a
     * late completion. DURABLE includes all host durability prerequisites,
     * not merely successful file I/O. Any uncertain result quarantines the
     * domain. A rejected acknowledgement leaves the request outstanding.
     */
    public Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> complete(
            Request request, Persistence outcome) {
        requireNonNull(request);
        requireNonNull(outcome);
        return work.journalPhase(hold).andThen(phase -> {
            if (pending != request) {
                return err(ShelterWorkReservations.Admission.STALE_PREVIEW);
            }
            var event = outcome == Persistence.UNCERTAIN ? ShelterPlacementProtocol.Event.UNCERTAIN
                    : switch (request) {
                        case SaveIntent ignored -> ShelterPlacementProtocol.Event.JOURNAL_SAVED;
                        case SaveCheckpoint ignored -> ShelterPlacementProtocol.Event.CHECKPOINT_SAVED;
                        case RemoveIntent ignored -> ShelterPlacementProtocol.Event.JOURNAL_REMOVED;
                    };
            return work.acknowledgeJournal(hold, event).inspect(next -> pending = null);
        });
    }

    /** Read the exact applied checkpoint without issuing a persistence request. */
    Result<ShelterWorkReservations.AppliedCheckpoint, ShelterWorkReservations.Failure> checkpoint() {
        return work.journalCheckpoint(hold);
    }

    /** Only used by the session before publishing a save proof or issuing checkpoint I/O. */
    Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> failCheckpointSave() {
        return work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.UNCERTAIN);
    }

    /** Stop only an attempt for which no native mutation has started. */
    Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> requestAbortBeforeWrite() {
        return work.journalPhase(hold).andThen(phase -> switch (phase) {
            case JOURNAL_PENDING, READY -> {
                stopping = true;
                yield ok(phase);
            }
            case QUARANTINED -> err(new ShelterWorkReservations.JournalRejected(
                    ShelterPlacementProtocol.Failure.QUARANTINED));
            default -> err(new ShelterWorkReservations.JournalRejected(
                    ShelterPlacementProtocol.Failure.INVALID_PHASE));
        });
    }

    /** Sticky owner-side stop admission. Existing persistence must still be reconciled. */
    Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> beginStop() {
        return work.journalPhase(hold).inspect(phase -> stopping = true);
    }

    /** Fresh owner-thread native admission; the hold forbids premature execution. */
    public Result<ShelterConstructionOrder.Progress, ShelterWorkReservations.Failure> advance(
            UUID actor, Revision approval, BlockPoint standing, ShelterWorkReservations.NativePlacement nativePlacement) {
        if (stopping) {
            return work.journalPhase(hold).andThen(phase -> err(ShelterWorkReservations.Admission.BUSY));
        }
        return work.advanceJournalPlacement(hold, actor, approval, standing, nativePlacement);
    }

    /** Abort only after the intent is durable and before any native write. */
    public Result<ShelterPlacementProtocol.Phase, ShelterWorkReservations.Failure> abortBeforeWrite() {
        return work.acknowledgeJournal(hold, ShelterPlacementProtocol.Event.ABORT_BEFORE_WRITE);
    }
}
