package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftStarterApprovalTest {
    @Test
    void exclusivelySavesApprovedBarrelAndOrderedScaffoldWithoutAdvancingIt(@TempDir Path file) throws IOException {
        for (boolean scaffold : new boolean[]{true, false}) {
            Path world = Files.createDirectory(file.resolve(Boolean.toString(scaffold)));
            var approved = fixture(scaffold);
            var stage = approved.stage();
            assertEquals(scaffold ? java.util.Optional.of(new BlockPoint(4, 64, 5))
                    : java.util.Optional.empty(), stage.firstScaffoldStance());
            approved.publish(world, directory -> DirectorySync.Outcome.FORCED);
            var root = world.resolve("livingrealms-starter-approvals").resolve(stage.settlement().id().toString());
            var selected = root.resolve("approved.lra");
            var bytes = Files.readAllBytes(selected);
            var authors = Files.readAllLines(selected);
            assertEquals(stage.token().toString(), authors.get(1));
            assertEquals(stage.worker().toString(), authors.get(4));
            assertEquals("1,64,2", authors.get(8));
            var plan = ShelterPlacementJournal.loadPlan(root.resolve("starter.lrsp"));
            assertEquals(stage.worker(), plan.worker());
            var route = root.resolve(authors.get(9));
            if (scaffold) {
                var saved = ShelterPlacementJournal.loadScaffold(route, plan, stage.settlement().territory(), authors.get(10));
                assertEquals(stage.schedule(), saved.schedule());
                assertEquals(0, saved.checkpoint().progress().installed());
                assertEquals(0, saved.checkpoint().serial());
            } else {
                var saved = ShelterPlacementJournal.loadSchedule(route, plan, authors.get(10));
                assertEquals(stage.schedule().permanent(), saved.placements());
            }
            assertThrows(IOException.class, () -> approved.publish(world, directory -> DirectorySync.Outcome.FORCED));
            assertArrayEquals(bytes, Files.readAllBytes(selected));
        }
    }

    @Test
    void observedExistingBlockUsesTheExactSelectedOrdinalWithoutCreatingAStockIntent(@TempDir Path world)
            throws IOException {
        var approved = fixture(false);
        var selected = approved.publish(world, directory -> DirectorySync.Outcome.FORCED).orElseThrow();
        var expected = approved.stage().schedule().permanent().getFirst().cellIndex();
        var path = selected.directory().resolve("placement-0.lrpi");
        var other = approved.stage().schedule().permanent().get(1).cellIndex();
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalExistingBlock(selected, java.util.Optional.empty(), 0, other,
                directory -> DirectorySync.Outcome.FORCED));
        assertFalse(Files.exists(path));
        MinecraftStarterApproval.journalExistingBlock(selected, java.util.Optional.empty(), 0, expected, directory -> DirectorySync.Outcome.FORCED);
        var bytes = Files.readAllBytes(path);
        ShelterPlacementJournal.verifyObservedPlacement(path, ShelterPlacementJournal.loadPlan(selected.directory().resolve("starter.lrsp")),
                selected.checkpointDigest(), 0, expected);
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalExistingBlock(selected, java.util.Optional.empty(), 0, expected,
                directory -> DirectorySync.Outcome.FORCED));
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(path));
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }

    @Test
    void firstInstallBindsTheExactSectionAndCannotReplaceAnOutstandingIntent(@TempDir Path world)
            throws IOException {
        var approved = fixture(true);
        var selected = approved.publish(world, directory -> DirectorySync.Outcome.FORCED).orElseThrow();
        var token = new UUID(0, 144);
        var request = selected.publishInstall(token, directory -> DirectorySync.Outcome.FORCED);
        assertEquals(token, request.permit().token());
        assertEquals(approved.stage().schedule().install().getFirst().point(), request.permit().target());
        assertEquals(0, request.before().serial());
        assertEquals(1, request.permit().expectedSuccessor().serial());
        var path = selected.directory().resolve("first-scaffold.lrsf");
        var bytes = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> selected.publishInstall(new UUID(0, 145),
                directory -> DirectorySync.Outcome.FORCED));
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }

    @Test
    void refusesChangedApprovalWithoutAnIntent(@TempDir Path world) throws IOException {
        var approved = fixture(true);
        var selected = approved.publish(world, directory -> DirectorySync.Outcome.FORCED).orElseThrow();
        var token = new UUID(0, 146);
        var marker = selected.directory().resolve("approved.lra");
        Files.writeString(marker, Files.readString(marker).replace("1,64,2", "3,64,3"));
        assertThrows(IOException.class, () -> selected.publishInstall(token,
                directory -> DirectorySync.Outcome.FORCED));
        assertFalse(Files.exists(selected.directory().resolve("first-scaffold.lrsf")));
    }

    @Test
    void whenDurabilityIsUnknownNoPermitEscapesOrOverwritesTheIntent(@TempDir Path world) throws IOException {
        var approved = fixture(true);
        var selected = approved.publish(world, directory -> DirectorySync.Outcome.FORCED).orElseThrow();
        var token = new UUID(0, 147);
        assertThrows(IOException.class, () -> selected.publishInstall(token,
                directory -> DirectorySync.Outcome.UNSUPPORTED));
        var path = selected.directory().resolve("first-scaffold.lrsf");
        var bytes = Files.readAllBytes(path);
        assertThrows(IOException.class, () -> selected.publishInstall(token,
                directory -> DirectorySync.Outcome.FORCED));
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }

    @Test
    void unsupportedDurabilityDoesNotSelectAnOrder(@TempDir Path world) {
        var approved = fixture(true);
        assertThrows(IOException.class, () -> approved.publish(world, directory -> DirectorySync.Outcome.UNSUPPORTED));
        assertFalse(Files.exists(world.resolve("livingrealms-starter-approvals")
                .resolve(approved.stage().settlement().id().toString())));
    }

    @Test
    void placementJournalAcceptsTheExactApprovedOrdinalAndNeverReplacesIt(@TempDir Path world)
            throws IOException {
        var approved = fixture(false);
        var stage = approved.stage();
        var settlement = stage.settlement();
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        var selected = approved.publish(world, sync).orElseThrow();
        int index = stage.schedule().permanent().getFirst().cellIndex();
        var cell = approved.requirements().plan().cellAt(index);
        var material = StarterShelterBlueprint.MATERIAL;
        var intent = new ShelterPlacementIntent(stage.token(), settlement.id(), stage.worker(),
                settlement.revision(), index, settlement.dimension(), cell.point(),
                new NamespacedId("minecraft", "air"), material, stage.stock(), 0, material, 64, 1);
        var file = selected.directory().resolve("placement-0.lrpi");
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalPlacement(selected, java.util.Optional.empty(), 1, intent, sync));
        assertFalse(Files.exists(file));
        assertFalse(Files.exists(selected.directory().resolve("placement-1.lrpi")));
        assertEquals(intent, MinecraftStarterApproval.journalPlacement(selected, java.util.Optional.empty(), 0, intent, sync));
        var bytes = Files.readAllBytes(file);
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalPlacement(selected, java.util.Optional.empty(), 0, intent, sync));
        assertArrayEquals(bytes, Files.readAllBytes(file));
        assertEquals(63, ShelterPlacementJournal.load(file).afterCount());
    }

    @Test
    void paidIntentCanBeSupersededWithoutRewritingOrReplayingItsDebit(@TempDir Path world)
            throws IOException {
        var approved = fixture(false);
        var stage = approved.stage();
        var settlement = stage.settlement();
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        var selected = approved.publish(world, sync).orElseThrow();
        int index = stage.schedule().permanent().getFirst().cellIndex();
        var cell = approved.requirements().plan().cellAt(index);
        var material = StarterShelterBlueprint.MATERIAL;
        var intent = new ShelterPlacementIntent(stage.token(), settlement.id(), stage.worker(),
                settlement.revision(), index, settlement.dimension(), cell.point(),
                new NamespacedId("minecraft", "air"), material, stage.stock(), 0, material, 64, 1);
        var paid = selected.directory().resolve("placement-0.lrpi");
        var observed = selected.directory().resolve("placement-0.observed.lrpi");
        var noScaffolds = java.util.Optional.<MinecraftStarterApproval.ConfirmedScaffold>empty();
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalSupersededPlacement(
                selected, noScaffolds, 0, intent, sync));
        assertFalse(Files.exists(observed));
        MinecraftStarterApproval.journalPlacement(selected, noScaffolds, 0, intent, sync);
        var original = Files.readAllBytes(paid);
        var wrongSlot = new ShelterPlacementIntent(stage.token(), settlement.id(), stage.worker(),
                settlement.revision(), index, settlement.dimension(), cell.point(),
                new NamespacedId("minecraft", "air"), material, stage.stock(), 1, material, 64, 1);
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalSupersededPlacement(
                selected, noScaffolds, 0, wrongSlot, sync));
        assertFalse(Files.exists(observed));

        MinecraftStarterApproval.journalSupersededPlacement(selected, noScaffolds, 0, intent, sync);
        ShelterPlacementJournal.verifyObservedPlacement(observed, ShelterPlacementJournal.loadPlan(selected.directory().resolve("starter.lrsp")),
                selected.checkpointDigest(), 0, index);
        assertThrows(IOException.class, () -> ShelterPlacementJournal.load(observed));
        assertArrayEquals(original, Files.readAllBytes(paid));
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalSupersededPlacement(
                selected, noScaffolds, 0, intent, sync));
    }

    @Test
    void journalsWallAndRoofOnlyAtTheirOwnSelectedOrdinals(@TempDir Path world) throws IOException {
        var approved = fixture(false);
        var stage = approved.stage();
        var settlement = stage.settlement();
        var plan = approved.requirements().plan();
        var order = stage.schedule().permanent();
        DirectorySync sync = directory -> DirectorySync.Outcome.FORCED;
        var selected = approved.publish(world, sync).orElseThrow();
        for (var role : List.of(ShelterPlan.Role.WALL, ShelterPlan.Role.ROOF)) {
            var placement = order.stream().filter(s -> plan.cellAt(s.cellIndex()).role() == role)
                    .findFirst().orElseThrow();
            int ordinal = order.indexOf(placement);
            var cell = plan.cellAt(placement.cellIndex());
            var material = StarterShelterBlueprint.MATERIAL;
            var intent = new ShelterPlacementIntent(stage.token(), settlement.id(), stage.worker(),
                    settlement.revision(), placement.cellIndex(), settlement.dimension(), cell.point(),
                    new NamespacedId("minecraft", "air"), material, stage.stock(), 0, material, 3, 1);
            assertThrows(IOException.class, () -> MinecraftStarterApproval.journalPlacement(selected, java.util.Optional.empty(), 0, intent, sync));
            assertEquals(intent, MinecraftStarterApproval.journalPlacement(selected, java.util.Optional.empty(), ordinal, intent, sync));
            assertEquals(intent, ShelterPlacementJournal.load(selected.directory().resolve("placement-" + ordinal + ".lrpi")));
        }
    }

    @Test
    void firstSaveRequiresTheUnchangedSelectedIntentAndDoesNotAdvanceOnMissingTerrain(@TempDir Path world)
            throws IOException {
        var approved = fixture(true);
        var selected = approved.publish(world, DirectorySync::forceNio).orElseThrow();
        var request = selected.publishInstall(new UUID(0, 144), DirectorySync::forceNio);
        var regions = Files.createDirectory(world.resolve("region"));
        assertTrue(selected.confirmInstall(regions, 5023, request, java.util.Optional.empty(),
                DirectorySync::forceNio).isNone());
        var receipt = selected.directory().resolve("first-scaffold-confirmed.lrsr");
        var successor = selected.directory().resolve("first-scaffold-confirmed.lrsc");
        assertFalse(Files.exists(receipt));
        assertFalse(Files.exists(successor));
        var pending = selected.directory().resolve("first-scaffold.lrsf");
        Files.writeString(pending, "different pending decision");
        assertThrows(IOException.class, () -> selected.confirmInstall(regions, 5023, request,
                java.util.Optional.empty(), DirectorySync::forceNio));
        assertFalse(Files.exists(receipt));
        assertFalse(Files.exists(successor));
    }

    static MinecraftStarterApproval fixture(boolean scaffold) {
        return fixtureSections(scaffold ? 1 : 0);
    }

    static MinecraftStarterApproval fixtureSections(int count) {
        var territory = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(20, 72, 20));
        var origin = new BlockPoint(5, 64, 5);
        var plan = ShelterPlan.create(origin, 5, 5, 3, territory).ok().toOptional().orElseThrow();
        var model = StarterShelterBlueprint.materialize(plan).ok().toOptional().orElseThrow();
        var cost = new PlacementMaterialDemand.Cost(StarterShelterBlueprint.MATERIAL, 1);
        var demand = ShelterMaterialRequirements.resolve(model, b -> some(cost), new MemoryBudget(512_000))
                .ok().toOptional().orElseThrow();
        var placements = new ArrayList<ShelterBuildPlan.Placement>();
        for (int i = 0; i < model.cellCount(); i++) {
            var cell = model.cellAt(i);
            var target = cell.point();
            if (cell.block().isSome()) {
                placements.add(new ShelterBuildPlan.Placement(i, new BlockPoint(target.x(), target.y() + 1, target.z())));
            }
        }
        var realm = new Settlement(new UUID(0, 1), new UUID(0, 2), new NamespacedId("minecraft", "overworld"),
                territory, new Revision(9));
        var refuge = new BlockPoint(3, 64, 5);
        List<ShelterBuildSite.SupportAction> supports = java.util.stream.IntStream.range(0, count)
                .mapToObj(index -> new ShelterBuildSite.SupportAction(
                        new BlockPoint(4, 63, 5 + index), new BlockPoint(4, 64, 5 + index))).toList();
        var stage = new MinecraftShelterStaging(new UUID(0, 3), new UUID(0, 4), realm, new BlockPoint(1, 64, 1),
                true, new BlockPoint(1, 64, 2), plan, territory, refuge,
                new ShelterBuildSite.Schedule(supports, placements, supports.reversed()), 25, MinecraftShelterStaging.Phase.WAITING);
        return new MinecraftStarterApproval(stage, demand);
    }
}
