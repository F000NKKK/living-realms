package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Cold, exclusive publication of an inert starter authorization. No game objects cross into this writer. */
record MinecraftStarterApproval(MinecraftShelterStaging stage, ShelterMaterialRequirements requirements) {
    private static final String DIRECTORY = "livingrealms-starter-approvals";
    private static final String APPROVAL = "approved.lra";

    MinecraftStarterApproval {
        requireNonNull(stage);
        requireNonNull(requirements);
        if (stage.phase() != MinecraftShelterStaging.Phase.WAITING
                || !stage.plan().bounds().equals(requirements.plan().bounds())) {
            throw new IllegalArgumentException("Approval must use the exact waiting starter plan");
        }
    }

    /** One exclusive approval directory per settlement; never auto-adopt or replace an earlier publication. */
    java.util.Optional<SavedSelection> publish(Path worldRoot, DirectorySync sync) throws IOException {
        var world = worldRoot.toAbsolutePath().normalize();
        var root = world.resolve(DIRECTORY);
        try {
            Files.createDirectory(root);
        } catch (FileAlreadyExistsException exists) {
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw exists;
        }
        force(sync, world);
        force(sync, root);
        var settlement = stage.settlement();
        var opportunity = root.resolve(settlement.id().toString());
        var plan = savedPlan();
        // Validate the detached bundle before creating the exclusive destination.
        var sequence = new ShelterPlacementJournal.SavedSchedule(stage.refuge(), stage.schedule().permanent());
        var scaffold = stage.schedule().install().isEmpty() ? null
                : ShelterScaffoldOrder.bind(plan, stage.refuge(), settlement.territory(), stage.schedule())
                        .ok().toOptional().orElseThrow(() -> new IOException("Invalid approved scaffold sequence"));
        Files.createDirectory(opportunity);
        force(sync, root);
        var planFile = opportunity.resolve("starter.lrsp");
        var scheduleFile = opportunity.resolve(scaffold == null ? "ordered.lrso" : "scaffold.lrsc");
        ShelterPlacementJournal.savePlan(planFile, plan);
        var loaded = ShelterPlacementJournal.loadPlan(planFile);
        var before = scaffold == null ? null : new ShelterScaffoldOrder.Checkpoint(scaffold.identity(),
                new ShelterScaffoldOrder.Progress(0, false, 0), 0);
        var scheduleIdentity = scaffold == null
                ? ShelterPlacementJournal.saveSchedule(scheduleFile, plan, sequence)
                : ShelterPlacementJournal.saveScaffold(scheduleFile, plan, settlement.territory(),
                        new ShelterPlacementJournal.SavedScaffold(stage.refuge(), stage.schedule(), before));
        if (scaffold == null) {
            ShelterPlacementJournal.loadSchedule(scheduleFile, loaded, scheduleIdentity);
        } else {
            ShelterPlacementJournal.loadScaffold(scheduleFile, loaded, settlement.territory(), scheduleIdentity);
        }
        force(sync, opportunity);
        // The metadata naming the exact approved source is written last. Without it
        // an interrupted publication is not an approval and is never replayed.
        byte[] authorization = authorization(scheduleFile, scheduleIdentity);
        var selection = opportunity.resolve(APPROVAL);
        AtomicFile.replace(selection, out -> out.write(authorization));
        force(sync, opportunity);
        verifyAuthorization(selection, authorization);
        return java.util.Optional.of(new SavedSelection(this, opportunity, scheduleIdentity,
                scaffold == null ? java.util.Optional.empty()
                        : java.util.Optional.of(new ScaffoldSelection(scaffold, before))));
    }

    private ShelterPlacementJournal.SavedPlan savedPlan() {
        var settlement = stage.settlement();
        return new ShelterPlacementJournal.SavedPlan(stage.token(), settlement.id(), stage.worker(),
                settlement.revision(), settlement.dimension(), requirements);
    }

    private byte[] authorization(Path schedule, String digest) {
        var settlement = stage.settlement();
        return ("LRA1\n" + stage.token() + "\n" + settlement.id() + "\n" + settlement.founder()
                + "\n" + stage.worker() + "\n" + settlement.dimension() + "\n" + settlement.revision().value()
                + "\n" + coordinates(stage.marker()) + "\n" + coordinates(stage.stock())
                + "\n" + schedule.getFileName() + "\n" + digest + "\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static void verifyAuthorization(Path marker, byte[] expected) throws IOException {
        try (var input = Files.newInputStream(marker, LinkOption.NOFOLLOW_LINKS)) {
            if (!java.util.Arrays.equals(expected, input.readNBytes(expected.length + 1))) {
                throw new IOException("Starter approval differs from the selected authorization");
            }
        }
    }

    private record ScaffoldSelection(ShelterScaffoldOrder order, ShelterScaffoldOrder.Checkpoint before) {}

    /** A live handoff between two sections, never reconstructed on startup. */
    record ConfirmedScaffold(MinecraftShelterPlacementProbe.ScaffoldInstall request, String beforeDigest,
            String successorDigest) {
        ConfirmedScaffold {
            requireNonNull(request);
            requireNonNull(beforeDigest);
            requireNonNull(successorDigest);
        }

        int installed() { return request.permit().expectedSuccessor().progress().installed(); }

        java.util.List<RealmScaffoldClaim.Installation> claims() {
            var claims = new java.util.ArrayList<>(request.installed());
            claims.add(MinecraftSavedShelterObservation.permitClaim(request.permit()));
            return java.util.List.copyOf(claims);
        }

    }

    /** The permanent phase is archived; this is not permission to remove any support. */
    record CompletedScaffold(ConfirmedScaffold installation, ShelterScaffoldOrder.Checkpoint checkpoint,
            String digest, boolean cleanupSuccessor) {
        CompletedScaffold(ConfirmedScaffold installation, ShelterScaffoldOrder.Checkpoint checkpoint, String digest) {
            this(installation, checkpoint, digest, false);
        }
    }

    /** Bound to one live completion and retained only by its native owner. Never loaded or replayed. */
    static final class PendingCleanup {
        private final SavedSelection selection;
        private final CompletedScaffold completion;
        private final ShelterScaffoldOrder.Prepared prepared;
        private final RealmScaffoldClaim.Installation claim;
        private final BlockPoint target;
        private final byte[] marker;

        private PendingCleanup(SavedSelection selection, CompletedScaffold completion,
                ShelterScaffoldOrder.Prepared prepared, RealmScaffoldClaim.Installation claim,
                BlockPoint target, byte[] marker) {
            this.selection = selection;
            this.completion = completion;
            this.prepared = prepared;
            this.claim = claim;
            this.target = target;
            this.marker = marker;
        }

        BlockPoint target() { return target; }
        RealmScaffoldClaim.Installation claim() { return claim; }
    }

    /** Exact selection retained by the live approval owner, never rediscovered from a directory. */
    record SavedSelection(MinecraftStarterApproval approval, Path directory, String checkpointDigest,
            java.util.Optional<ScaffoldSelection> scaffolds) {
        Path checkpointFile() { return directory.resolve(scaffolds.isPresent() ? "scaffold.lrsc" : "ordered.lrso"); }

        void verify() throws IOException {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isDirectory(directory.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Missing or replaced approval directory");
            }
            var checkpoint = checkpointFile();
            var stage = approval.stage();
            verifyAuthorization(directory.resolve(APPROVAL), approval.authorization(checkpoint, checkpointDigest));
            if (scaffolds.isPresent()) {
                var physicalPlan = ShelterPlacementJournal.loadScaffold(checkpoint, approval.savedPlan(),
                        stage.settlement().territory(), checkpointDigest);
                if (!physicalPlan.checkpoint().equals(scaffolds.orElseThrow().before())
                        || !physicalPlan.schedule().equals(stage.schedule()) || !physicalPlan.refuge().equals(stage.refuge())) {
                    throw new IOException("Scaffold plan differs from live selection");
                }
            } else {
                var planned = ShelterPlacementJournal.loadSchedule(checkpoint, approval.savedPlan(), checkpointDigest);
                if (!planned.refuge().equals(stage.refuge()) || !planned.placements().equals(stage.schedule().permanent())) {
                    throw new IOException("Permanent plan differs from live selection");
                }
            }
        }

        private Path intentFile(int ordinal) {
            return directory.resolve(ordinal == 0 ? "first-scaffold.lrsf" : "scaffold-" + ordinal + ".lrsf");
        }

        /** Failure before publication leaves the same ordinal eligible for a fresh terrain check. */
        boolean installIntentUnused(int ordinal) {
            return Files.notExists(intentFile(ordinal), LinkOption.NOFOLLOW_LINKS);
        }

        private Path evidenceFile(int ordinal, String suffix) {
            return directory.resolve((ordinal == 0 ? "first-scaffold" : "scaffold-" + ordinal)
                    + "-confirmed." + suffix);
        }

        /** The live worker may start permanent placement only from the final saved support. */
        void verifyPermanentHandoff(java.util.Optional<ConfirmedScaffold> selected) throws IOException {
            verify();
            int required = approval.stage().schedule().install().size();
            if (required == 0 && selected.isEmpty()) return;
            var proof = selected.orElseThrow(() -> new IOException("Scaffold setup is not confirmed"));
            if (proof.installed() != required) throw new IOException("Scaffold setup is incomplete");
            verifyConfirmedScaffold(proof);
        }

        /** Revalidate a live confirmed prefix without requiring all later supports to exist. */
        void verifyConfirmedScaffold(ConfirmedScaffold proof) throws IOException {
            verify();
            var request = proof.request();
            var plan = approval.savedPlan();
            var territory = approval.stage().settlement().territory();
            if (proof.installed() < 1 || proof.installed() > approval.stage().schedule().install().size()
                    || !scaffolds.orElseThrow().order().identity().equals(request.order().identity())) {
                throw new IOException("Scaffold setup does not match approved construction");
            }
            int last = proof.installed() - 1;
            var before = last == 0 ? checkpointFile() : evidenceFile(last - 1, "lrsc");
            ShelterPlacementJournal.verifyScaffoldInstall(intentFile(last), before, plan, territory,
                    proof.beforeDigest(), request.permit());
            ShelterPlacementJournal.loadScaffoldReceipt(evidenceFile(last, "lrsr"), evidenceFile(last, "lrsc"),
                    plan, territory, request.permit(), proof.successorDigest());
        }

        /**
         * Publish the exact completed permanent phase, leaving installation evidence intact.
         * The caller owns the native terrain lane and must recheck the resident, footprint
         * and claims on the owner thread before using this historical observation.
         */
        Option<CompletedScaffold> publishCompletedScaffold(Path regions, int version, ConfirmedScaffold installed,
                DirectorySync sync) throws IOException {
            return publishCompletedScaffold(regions, version, installed, List.of(), sync);
        }

        Option<CompletedScaffold> publishCompletedScaffold(Path regions, int version, ConfirmedScaffold installed,
                List<BlockPoint> cleared, DirectorySync sync) throws IOException {
            verifyPermanentHandoff(java.util.Optional.of(installed));
            var stage = approval.stage();
            var settlement = stage.settlement();
            var plan = approval.savedPlan();
            var order = installed.request().order();
            var before = installed.request().permit().expectedSuccessor();
            var claims = installed.claims();
            var prepared = order.prepare(before, point -> claims.stream().anyMatch(claim ->
                    claim.order().equals(stage.token()) && claim.position().getX() == point.x()
                            && claim.position().getY() == point.y() && claim.position().getZ() == point.z())
                    ? ShelterScaffoldOrder.Observation.OWNED : ShelterScaffoldOrder.Observation.UNKNOWN)
                    .ok().toOptional().orElseThrow(() -> new IOException("Incomplete selected scaffold history"));
            var after = order.confirm(before, prepared, ShelterScaffoldOrder.Confirmation.PERMANENT_VERIFIED)
                    .ok().toOptional().orElseThrow(() -> new IOException("Cannot confirm selected house completion"));
            var reverse = stage.schedule().remove();
            if (cleared.size() > reverse.size()) throw new IOException("Unexpected cleared supports");
            for (int i = 0; i < cleared.size(); i++) {
                if (!cleared.get(i).equals(reverse.get(i).point())) {
                    throw new IOException("Cleared supports are not the selected reverse prefix");
                }
            }
            if (!MinecraftSavedShelterObservation.forceStarterCompletion(regions, version, settlement.dimension(),
                    stage.plan().bounds(), approval.requirements().plan(), cleared, sync)) return none();
            for (var absent : cleared) {
                var removal = order.prepare(after, point -> point.equals(absent)
                        ? ShelterScaffoldOrder.Observation.ABSENT : ShelterScaffoldOrder.Observation.UNKNOWN)
                        .ok().toOptional().orElseThrow(() -> new IOException("Cannot verify selected empty support"));
                if (removal.decision().kind() != ShelterScaffoldOrder.Kind.ACKNOWLEDGE_ABSENT) {
                    throw new IOException("No observed support removal");
                }
                after = order.confirm(after, removal, ShelterScaffoldOrder.Confirmation.SUPPORT_ABSENT)
                        .ok().toOptional().orElseThrow(() -> new IOException("Cannot advance selected reverse cursor"));
            }
            var file = directory.resolve("permanent-complete.lrsc");
            var snapshot = new ShelterPlacementJournal.SavedScaffold(stage.refuge(), stage.schedule(), after);
            var digest = ShelterPlacementJournal.saveScaffold(file, plan, settlement.territory(), snapshot);
            force(sync, directory);
            if (!ShelterPlacementJournal.loadScaffold(file, plan, settlement.territory(), digest).equals(snapshot)) {
                throw new IOException("Saved completion differs from the selected house");
            }
            return some(new CompletedScaffold(installed, after, digest));
        }

        /**
         * I/O-lane preparation for one exact reverse action. No block is touched and
         * a retained marker alone can never resume it when the live owner is gone.
         */
        Option<PendingCleanup> prepareCleanup(Path regions, int version, CompletedScaffold completed,
                DirectorySync sync) throws IOException {
            verifyCompletion(completed);
            var order = completed.installation().request().order();
            var before = completed.checkpoint();
            int ordinal = before.progress().removed();
            var reverse = approval.stage().schedule().remove();
            if (ordinal == reverse.size()) return none();
            var target = reverse.get(ordinal).point();
            var claim = completed.installation().claims().stream()
                    .filter(item -> item.order().equals(order.identity().order())
                            && item.position().getX() == target.x() && item.position().getY() == target.y()
                            && item.position().getZ() == target.z())
                    .findFirst().orElseThrow(() -> new IOException("Missing selected removal claim"));
            var dimension = order.identity().dimension();
            if (!MinecraftSavedShelterObservation.savedScaffoldPrefixMatches(regions, version, dimension, List.of(claim))
                    || !forceCleanupFootprint(regions, version, ordinal, sync)
                    || !MinecraftSavedShelterObservation.savedScaffoldPrefixMatches(
                            regions, version, dimension, List.of(claim))) return none();
            var prepared = order.prepare(before, point -> target.equals(point)
                    ? ShelterScaffoldOrder.Observation.OWNED : ShelterScaffoldOrder.Observation.UNKNOWN)
                    .ok().toOptional().orElseThrow(() -> new IOException("Cannot prepare selected cleanup"));
            if (prepared.decision().kind() != ShelterScaffoldOrder.Kind.REMOVE) {
                throw new IOException("Cleanup is not a removal");
            }
            byte[] marker = ("LRC1\n" + before.identity().order() + "\n" + before.serial() + "\n" + ordinal + "\n"
                    + coordinates(target) + "\n" + claim.token() + "\n" + completed.digest() + "\n")
                    .getBytes(StandardCharsets.US_ASCII);
            var path = cleanupFile(ordinal, "lrc");
            // Refuse an existing generation even if the bytes match. If the
            // provider fails after creation, leave the uncertain evidence intact.
            try (var channel = FileChannel.open(path, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                var buffer = ByteBuffer.wrap(marker);
                while (buffer.hasRemaining()) {
                    if (channel.write(buffer) <= 0) throw new IOException("Cannot write selected cleanup");
                }
                channel.force(true);
            }
            force(sync, directory);
            verifyCompletion(completed);
            verifyAuthorization(path, marker);
            return some(new PendingCleanup(this, completed, prepared, claim, target, marker));
        }

        /**
         * Confirm an already-effected exact pending action against saved terrain,
         * without modifying the original completion or the installation receipts.
         */
        Option<CompletedScaffold> confirmCleanup(Path regions, int version, PendingCleanup pending,
                DirectorySync sync) throws IOException {
            if (pending.selection != this) throw new IOException("Foreign cleanup owner");
            var completed = pending.completion;
            verifyCompletion(completed);
            var before = completed.checkpoint();
            int ordinal = before.progress().removed();
            var intent = cleanupFile(ordinal, "lrc");
            verifyAuthorization(intent, pending.marker);
            if (!forceCleanupFootprint(regions, version, ordinal + 1, sync)) return none();
            verifyCompletion(completed);
            verifyAuthorization(intent, pending.marker);
            var order = completed.installation().request().order();
            var checkpoint = order.confirm(before, pending.prepared, ShelterScaffoldOrder.Confirmation.SUPPORT_ABSENT)
                    .ok().toOptional().orElseThrow(() -> new IOException("Cannot confirm selected cleanup"));
            var snapshot = completionSnapshot(checkpoint);
            var plan = approval.savedPlan();
            var bounds = approval.stage().settlement().territory();
            Path target = cleanupFile(ordinal, "lrsc");
            var digest = ShelterPlacementJournal.saveScaffold(target, plan, bounds, snapshot);
            force(sync, directory);
            verifyCompletion(completed);
            verifyAuthorization(intent, pending.marker);
            if (!ShelterPlacementJournal.loadScaffold(target, plan, bounds, digest).equals(snapshot)) {
                throw new IOException("Cleanup checkpoint differs from selected state");
            }
            return some(new CompletedScaffold(completed.installation(), checkpoint, digest, true));
        }

        private boolean forceCleanupFootprint(Path regions, int version, int removed, DirectorySync sync)
                throws IOException {
            var stage = approval.stage();
            var cleared = new ArrayList<BlockPoint>(removed);
            for (int i = 0; i < removed; i++) cleared.add(stage.schedule().remove().get(i).point());
            return MinecraftSavedShelterObservation.forceStarterCompletion(regions, version,
                    stage.settlement().dimension(), stage.plan().bounds(), approval.requirements().plan(), cleared, sync);
        }

        private Path cleanupFile(int ordinal, String extension) {
            return directory.resolve("cleanup-" + ordinal + "." + extension);
        }

        private ShelterPlacementJournal.SavedScaffold completionSnapshot(ShelterScaffoldOrder.Checkpoint checkpoint) {
            var stage = approval.stage();
            return new ShelterPlacementJournal.SavedScaffold(stage.refuge(), stage.schedule(), checkpoint);
        }

        private void verifyCompletion(CompletedScaffold completed) throws IOException {
            verifyPermanentHandoff(java.util.Optional.of(completed.installation()));
            var checkpoint = completed.checkpoint();
            var stage = approval.stage();
            var progress = checkpoint.progress();
            if (!progress.permanentComplete() || progress.installed() != stage.schedule().remove().size()
                    || progress.removed() < 0 || progress.removed() > progress.installed()) {
                throw new IOException("Invalid selected cleanup completion");
            }
            var originalSerial = completed.installation().request().permit().expectedSuccessor().serial() + 1
                    + progress.removed();
            if (checkpoint.serial() != originalSerial) throw new IOException("Unexpected cleanup serial");
            if (completed.cleanupSuccessor() && progress.removed() == 0) {
                throw new IOException("Missing cleanup successor ordinal");
            }
            var path = completed.cleanupSuccessor() ? cleanupFile(progress.removed() - 1, "lrsc")
                    : directory.resolve("permanent-complete.lrsc");
            var plan = approval.savedPlan();
            var territory = stage.settlement().territory();
            if (!ShelterPlacementJournal.loadScaffold(path, plan, territory, completed.digest())
                    .equals(completionSnapshot(checkpoint))) throw new IOException("Selected completion changed");
        }

        Option<ConfirmedScaffold> confirmInstall(Path regions, int dataVersion,
                MinecraftShelterPlacementProbe.ScaffoldInstall request, java.util.Optional<ConfirmedScaffold> previous,
                DirectorySync sync) throws IOException {
            verify();
            var stage = approval.stage();
            var plan = approval.savedPlan();
            var territory = stage.settlement().territory();
            var permit = request.permit();
            int ordinal = request.before().progress().installed();
            if ((ordinal == 0) != previous.isEmpty()) throw new IOException("Missing selected scaffold predecessor");
            var checkpoint = ordinal == 0 ? checkpointFile() : evidenceFile(ordinal - 1, "lrsc");
            var digest = previous.map(ConfirmedScaffold::successorDigest).orElse(checkpointDigest);
            if (previous.isPresent()) {
                var old = previous.orElseThrow();
                if (old.installed() != ordinal || !old.request().permit().expectedSuccessor().equals(request.before())) {
                    throw new IOException("Scaffold successor differs from live selection");
                }
                ShelterPlacementJournal.loadScaffoldReceipt(evidenceFile(ordinal - 1, "lrsr"), checkpoint,
                        plan, territory, old.request().permit(), digest);
            }
            ShelterPlacementJournal.verifyScaffoldInstall(intentFile(ordinal), checkpoint, plan, territory, digest, permit);
            if (!MinecraftSavedShelterObservation.savedScaffoldPrefixMatches(
                    regions, dataVersion, stage.settlement().dimension(), request.installed())) return none();
            var successor = evidenceFile(ordinal, "lrsc");
            var resultDigest = new String[1]; // Synchronous save callback; never infer a digest from an existing file.
            var result = MinecraftSavedShelterObservation.publishScaffoldSave(regions, dataVersion,
                    stage.settlement().dimension(), evidenceFile(ordinal, "lrsr"), successor, plan, territory, permit, sync,
                    expected -> some(resultDigest[0] = ShelterPlacementJournal.saveScaffold(successor, plan, territory,
                            new ShelterPlacementJournal.SavedScaffold(stage.refuge(), stage.schedule(), expected))));
            return result == MinecraftSavedShelterObservation.SelectedPublication.DURABLE
                    ? some(new ConfirmedScaffold(request, digest, resultDigest[0]))
                    : none();
        }

        Option<MinecraftShelterPlacementProbe.ScaffoldInstall> publishFollowingInstall(Path regions, int dataVersion,
                ConfirmedScaffold current, ShelterScaffoldOrder.Reader observations, java.util.UUID token,
                DirectorySync sync) throws IOException {
            verify();
            var stage = approval.stage();
            int next = current.installed();
            int last = next - 1;
            var files = new MinecraftSavedShelterObservation.ScaffoldContinuation(
                    last == 0 ? checkpointFile() : evidenceFile(last - 1, "lrsc"), current.beforeDigest(),
                    intentFile(last), evidenceFile(last, "lrsr"), evidenceFile(last, "lrsc"),
                    current.successorDigest(), intentFile(next));
            return MinecraftSavedShelterObservation.journalFollowingScaffold(regions, dataVersion,
                    stage.settlement().dimension(), approval.savedPlan(), stage.settlement().territory(),
                    current.request(), files, observations, token, sync);
        }

        MinecraftShelterPlacementProbe.ScaffoldInstall publishInstall(
                java.util.UUID token, DirectorySync sync) throws IOException {
            var stage = approval.stage();
            var scaffold = scaffolds.orElseThrow(() -> new IOException("Approved work does not require scaffold"));
            var order = scaffold.order();
            var before = scaffold.before();
            Path checkpoint = checkpointFile();
            Path intent = intentFile(0);
            verify();
            var plan = approval.savedPlan();
            var territory = stage.settlement().territory();
            // Native preflight already checked this one exact unoccupied support.
            // No other coordinate or action may be inferred by the cold writer.
            var target = stage.schedule().install().getFirst().point();
            var prepared = order.prepare(before, point -> point.equals(target)
                    ? ShelterScaffoldOrder.Observation.ABSENT : ShelterScaffoldOrder.Observation.UNKNOWN)
                    .ok().toOptional().orElseThrow(() -> new IOException("No approved first scaffold install"));
            var digest = ShelterPlacementJournal.saveScaffoldInstall(intent, plan, territory, checkpointDigest,
                    order, before, prepared, token);
            force(sync, directory);
            verify();
            var permit = ShelterPlacementJournal.loadScaffoldInstall(intent, checkpoint, plan, territory,
                    checkpointDigest, digest, order, before, prepared, token);
            return new MinecraftShelterPlacementProbe.ScaffoldInstall(order, before, prepared, permit, java.util.List.of());
        }
    }

    /** Recheck the live-selected approval and write one exact permanent step before effects. */
    static ShelterPlacementIntent journalPlacement(SavedSelection selection, java.util.Optional<ConfirmedScaffold> scaffold,
            int ordinal, ShelterPlacementIntent intent, DirectorySync sync) throws IOException {
        validatePaidPlacement(selection, ordinal, intent);
        selection.verifyPermanentHandoff(scaffold);
        var directory = selection.directory();
        var file = directory.resolve("placement-" + ordinal + ".lrpi");
        ShelterPlacementJournal.save(file, intent);
        force(sync, directory);
        var loaded = ShelterPlacementJournal.load(file);
        if (!loaded.equals(intent)) throw new IOException("Permanent shelter intent changed");
        return loaded;
    }

    private static void validatePaidPlacement(SavedSelection selection, int ordinal, ShelterPlacementIntent intent)
            throws IOException {
        var stage = selection.approval().stage();
        var plan = selection.approval().savedPlan();
        if (ordinal < 0 || ordinal >= stage.schedule().permanent().size()
                || stage.schedule().permanent().get(ordinal).cellIndex() != intent.cellIndex()
                || plan.requirements().plan().cellAt(intent.cellIndex()).block().isNone()
                || !stage.stock().equals(intent.source()) || !plan.matches(intent)) {
            throw new IOException("Permanent shelter step does not match the selected order");
        }
    }

    /** The caller must exclusively hold the ready, unapplied live debit.
     * Preserve its original record; this companion authorizes observation
     * only, and neither record is replayed on startup. */
    static void journalSupersededPlacement(SavedSelection selection, java.util.Optional<ConfirmedScaffold> scaffold,
            int ordinal, ShelterPlacementIntent original, DirectorySync sync) throws IOException {
        validatePaidPlacement(selection, ordinal, original);
        selection.verifyPermanentHandoff(scaffold);
        var directory = selection.directory();
        var paid = directory.resolve("placement-" + ordinal + ".lrpi");
        var observed = directory.resolve("placement-" + ordinal + ".observed.lrpi");
        if (!ShelterPlacementJournal.load(paid).equals(original)) throw new IOException("Unapplied debit changed");
        var plan = selection.approval().savedPlan();
        var identity = selection.checkpointDigest();
        ShelterPlacementJournal.saveObservedPlacement(observed, plan, identity, ordinal, original.cellIndex());
        force(sync, directory);
        selection.verifyPermanentHandoff(scaffold);
        if (!ShelterPlacementJournal.load(paid).equals(original)) throw new IOException("Unapplied debit changed");
        ShelterPlacementJournal.verifyObservedPlacement(observed, plan, identity, ordinal, original.cellIndex());
    }

    /** Same exclusive ordinal slot for an observation made before any paid intent. */
    static void journalExistingBlock(SavedSelection selection, java.util.Optional<ConfirmedScaffold> scaffold,
            int ordinal, int index, DirectorySync sync) throws IOException {
        var schedule = selection.approval().stage().schedule().permanent();
        if (ordinal < 0 || ordinal >= schedule.size() || schedule.get(ordinal).cellIndex() != index) {
            throw new IOException("Observed block differs from the selected shelter step");
        }
        selection.verifyPermanentHandoff(scaffold);
        var directory = selection.directory();
        var file = directory.resolve("placement-" + ordinal + ".lrpi");
        var plan = selection.approval().savedPlan();
        var identity = selection.checkpointDigest();
        ShelterPlacementJournal.saveObservedPlacement(file, plan, identity, ordinal, index);
        force(sync, directory);
        selection.verifyPermanentHandoff(scaffold);
        ShelterPlacementJournal.verifyObservedPlacement(file, plan, identity, ordinal, index);
    }

    private static void force(DirectorySync sync, Path directory) throws IOException {
        if (sync.force(directory) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Host cannot confirm starter approval directory durability");
        }
    }

    private static String coordinates(io.github.f000nkkk.livingrealms.core.spatial.BlockPoint point) {
        return point.x() + "," + point.y() + "," + point.z();
    }
}
