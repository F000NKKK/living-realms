package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;

import static java.util.Objects.requireNonNull;

/** Owner-thread order over native slot cycles. Does not authorize world edits or restart from observed contents. */
final class MinecraftShelterStorageOrder {
    enum Phase { OUTBOUND, AWAITING_RESTORED_STORAGE, RETURNING, VERIFY_CLEANUP, HOLD }

    record Scope(UUID order, Revision approvedRevision, NamespacedId dimension) {
        Scope {
            requireNonNull(order);
            requireNonNull(approvedRevision);
            requireNonNull(dimension);
        }
    }

    /** The caller must pass the same trusted scope and path when starting a native cycle. */
    record Step(ShelterStorageTransferJournal.Selection selection, Path journal) {}

    private final Thread owner = Thread.currentThread();
    private final Scope scope;
    private final ShelterStorageRelocation.Plan plan;
    private final Path journalDirectory;
    private final int stepsPerLeg;
    private Phase phase = Phase.OUTBOUND;
    private int confirmed;
    private Step pending;

    MinecraftShelterStorageOrder(Scope scope, ShelterStorageRelocation.Plan plan, Path journalDirectory) {
        this.scope = requireNonNull(scope);
        this.plan = requireNonNull(plan);
        this.journalDirectory = requireNonNull(journalDirectory).toAbsolutePath().normalize();
        stepsPerLeg = plan.transfers().size();
    }

    Phase phase() { checkOwner(); return phase; }

    Option<Step> select(Scope approval, ShelterStorageRelocation.Observation activeStorage,
            List<ShelterStorageRelocation.Observation> buffers) {
        if (!matches(approval) || pending != null) return none();
        Option<ShelterStorageRelocation.SlotMove> proposal = switch (phase) {
            case OUTBOUND -> plan.nextToBuffer(confirmed, activeStorage, buffers);
            case RETURNING -> plan.nextToRestored(confirmed - stepsPerLeg, activeStorage, buffers);
            default -> none();
        };
        return proposal.map(move -> {
            var selected = new ShelterStorageTransferJournal.Selection(scope.order(), scope.approvedRevision(),
                    scope.dimension(), confirmed, move);
            var journal = journalDirectory.resolve(scope.order() + "-" + confirmed + ".lrst");
            pending = new Step(selected, journal);
            return pending;
        });
    }

    /** Supply fresh owner observations after save. A mismatch retains the pending step for reinspection. */
    boolean confirm(Scope approval, Step step, MinecraftShelterStorageCycle cycle,
            ShelterStorageRelocation.Observation activeStorage, List<ShelterStorageRelocation.Observation> buffers) {
        if (!matches(approval) || pending == null || !pending.equals(step)
                || cycle.savedAt(step.selection(), step.journal()).isNone()) return false;
        var move = pending.selection().move();
        boolean matchesInventory = switch (phase) {
            case OUTBOUND -> plan.matchesBufferedMove(confirmed, move, activeStorage, buffers);
            case RETURNING -> plan.matchesRestoredMove(confirmed - stepsPerLeg, move, activeStorage, buffers);
            default -> false;
        };
        if (!matchesInventory) return false;
        pending = null;
        confirmed++;
        if (phase == Phase.RETURNING && confirmed == 2 * stepsPerLeg) phase = Phase.VERIFY_CLEANUP;
        return true;
    }

    /** The caller still needs its separate block edit authority and native identity checks. */
    boolean readyToMoveEmptyOriginal(Scope approval, ShelterStorageRelocation.Observation emptyOriginal,
            List<ShelterStorageRelocation.Observation> buffers) {
        if (!matches(approval) || phase != Phase.OUTBOUND || pending != null || confirmed != stepsPerLeg
                || !plan.canRemoveOriginal(emptyOriginal, buffers)) return false;
        phase = Phase.AWAITING_RESTORED_STORAGE;
        return true;
    }

    /** Only after the authorized external storage of the original kind has actually been installed. */
    boolean observeRestoredStorage(Scope approval, ShelterStorageRelocation.Observation emptyRestored,
            List<ShelterStorageRelocation.Observation> buffers) {
        if (!matches(approval) || phase != Phase.AWAITING_RESTORED_STORAGE) return false;
        if (stepsPerLeg == 0) {
            if (!plan.canRemoveBuffers(emptyRestored, buffers)) return false;
            phase = Phase.VERIFY_CLEANUP;
        } else {
            if (plan.nextToRestored(0, emptyRestored, buffers).isNone()) return false;
            phase = Phase.RETURNING;
        }
        return true;
    }

    boolean readyToRemoveEmptyBuffers(Scope approval, ShelterStorageRelocation.Observation restored,
            List<ShelterStorageRelocation.Observation> buffers) {
        return matches(approval) && phase == Phase.VERIFY_CLEANUP
                && plan.canRemoveBuffers(restored, buffers);
    }

    /** Conservative failure/cancel path for the caller. Never releases an ordinal for replay. */
    void hold() {
        checkOwner();
        phase = Phase.HOLD;
        pending = null;
    }

    private boolean matches(Scope approval) {
        checkOwner();
        return scope.equals(approval);
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Storage order belongs to another thread");
        }
    }
}
