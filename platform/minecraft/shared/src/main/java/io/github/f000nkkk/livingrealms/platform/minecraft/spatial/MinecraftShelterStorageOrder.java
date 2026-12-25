package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageCheckpoint;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageCheckpoint.Scope;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

import static java.util.Objects.requireNonNull;

/** Owner-thread order over native slot cycles. Does not authorize world edits or restart from observed contents. */
final class MinecraftShelterStorageOrder {
    enum Phase { OUTBOUND, AWAITING_RESTORED_STORAGE, RETURNING, VERIFY_CLEANUP, HOLD }

    /** One active relocation per starter builder, owned by its server thread. */
    static final class Session implements AutoCloseable {
        private record Ownership(UUID world, UUID order) {}
        private static final ConcurrentHashMap<Ownership, Session> OWNERS = new ConcurrentHashMap<>();
        private Ownership ownership;
        private final Thread owner = Thread.currentThread();
        private MinecraftShelterStorageOrder active;
        private boolean closed;
        private final SingleFlight<Result<ShelterStorageCheckpoint.Current, IOException>> lookup;
        private Scope recovering;
        private Path recoveryDirectory;
        private ShelterStorageCheckpoint.Current loaded;
        private MinecraftShelterStorageCycle recoveryCycle;

        Session() { lookup = new SingleFlight<>(); }

        Session(Executor worker) { lookup = new SingleFlight<>(worker); }

        /** A failed lookup retains the order for retry. Never admit a new write from missing evidence. */
        boolean beginLookup(Scope scope, Path directory, MemoryBudget memory) {
            if (!available() || loaded != null) return false;
            if (active != null && !active.recoveryReady()) return false;
            var path = directory.toAbsolutePath().normalize();
            if (active != null && (!active.scope.equals(scope) || !active.journalDirectory.equals(path))) return false;
            if (recovering != null && (!recovering.equals(scope) || !recoveryDirectory.equals(path))) return false;
            if (!claim(scope)) return false;
            recovering = requireNonNull(scope);
            recoveryDirectory = path;
            try {
                return lookup.submit(() -> {
                    try {
                        return ok(ShelterStorageCheckpoint.current(path, scope, memory));
                    } catch (IOException failure) {
                        return err(failure);
                    }
                });
            } catch (RejectedExecutionException unavailable) {
                return false;
            }
        }

        Option<Result<ShelterStorageCheckpoint.Current, IOException>> pollLookup() {
            checkThread();
            if (closed) return none();
            var result = lookup.poll();
            result.inspect(outcome -> outcome.ok().inspect(cursor -> loaded = cursor));
            return result;
        }

        Option<MinecraftShelterStorageOrder> start(Scope scope, ShelterStorageRelocation.Plan plan, Path directory) {
            if (!available() || active != null || recovering != null) return none();
            requireNonNull(plan);
            requireNonNull(directory);
            if (!claim(scope)) return none();
            active = new MinecraftShelterStorageOrder(scope, plan, directory);
            return some(active);
        }

        /** Admit exactly one recovery worker against the cursor loaded by this session. */
        boolean beginVerification(Scope scope, MinecraftShelterStorageCycle cycle,
                MinecraftShelterStorageCycle.QuiescentSave save) {
            if (!available() || loaded == null || !recovering.equals(scope)) return false;
            if (recoveryCycle != null) {
                if (recoveryCycle.phase() != MinecraftShelterStorageCycle.Phase.CLOSED) return false;
                recoveryCycle = null;
            }
            var expectedJournal = recoveryDirectory.resolve(scope.order() + "-"
                    + loaded.pending().selection().ordinal() + ".lrst");
            if (!cycle.verifyInterruptedSave(save, loaded, expectedJournal)) return false;
            recoveryCycle = cycle;
            return true;
        }

        Option<MinecraftShelterStorageOrder> resume(Scope scope, Path directory,
                ShelterStorageCheckpoint.Pending checkpoint, MinecraftShelterStorageCycle verification,
                ShelterStorageRelocation.Observation activeStorage, List<ShelterStorageRelocation.Observation> buffers) {
            if (!available() || loaded == null || !recovering.equals(scope)
                    || !recoveryDirectory.equals(directory.toAbsolutePath().normalize())
                    || !loaded.pending().equals(checkpoint) || recoveryCycle != verification) return none();
            var restored = resumeSaved(scope, directory, checkpoint, verification, activeStorage, buffers);
            restored.inspect(order -> {
                verification.close();
                recoveryCycle = null;
                active = order;
                loaded = null;
                recovering = null;
                recoveryDirectory = null;
            });
            return restored;
        }

        private boolean claim(Scope scope) {
            var key = new Ownership(scope.world(), scope.order());
            if (ownership != null) return ownership.equals(key);
            if (OWNERS.putIfAbsent(key, this) != null) return false;
            ownership = key;
            return true;
        }

        private boolean available() {
            checkThread();
            return !closed && !lookup.isOccupied() && (active == null || active.phase() == Phase.HOLD);
        }

        private void checkThread() {
            if (Thread.currentThread() != owner) throw new IllegalStateException("Foreign storage session thread");
        }

        @Override public void close() {
            checkThread();
            closed = true;
            if (active != null) active.closeForShutdown();
            active = null;
            loaded = null;
            lookup.await();
            if (recoveryCycle != null) {
                recoveryCycle.close();
                recoveryCycle = null;
            }
            recovering = null;
            recoveryDirectory = null;
            if (ownership != null) {
                OWNERS.remove(ownership, this);
                ownership = null;
            }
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
    private MinecraftShelterStorageCycle admittedCycle;

    private MinecraftShelterStorageOrder(Scope scope, ShelterStorageRelocation.Plan plan, Path journalDirectory) {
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
            var selected = new ShelterStorageTransferJournal.Selection(scope.order(), scope.approval(),
                    scope.dimension(), confirmed, move);
            pending = stepFor(selected);
            return pending;
        });
    }

    /** Recheck the live approval and bind this exact journal before dispatching any I/O. */
    boolean begin(Scope approval, Step step, MinecraftShelterStorageCycle cycle,
            MinecraftShelterStorageProbe.PreparedTransfer prepared, DirectorySync host) {
        if (!matches(approval) || pending == null || !pending.equals(step) || admittedCycle != null) return false;
        if (!cycle.beginOrder(prepared, host, scope.key(confirmed), plan, step.journal())) return false;
        admittedCycle = cycle;
        return true;
    }

    private Step stepFor(ShelterStorageTransferJournal.Selection selected) {
        var journal = journalDirectory.resolve(scope.order() + "-" + selected.ordinal() + ".lrst");
        return new Step(selected, journal);
    }

    /**
     * Restore only an independently checkpointed pending step against its original approved plan.
     * The caller excludes writes during startup and supplies fresh observations from the same world.
     * Never infer a cursor from contents or offer a failed recovery as a new order.
     */
    private static Option<MinecraftShelterStorageOrder> resumeSaved(Scope scope, Path directory,
            ShelterStorageCheckpoint.Pending checkpoint,
            MinecraftShelterStorageCycle verification, ShelterStorageRelocation.Observation activeStorage,
            List<ShelterStorageRelocation.Observation> buffers) {
        var selected = checkpoint.selection();
        var plan = checkpoint.plan();
        if (!scope.order().equals(selected.order()) || !scope.approval().equals(selected.approval())
                || !scope.dimension().equals(selected.dimension())) return none();
        var order = new MinecraftShelterStorageOrder(scope, plan, directory);
        order.confirmed = selected.ordinal();
        if (order.confirmed >= 2 * order.stepsPerLeg) return none();
        if (order.confirmed >= order.stepsPerLeg) order.phase = Phase.RETURNING;
        var step = order.stepFor(selected);
        order.pending = step;
        if (!order.matchesInventory(activeStorage, buffers)
                || !verification.claimRecovery(scope, checkpoint, step.journal())) return none();
        order.advance();
        return some(order);
    }

    /** Supply fresh owner observations after save. A mismatch retains the pending step for reinspection. */
    boolean confirm(Scope approval, Step step, MinecraftShelterStorageCycle cycle,
            ShelterStorageRelocation.Observation activeStorage, List<ShelterStorageRelocation.Observation> buffers) {
        if (!matches(approval) || pending == null || !pending.equals(step)
                || admittedCycle != cycle
                || cycle.savedForLiveOrder(step.selection(), step.journal(), scope, plan).isNone()
                || !matchesInventory(activeStorage, buffers)) return false;
        cycle.close();
        advance();
        return true;
    }

    private boolean matchesInventory(ShelterStorageRelocation.Observation activeStorage,
            List<ShelterStorageRelocation.Observation> buffers) {
        var move = pending.selection().move();
        return switch (phase) {
            case OUTBOUND -> plan.matchesBufferedMove(confirmed, move, activeStorage, buffers);
            case RETURNING -> plan.matchesRestoredMove(confirmed - stepsPerLeg, move, activeStorage, buffers);
            default -> false;
        };
    }

    private void advance() {
        admittedCycle = null;
        pending = null;
        confirmed++;
        if (phase == Phase.RETURNING && confirmed == 2 * stepsPerLeg) phase = Phase.VERIFY_CLEANUP;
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
        if (admittedCycle != null) admittedCycle.revoke();
    }

    /** Shutdown drains the admitted cycle before discarding its ownership. */
    private boolean recoveryReady() {
        checkOwner();
        if (admittedCycle == null) return true;
        if (admittedCycle.phase() != MinecraftShelterStorageCycle.Phase.CLOSED) return false;
        admittedCycle = null;
        return true;
    }

    private void closeForShutdown() {
        checkOwner();
        hold();
        if (admittedCycle != null) {
            admittedCycle.close();
            admittedCycle = null;
        }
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
