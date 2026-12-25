package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageCheckpoint;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.storage.IOWorker;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One approved slot, at most one worker operation, and no automatic replay or journal deletion. */
final class MinecraftShelterStorageCycle implements AutoCloseable {
    private static final long JOURNAL_BYTES = 8L * ShelterStorageTransferJournal.MAX_STACK_BYTES;
    // At most the current and previous decoded chunk and a bounded encoded input.
    private static final long SAVE_BYTES = 96L * 1024 * 1024;

    enum Phase { NEW, JOURNALING, READY, APPLYING, WAITING_SAVE, VERIFYING, SAVED, STOPPED, UNCERTAIN, CLOSED }
    private sealed interface Completion permits Published, Verified, Failed {}
    private record Published(MinecraftShelterStorageProbe.DurableTransfer receipt) implements Completion {}
    private record Verified(MinecraftSavedShelterObservation.StoragePhysicalEvidence evidence) implements Completion {}
    private enum Failed implements Completion { MISMATCH }

    /**
     * Trusted host keeps writes excluded while the requested read and fsync run.
     * The host supplies the authenticated dimension and frozen registries, not a live level.
     */
    record QuiescentSave(Path regions, int dataVersion, NamespacedId dimension,
            HolderLookup.Provider registries, DirectorySync host) {}

    @FunctionalInterface
    interface Apply {
        MinecraftShelterStorageProbe.TransferOutcome run(MinecraftShelterStorageProbe.DurableTransfer receipt);
    }

    private final Thread owner = Thread.currentThread();
    private final SingleFlight<Result<Completion, IOException>> pending;
    private final MemoryBudget memory;
    private final ShelterStorageTransferJournal.Selection selected;
    private final Path journal;
    private Phase phase = Phase.NEW;
    private MinecraftShelterStorageProbe.DurableTransfer receipt;
    private MinecraftSavedShelterObservation.StoragePhysicalEvidence evidence;
    private IOException fault;
    private ServerLevel nativeSaveLevel;
    private ShelterStorageCheckpoint.Key orderKey;
    private ShelterStorageRelocation.Plan orderPlan;
    private boolean revoked;
    private boolean recoveryOnly;
    private boolean recoveryClaimed;

    MinecraftShelterStorageCycle(ShelterStorageTransferJournal.Selection selected, Path journal, MemoryBudget memory) {
        this(selected, journal, memory, new SingleFlight<>());
    }

    MinecraftShelterStorageCycle(ShelterStorageTransferJournal.Selection selected, Path journal,
            MemoryBudget memory, Executor worker) {
        this(selected, journal, memory, new SingleFlight<>(worker));
    }

    private MinecraftShelterStorageCycle(ShelterStorageTransferJournal.Selection selected, Path journal,
            MemoryBudget memory, SingleFlight<Result<Completion, IOException>> pending) {
        this.selected = requireNonNull(selected);
        this.journal = requireNonNull(journal).toAbsolutePath().normalize();
        this.memory = requireNonNull(memory);
        this.pending = pending;
    }

    Phase phase() { checkOwner(); return phase; }

    Option<IOException> failure() { checkOwner(); return fault == null ? none() : some(fault); }

    boolean begin(MinecraftShelterStorageProbe.OwnerTransfer prepared, DirectorySync host) {
        return begin(prepared.detached(), host);
    }

    boolean begin(MinecraftShelterStorageProbe.PreparedTransfer prepared, DirectorySync host) {
        return publish(prepared, host, ignored -> {});
    }

    /** The detached worker must finish both files before the owner can apply a relocation. */
    boolean beginOrder(MinecraftShelterStorageProbe.PreparedTransfer prepared, DirectorySync host,
            ShelterStorageCheckpoint.Key key, ShelterStorageRelocation.Plan plan, Path expectedJournal) {
        checkOwner();
        if (!matchesKey(key) || !journal.equals(expectedJournal)) return false;
        var directory = journal.getParent();
        var current = selected;
        var budget = memory;
        boolean accepted = publish(prepared, host, durable -> ShelterStorageCheckpoint.start(directory, key,
                new ShelterStorageCheckpoint.Pending(plan, current, durable.identity()), budget, host));
        if (accepted) {
            orderKey = key;
            orderPlan = plan;
        }
        return accepted;
    }

    private boolean matchesKey(ShelterStorageCheckpoint.Key key) {
        return key.order().equals(selected.order()) && key.dimension().equals(selected.dimension())
                && key.approval().equals(selected.approval()) && key.ordinal() == selected.ordinal();
    }

    @FunctionalInterface
    private interface CheckpointWriter {
        void write(MinecraftShelterStorageProbe.DurableTransfer durable) throws IOException;
    }

    private boolean publish(MinecraftShelterStorageProbe.PreparedTransfer prepared, DirectorySync host,
            CheckpointWriter checkpoint) {
        checkOwner();
        if (revoked || recoveryOnly || phase != Phase.NEW || !prepared.selected(selected)) return false;
        var admission = memory.reserve(JOURNAL_BYTES).ok().toOptional();
        if (admission.isEmpty()) return false;
        var lease = admission.orElseThrow();
        Path path = journal;
        try {
            if (!pending.submit(() -> {
                try (lease) {
                    var durable = prepared.publish(path, host);
                    checkpoint.write(durable);
                    return ok(new Published(durable));
                } catch (IOException failure) {
                    return err(failure);
                }
            })) {
                lease.close();
                return false;
            }
        } catch (RejectedExecutionException unavailable) {
            lease.close();
            return false;
        }
        phase = Phase.JOURNALING;
        return true;
    }

    Phase poll() {
        checkOwner();
        if (phase != Phase.JOURNALING && phase != Phase.VERIFYING) return phase;
        try {
            pending.poll().toOptional().ifPresent(result -> result.match(value -> {
                phase = switch (value) {
                    case Published(var durable) -> {
                        receipt = durable;
                        yield Phase.READY;
                    }
                    case Verified(var saved) -> {
                        evidence = saved;
                        yield Phase.SAVED;
                    }
                    case Failed ignored -> Phase.UNCERTAIN;
                };
                return phase;
            }, failure -> {
                fault = failure;
                return phase = Phase.UNCERTAIN;
            }));
        } catch (RuntimeException unexpected) {
            phase = Phase.UNCERTAIN;
            throw unexpected;
        }
        return phase;
    }

    boolean apply(ServerLevel level, ServerPlayer player, Cuboid territory,
            ShelterStorageTransferJournal.Selection current, MinecraftShelterStorageProbe.OwnerTransfer prepared) {
        checkOwner();
        if (revoked || phase != Phase.READY || !selected.equals(current)) return false;
        var save = MinecraftStorageChunkSave.prepare(level, current);
        if (save == null) return false;
        return apply(current, durable ->
                MinecraftShelterStorageProbe.apply(level, player, territory, current, prepared, durable, memory),
                () -> {
                    if (!save.getAsBoolean()) return false;
                    nativeSaveLevel = level;
                    return true;
                });
    }

    boolean apply(ShelterStorageTransferJournal.Selection current, Apply slotWriter) {
        return apply(current, slotWriter, () -> true);
    }

    boolean apply(ShelterStorageTransferJournal.Selection current, Apply slotWriter, BooleanSupplier queueSave) {
        checkOwner();
        if (revoked || phase != Phase.READY || !selected.equals(current)) return false;
        phase = Phase.APPLYING; // Disallow re-entry before invoking native inventory code.
        try {
            phase = switch (requireNonNull(slotWriter.run(receipt))) {
                case MOVED_IN_MEMORY -> {
                    if (queueSave.getAsBoolean()) yield Phase.WAITING_SAVE;
                    fault = new IOException("Native save did not accept all storage endpoints");
                    yield Phase.UNCERTAIN;
                }
                case NO_EFFECT -> Phase.STOPPED;
                case UNCERTAIN, RECEIPT_CONSUMED -> Phase.UNCERTAIN;
            };
            return true;
        } finally {
            if (phase == Phase.APPLYING) phase = Phase.UNCERTAIN;
        }
    }

    @FunctionalInterface
    private interface Verify {
        Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence> run() throws IOException;
    }

    boolean verifySave(QuiescentSave saved) {
        checkOwner();
        if (phase != Phase.WAITING_SAVE || nativeSaveLevel != null || !selected.dimension().equals(saved.dimension())) return false;
        return verifyRegions(saved, receipt.identity());
    }

    /** Persist this identity with the independently selected step before allowing the native write. */
    Option<String> publishedIdentity() {
        checkOwner();
        return !revoked && phase == Phase.READY ? some(receipt.identity()) : none();
    }

    /** Startup only, with writes excluded. Even a refused reservation leaves this cycle read-only. */
    boolean verifyInterruptedSave(QuiescentSave saved, ShelterStorageCheckpoint.Current cursor,
            Path expectedJournal) {
        checkOwner();
        return journal.equals(expectedJournal.toAbsolutePath().normalize())
                && verifyInterruptedSave(saved, cursor);
    }

    boolean verifyInterruptedSave(QuiescentSave saved, ShelterStorageCheckpoint.Current cursor) {
        checkOwner();
        if (phase != Phase.NEW) return false;
        recoveryOnly = true;
        if (!selected.dimension().equals(saved.dimension()) || !matchesKey(cursor.key())
                || !selected.equals(cursor.pending().selection())) return false;
        orderKey = cursor.key();
        orderPlan = cursor.pending().plan();
        return verifyRegions(saved, cursor.pending().identity());
    }

    Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence> savedForLiveOrder(
            ShelterStorageTransferJournal.Selection current, Path path, ShelterStorageCheckpoint.Scope scope,
            ShelterStorageRelocation.Plan plan) {
        checkOwner();
        return !recoveryOnly && matchesOrder(scope, plan) ? savedAt(current, path) : none();
    }

    private boolean matchesOrder(ShelterStorageCheckpoint.Scope scope, ShelterStorageRelocation.Plan plan) {
        return orderKey != null && orderKey.scope().equals(scope) && orderPlan.equals(plan);
    }

    boolean claimRecovery(ShelterStorageCheckpoint.Scope scope, ShelterStorageCheckpoint.Pending step, Path path) {
        checkOwner();
        if (!recoveryOnly || recoveryClaimed || !matchesOrder(scope, step.plan())
                || !savedAt(step.selection(), path).isSomeAnd(proof -> proof.saved().identity().equals(step.identity()))) {
            return false;
        }
        recoveryClaimed = true;
        return true;
    }

    private boolean verifyRegions(QuiescentSave saved, String identity) {
        Path path = journal;
        var current = selected;
        return startVerification(saved.host(), () -> MinecraftSavedShelterObservation.forceStoragePhysicalSave(saved.regions(),
                saved.dataVersion(), saved.dimension(), path, current, identity, saved.registries(), saved.host()));
    }

    /** Bind the save to the exact live level's terrain worker on the server thread. */
    boolean verifyNativeSave(ServerLevel level, DirectorySync host) {
        checkOwner();
        if (phase != Phase.WAITING_SAVE || nativeSaveLevel != level || !level.getServer().isSameThread()
                || !(level.getChunkSource().chunkScanner() instanceof IOWorker terrain)) return false;
        var dimension = level.dimension().identifier();
        if (!selected.dimension().namespace().equals(dimension.getNamespace())
                || !selected.dimension().path().equals(dimension.getPath())) return false;
        var frozenRegistries = level.registryAccess();
        int dataVersion = SharedConstants.getCurrentVersion().dataVersion().version();
        Path path = journal;
        var current = selected;
        var identity = receipt.identity();
        return startVerification(host, () -> {
            try {
                // Only this bounded detached worker waits; the Minecraft tick keeps polling.
                return MinecraftStorageSaveLane.verify(terrain, path, current, identity, dataVersion,
                        frozenRegistries, host).join();
            } catch (CompletionException failure) {
                throw new IOException("Native storage verification did not complete", failure.getCause());
            }
        });
    }

    private boolean startVerification(DirectorySync host, Verify operation) {
        var key = orderKey;
        var plan = orderPlan;
        var directory = journal.getParent();
        var budget = memory;
        var admission = memory.reserve(SAVE_BYTES).ok().toOptional();
        if (admission.isEmpty()) return false;
        var lease = admission.orElseThrow();
        try {
            if (!pending.submit(() -> {
                try (lease) {
                    var proof = operation.run();
                    if (key != null && proof.isSome()) {
                        var saved = proof.toOptional().orElseThrow().saved();
                        var verified = new ShelterStorageCheckpoint.Pending(plan, saved.selection(), saved.identity());
                        ShelterStorageCheckpoint.recordSave(directory, key, verified, budget, host);
                    }
                    return ok(proof.<Completion>map(Verified::new).toOptional().orElse(Failed.MISMATCH));
                } catch (IOException failure) {
                    return err(failure);
                }
            })) {
                lease.close();
                return false;
            }
        } catch (RejectedExecutionException unavailable) {
            lease.close();
            return false;
        }
        phase = Phase.VERIFYING;
        return true;
    }

    Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence> saved(
            ShelterStorageTransferJournal.Selection current) {
        checkOwner();
        return phase == Phase.SAVED && selected.equals(current) ? some(evidence) : none();
    }

    Option<MinecraftSavedShelterObservation.StoragePhysicalEvidence> savedAt(
            ShelterStorageTransferJournal.Selection current, Path expectedJournal) {
        checkOwner();
        return journal.equals(expectedJournal) ? saved(current) : none();
    }

    /** Cancel future inventory effects without blocking the owner or discarding save evidence. */
    void revoke() {
        checkOwner();
        revoked = true;
    }

    /** Blocking drain belongs to server shutdown, not the tick/cancel path. Never touches pending files. */
    @Override public void close() {
        checkOwner();
        if (phase == Phase.CLOSED) return;
        if (phase == Phase.APPLYING) throw new IllegalStateException("Cannot close while editing native storage");
        try {
            pending.await();
        } finally {
            receipt = null;
            evidence = null;
            orderPlan = null;
            orderKey = null;
            nativeSaveLevel = null;
            phase = Phase.CLOSED;
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Storage cycle belongs to another thread");
    }
}
