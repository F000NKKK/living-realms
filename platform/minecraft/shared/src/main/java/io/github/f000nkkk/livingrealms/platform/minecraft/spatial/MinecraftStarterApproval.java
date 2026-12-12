package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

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
    void publish(Path worldRoot, DirectorySync sync) throws IOException {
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
        var plan = new ShelterPlacementJournal.SavedPlan(stage.token(), settlement.id(), stage.worker(),
                settlement.revision(), settlement.dimension(), requirements);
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
        var scheduleIdentity = scaffold == null
                ? ShelterPlacementJournal.saveSchedule(scheduleFile, plan, sequence)
                : ShelterPlacementJournal.saveScaffold(scheduleFile, plan, settlement.territory(),
                        new ShelterPlacementJournal.SavedScaffold(stage.refuge(), stage.schedule(),
                                new ShelterScaffoldOrder.Checkpoint(scaffold.identity(),
                                        new ShelterScaffoldOrder.Progress(0, false, 0), 0)));
        if (scaffold == null) {
            ShelterPlacementJournal.loadSchedule(scheduleFile, loaded, scheduleIdentity);
        } else {
            ShelterPlacementJournal.loadScaffold(scheduleFile, loaded, settlement.territory(), scheduleIdentity);
        }
        force(sync, opportunity);
        // The metadata naming the exact approved source is written last. Without it
        // an interrupted publication is not an approval and is never replayed.
        byte[] authorization = ("LRA1\n" + stage.token() + "\n" + settlement.id() + "\n" + settlement.founder()
                + "\n" + stage.worker() + "\n" + settlement.dimension() + "\n" + settlement.revision().value()
                + "\n" + coordinates(stage.marker()) + "\n" + coordinates(stage.stock())
                + "\n" + scheduleFile.getFileName() + "\n" + scheduleIdentity + "\n").getBytes(StandardCharsets.US_ASCII);
        var selection = opportunity.resolve(APPROVAL);
        AtomicFile.replace(selection, out -> out.write(authorization));
        force(sync, opportunity);
        try (var input = Files.newInputStream(selection, LinkOption.NOFOLLOW_LINKS)) {
            if (!java.util.Arrays.equals(authorization, input.readNBytes(authorization.length + 1))) {
                throw new IOException("Starter approval differs from the selected authorization");
            }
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
