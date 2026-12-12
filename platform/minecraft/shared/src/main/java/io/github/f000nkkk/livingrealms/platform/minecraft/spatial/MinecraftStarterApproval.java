package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/** Cold, exclusive publication of an inert starter authorization. No game objects cross into this writer. */
record MinecraftStarterApproval(MinecraftShelterStaging stage, ShelterMaterialRequirements requirements) {
    static final PlacementMaterialDemand.Cost SCAFFOLD_COST =
            new PlacementMaterialDemand.Cost(StarterShelterBlueprint.MATERIAL, 1);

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
    java.util.Optional<ScaffoldSelection> publish(Path worldRoot, DirectorySync sync) throws IOException {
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
        return scaffold == null ? java.util.Optional.empty() : java.util.Optional.of(
                new ScaffoldSelection(this, opportunity, scheduleIdentity, scaffold, before));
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

    /** Exact selected zero checkpoint retained by the live approval owner, never rediscovered from a directory. */
    record ScaffoldSelection(MinecraftStarterApproval approval, Path directory, String checkpointDigest,
            ShelterScaffoldOrder order, ShelterScaffoldOrder.Checkpoint before) {
        MinecraftShelterPlacementProbe.ScaffoldInstall publishInstall(
                ShelterPlacementJournal.ScaffoldDebit debit, java.util.UUID token, DirectorySync sync) throws IOException {
            var stage = approval.stage();
            if (!stage.stock().equals(debit.source()) || !SCAFFOLD_COST.equals(debit.cost())) {
                throw new IOException("Wrong approved scaffold barrel or cost");
            }
            Path marker = directory.resolve(APPROVAL);
            Path checkpoint = directory.resolve("scaffold.lrsc");
            Path intent = directory.resolve("first-scaffold.lrsd");
            byte[] expected = approval.authorization(checkpoint, checkpointDigest);
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isDirectory(directory.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Missing or replaced scaffold approval directory");
            }
            verifyAuthorization(marker, expected);
            var plan = approval.savedPlan();
            var territory = stage.settlement().territory();
            var selected = ShelterPlacementJournal.loadScaffold(checkpoint, plan, territory, checkpointDigest);
            if (!selected.checkpoint().equals(before) || !selected.schedule().equals(stage.schedule())
                    || !selected.refuge().equals(stage.refuge())) {
                throw new IOException("Selected first scaffold does not match the live approval");
            }
            // Native preflight already checked this one exact unoccupied support.
            // No other coordinate or action may be inferred by the cold writer.
            var target = stage.schedule().install().getFirst().point();
            var prepared = order.prepare(before, 1, point -> point.equals(target)
                    ? ShelterScaffoldOrder.Observation.ABSENT : ShelterScaffoldOrder.Observation.UNKNOWN)
                    .ok().toOptional().orElseThrow(() -> new IOException("No approved first scaffold install"));
            var digest = ShelterPlacementJournal.saveScaffoldInstall(intent, plan, territory, checkpointDigest,
                    order, before, prepared, token, debit);
            force(sync, directory);
            verifyAuthorization(marker, expected);
            var permit = ShelterPlacementJournal.loadScaffoldInstall(intent, checkpoint, plan, territory,
                    checkpointDigest, digest, order, before, prepared, token, debit);
            return new MinecraftShelterPlacementProbe.ScaffoldInstall(order, before, prepared, permit);
        }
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
