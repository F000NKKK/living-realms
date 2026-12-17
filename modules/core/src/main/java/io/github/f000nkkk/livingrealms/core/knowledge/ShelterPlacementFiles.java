package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Blocking persistence port for one admitted placement. The host owns the
 * distinct, trusted, non-aliasing paths and authenticates the approved plan
 * and previous receipt. A filesystem write is not itself durable acknowledgement.
 * No mutable native state may be accessed by this worker-side adapter.
 */
public final class ShelterPlacementFiles implements ShelterPlacementIo.Writer {
    @FunctionalInterface
    public interface Durability {
        /** Force the required directory metadata after the file operation. */
        void confirm(ShelterPlacementDispatch.Request request) throws IOException;
    }

    private final Path pendingPath;
    private final Path receiptPath;
    private final ShelterPlacementJournal.SavedPlan approved;
    private final ShelterPlacementIntent intent;
    private final Option<ShelterWorkReservations.AppliedCheckpoint> previous;
    private final Predicate<ShelterWorkReservations.AppliedCheckpoint> checkpointProof;
    private final Durability durability;
    private enum Stage { NEW, INTENT_DURABLE, RECEIPT_DURABLE, CLOSED, UNCERTAIN }
    private Stage stage = Stage.NEW;
    private Option<ShelterWorkReservations.AppliedCheckpoint> retainedReceipt;

    public ShelterPlacementFiles(Path pendingPath, Path receiptPath, ShelterPlacementJournal.SavedPlan approved,
            ShelterPlacementIntent intent, Option<ShelterWorkReservations.AppliedCheckpoint> previous,
            Predicate<ShelterWorkReservations.AppliedCheckpoint> checkpointProof, Durability durability) {
        this.pendingPath = requireNonNull(pendingPath).toAbsolutePath().normalize();
        this.receiptPath = requireNonNull(receiptPath).toAbsolutePath().normalize();
        this.approved = requireNonNull(approved);
        this.intent = requireNonNull(intent);
        this.previous = requireNonNull(previous);
        this.retainedReceipt = previous;
        this.checkpointProof = requireNonNull(checkpointProof);
        this.durability = requireNonNull(durability);
        if (this.pendingPath.equals(this.receiptPath)) {
            throw new IllegalArgumentException("Placement paths must be distinct");
        }
    }

    /**
     * Called only for a request issued by the exclusive dispatcher. All
     * ordinary storage failures become uncertainty, including a failed
     * durability barrier after a successful write. The detached proof is
     * checked before publishing an applied receipt. Never compensate or retry.
     */
    @Override
    public synchronized ShelterPlacementDispatch.Persistence write(ShelterPlacementDispatch.Request request) {
        requireNonNull(request);
        if (stage == Stage.CLOSED || stage == Stage.UNCERTAIN) {
            return ShelterPlacementDispatch.Persistence.UNCERTAIN;
        }
        try {
            var next = switch (request) {
                case ShelterPlacementDispatch.SaveIntent(var value) -> {
                    requireStage(Stage.NEW);
                    requireIntent(value);
                    verifyPredecessor();
                    ShelterPlacementJournal.save(pendingPath, intent);
                    yield Stage.INTENT_DURABLE;
                }
                case ShelterPlacementDispatch.SaveCheckpoint(var checkpoint) -> {
                    requireStage(Stage.INTENT_DURABLE);
                    requireIntent(checkpoint.intent());
                    if (checkpoint.progress().totalCells() != approved.requirements().plan().cellCount()) {
                        throw new IOException("Unexpected shelter checkpoint total");
                    }
                    verifyPredecessor();
                    if (!ShelterPlacementJournal.load(pendingPath).equals(intent)) {
                        throw new IOException("Pending placement changed");
                    }
                    // An unconfirmed receipt must never become visible, even
                    // if a caller bypasses the owner's checkpoint scheduling gate.
                    stage = Stage.UNCERTAIN;
                    if (!checkpointProof.test(checkpoint)) {
                        throw new IOException("Physical and logical shelter checkpoint is not confirmed");
                    }
                    // A foreign proof must not acknowledge a replaced pending
                    // intent or predecessor, including the first paid cell.
                    requireRecords(some(intent), previous);
                    if (previous.isSome()) {
                        ShelterPlacementJournal.advanceCheckpoint(receiptPath, pendingPath, approved,
                                previous.toOptional().orElseThrow(), checkpoint);
                    } else {
                        ShelterPlacementJournal.saveCheckpoint(receiptPath, checkpoint);
                    }
                    retainedReceipt = some(checkpoint);
                    yield Stage.RECEIPT_DURABLE;
                }
                case ShelterPlacementDispatch.RemoveIntent(var value) -> {
                    if (stage != Stage.INTENT_DURABLE && stage != Stage.RECEIPT_DURABLE) {
                        throw new IOException("Placement is not ready for journal removal");
                    }
                    requireIntent(value);
                    // Preserve recovery evidence if the retained receipt vanished,
                    // changed or became unreadable after the last acknowledgement.
                    requireReceipt(retainedReceipt);
                    ShelterPlacementJournal.remove(pendingPath, intent);
                    yield Stage.CLOSED;
                }
            };
            // Mark uncertain before invoking external durability code, including
            // reentrant calls and unchecked exceptions from that boundary.
            stage = Stage.UNCERTAIN;
            durability.confirm(request);
            // The barrier alone does not establish that the exact expected
            // records survived it. Never acknowledge changed recovery evidence.
            requireRecords(next == Stage.CLOSED ? none() : some(intent), retainedReceipt);
            stage = next;
            return ShelterPlacementDispatch.Persistence.DURABLE;
        } catch (IOException failure) {
            stage = Stage.UNCERTAIN;
            return ShelterPlacementDispatch.Persistence.UNCERTAIN;
        } catch (RuntimeException | Error failure) {
            stage = Stage.UNCERTAIN;
            throw failure;
        }
    }

    private void requireStage(Stage expected) throws IOException {
        if (stage != expected) {
            throw new IOException("Unexpected placement persistence phase");
        }
    }

    private void requireIntent(ShelterPlacementIntent value) throws IOException {
        if (!intent.equals(value) || !approved.matches(value)) {
            throw new IOException("Unexpected approved placement");
        }
    }

    private void requireReceipt(Option<ShelterWorkReservations.AppliedCheckpoint> expected) throws IOException {
        var actual = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath).receipt();
        if (!actual.equals(expected)) {
            throw new IOException("Unexpected retained placement receipt");
        }
    }

    private void requireRecords(Option<ShelterPlacementIntent> pending,
            Option<ShelterWorkReservations.AppliedCheckpoint> receipt) throws IOException {
        var actual = ShelterPlacementJournal.readRecovery(pendingPath, receiptPath);
        if (!actual.pending().equals(pending) || !actual.receipt().equals(receipt)) {
            throw new IOException("Placement records changed across confirmation");
        }
    }

    /** Verify the exact persisted predecessor and forbid gaps containing paid cells. */
    private void verifyPredecessor() throws IOException {
        requireReceipt(previous);
        int start = 0;
        if (previous.isSome()) {
            var receipt = previous.toOptional().orElseThrow();
            if (!approved.matches(receipt.intent())
                    || receipt.progress().totalCells() != approved.requirements().plan().cellCount()) {
                throw new IOException("Previous receipt differs from approved plan");
            }
            start = receipt.progress().verifiedCells();
        }
        if (start > intent.cellIndex()) {
            throw new IOException("Placement cursor does not advance");
        }
        for (int i = start; i < intent.cellIndex(); i++) {
            if (approved.requirements().costAt(i).isSome()) {
                throw new IOException("Placement skips a paid cell");
            }
        }
    }
}
