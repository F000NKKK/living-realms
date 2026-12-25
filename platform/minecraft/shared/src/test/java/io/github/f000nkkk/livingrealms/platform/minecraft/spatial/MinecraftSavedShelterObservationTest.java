package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import java.util.Set;
import java.util.List;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

import io.github.f000nkkk.livingrealms.core.knowledge.ConstructionPalette;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;

import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSelectedApproach;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageCheckpoint;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class MinecraftSavedShelterObservationTest {
    private static final int VERSION = 5023;
    private static final int SECTOR = 4096;
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId STONE = new NamespacedId("minecraft", "stone");
    private static final NamespacedId AIR = new NamespacedId("minecraft", "air");
    @TempDir Path directory;

    @Test
    void completedFootprintRequiresEverySavedChunkAndClearanceBeforeAndAfterForce() throws Exception {
        var first = new BlockPoint(510, 64, 510);
        var bounds = new Cuboid(first, new BlockPoint(514, 68, 514));
        var blueprint = ShelterPlan.create(first, 5, 5, 3, bounds).ok().toOptional().orElseThrow();
        var plan = io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint.materialize(blueprint)
                .ok().toOptional().orElseThrow();
        var chunks = MinecraftSavedShelterObservation.footprintChunks(WORLD, bounds);
        assertEquals(Set.of(new ShelterPlacementSaveCoverage.Chunk(WORLD, 31, 31),
                new ShelterPlacementSaveCoverage.Chunk(WORLD, 31, 32),
                new ShelterPlacementSaveCoverage.Chunk(WORLD, 32, 31),
                new ShelterPlacementSaveCoverage.Chunk(WORLD, 32, 32)), Set.copyOf(chunks));
        var forced = new java.util.concurrent.atomic.AtomicInteger();
        DirectorySync counted = path -> { forced.incrementAndGet(); return DirectorySync.forceNio(path); };
        for (var address : chunks.subList(0, 3)) {
            writeFootprintChunk(plan, address, null);
        }
        assertTrue(MinecraftSavedShelterObservation.forceStarterFootprint(
                directory, VERSION, WORLD, bounds, plan, counted).isNone());
        assertEquals(0, forced.get());
        var last = chunks.getLast();
        writeFootprintChunk(plan, last, null);
        assertTrue(MinecraftSavedShelterObservation.forceStarterFootprint(
                directory, VERSION, WORLD, bounds, plan, counted).isSome());
        assertEquals(1, forced.get());

        var interior = new BlockPoint(512, 65, 512);
        assertTrue(MinecraftSavedShelterObservation.forceStarterFootprint(directory, VERSION, WORLD, bounds, plan,
                path -> {
                    writeFootprintChunk(plan, last, interior);
                    return counted.force(path);
                }).isNone());
        assertEquals(2, forced.get());
        assertTrue(MinecraftSavedShelterObservation.forceStarterFootprint(
                directory, VERSION, WORLD, bounds, plan, counted).isNone());
        assertEquals(2, forced.get());

        var roof = new BlockPoint(512, 68, 512);
        writeFootprintChunk(plan, last, roof);
        assertTrue(MinecraftSavedShelterObservation.forceStarterFootprint(
                directory, VERSION, WORLD, bounds, plan, counted).isNone());
        assertEquals(2, forced.get());
    }

    private void writeFootprintChunk(MaterializedShelter plan, ShelterPlacementSaveCoverage.Chunk address,
            BlockPoint inverted) throws IOException {
        writeFootprintChunk(plan, address, inverted, null);
    }

    private void writeFootprintChunk(MaterializedShelter plan, ShelterPlacementSaveCoverage.Chunk address,
            BlockPoint inverted, BlockPoint cleared) throws IOException {
        var root = chunk(address.x(), address.z(), StringTag.valueOf("air"), StringTag.valueOf("cobblestone"), list());
        var states = root.getListOrEmpty("sections").getCompoundOrEmpty(0).getCompoundOrEmpty("block_states");
        var data = new long[256];
        for (int i = 0; i < plan.cellCount(); i++) {
            var cell = plan.cellAt(i);
            var point = cell.point();
            if (!address.equals(ShelterPlacementSaveCoverage.chunkAt(WORLD, point))
                    || (cell.block().isSome() == point.equals(inverted))) continue;
            int index = Math.floorMod(point.x(), 16) + 16 * (Math.floorMod(point.z(), 16)
                    + 16 * Math.floorMod(point.y(), 16));
            data[index / 16] |= 1L << (4 * (index % 16));
        }
        states.putLongArray("data", data);
        if (cleared != null) {
            var empty = chunk(address.x(), address.z(), StringTag.valueOf("air"), null, list())
                    .getListOrEmpty("sections").getCompoundOrEmpty(0);
            empty.putByte("Y", (byte) Math.floorDiv(cleared.y(), 16));
            root.getListOrEmpty("sections").add(empty);
        }
        write(address.x(), address.z(), root);
    }

    @Test
    void selectedStarterBuildContinuesOnlyFromAnExactSavedSection() throws Exception {
        var world = Files.createDirectory(directory.resolve("world"));
        var approval = MinecraftStarterApprovalTest.fixtureSections(2);
        var selected = approval.publish(world, DirectorySync::forceNio).orElseThrow();
        var firstToken = new UUID(0, 144);
        var secondToken = new UUID(0, 145);
        var first = selected.publishInstall(firstToken, DirectorySync::forceNio);
        var a = first.permit().target();
        var b = approval.stage().schedule().install().get(1).point();
        var state = managedScaffoldState();
        var foreign = claimRow(a, approval.stage().token(), secondToken);
        var own = claimRow(a, approval.stage().token(), firstToken);
        var firstJournal = selected.directory().resolve("first-scaffold.lrsf");
        var firstBytes = Files.readAllBytes(firstJournal);
        var original = java.util.Optional.<MinecraftStarterApproval.ConfirmedScaffold>empty();

        write(0, 0, starterScaffoldChunk(state, list(foreign), a));
        assertTrue(selected.confirmInstall(directory, VERSION, first, original, DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(selected.directory().resolve("first-scaffold-confirmed.lrsr")));
        write(0, 0, starterScaffoldChunk(state, list(own), a));
        var witness = selected.confirmInstall(directory, VERSION, first, original, DirectorySync::forceNio)
                .toOptional().orElseThrow();
        assertEquals(1, witness.installed());
        assertThrows(IOException.class, () -> selected.verifyPermanentHandoff(java.util.Optional.of(witness)));
        var schedule = approval.stage().schedule().permanent();
        var firstStep = schedule.getFirst().cellIndex();
        var firstStepFile = selected.directory().resolve("placement-0.lrpi");
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalExistingBlock(selected,
                java.util.Optional.of(witness), 0, firstStep, DirectorySync::forceNio));
        assertFalse(Files.exists(firstStepFile));
        var firstReceipt = selected.directory().resolve("first-scaffold-confirmed.lrsr");
        var receiptBytes = Files.readAllBytes(firstReceipt);
        var nextJournal = selected.directory().resolve("scaffold-1.lrsf");
        ShelterScaffoldOrder.Reader observations = point -> point.equals(a) ? ShelterScaffoldOrder.Observation.OWNED
                : point.equals(b) ? ShelterScaffoldOrder.Observation.ABSENT : ShelterScaffoldOrder.Observation.UNKNOWN;
        write(0, 0, starterScaffoldChunk(state, list(foreign), a));
        assertTrue(selected.publishFollowingInstall(directory, VERSION, witness, observations, secondToken,
                DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(nextJournal));

        var restoredClaim = witness.claims().getFirst();
        assertFalse(MinecraftSavedShelterObservation.forceRestoredScaffold(
                directory, VERSION, WORLD, restoredClaim, path -> {
                    throw new AssertionError("A substituted section must not be forced as a repair");
                }));
        selected.verifyConfirmedScaffold(witness);
        write(0, 0, starterScaffoldChunk(state, list(own), a));
        assertTrue(MinecraftSavedShelterObservation.forceRestoredScaffold(
                directory, VERSION, WORLD, restoredClaim, DirectorySync::forceNio));
        assertArrayEquals(receiptBytes, Files.readAllBytes(firstReceipt));
        var second = selected.publishFollowingInstall(directory, VERSION, witness, observations, secondToken,
                DirectorySync::forceNio).toOptional().orElseThrow();
        assertEquals(b, second.permit().target());
        assertEquals(1, second.installed().size());
        assertEquals(firstToken, second.installed().getFirst().token());
        assertTrue(Files.exists(nextJournal));
        assertTrue(selected.publishFollowingInstall(directory, VERSION, witness, observations, secondToken,
                DirectorySync::forceNio).isNone());
        assertTrue(selected.confirmInstall(directory, VERSION, second, java.util.Optional.of(witness),
                DirectorySync::forceNio).isNone());

        var newClaim = claimRow(b, approval.stage().token(), secondToken);
        write(0, 0, starterScaffoldChunk(state, list(foreign, newClaim), a, b));
        assertTrue(selected.confirmInstall(directory, VERSION, second, java.util.Optional.of(witness),
                DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(selected.directory().resolve("scaffold-1-confirmed.lrsr")));
        write(0, 0, starterScaffoldChunk(state, list(own, newClaim), a, b));
        var done = selected.confirmInstall(directory, VERSION, second, java.util.Optional.of(witness),
                DirectorySync::forceNio).toOptional().orElseThrow();
        assertEquals(2, done.installed());
        selected.verifyPermanentHandoff(java.util.Optional.of(done));
        MinecraftStarterApproval.journalExistingBlock(selected, java.util.Optional.of(done), 0,
                firstStep, DirectorySync::forceNio);
        assertTrue(Files.exists(firstStepFile));
        assertEquals(List.of(firstToken, secondToken), done.claims().stream().map(RealmScaffoldClaim.Installation::token).toList());
        assertThrows(IOException.class, () -> selected.verifyPermanentHandoff(java.util.Optional.empty()));
        var finalReceipt = selected.directory().resolve("scaffold-1-confirmed.lrsr");
        Files.writeString(finalReceipt, "edited receipt");
        assertThrows(IOException.class, () -> selected.verifyPermanentHandoff(java.util.Optional.of(done)));
        assertThrows(IOException.class, () -> MinecraftStarterApproval.journalExistingBlock(selected,
                java.util.Optional.of(done), 1, schedule.get(1).cellIndex(), DirectorySync::forceNio));
        assertFalse(Files.exists(selected.directory().resolve("placement-1.lrpi")));
        assertTrue(Files.exists(selected.directory().resolve("scaffold-1-confirmed.lrsr")));
        assertArrayEquals(receiptBytes, Files.readAllBytes(firstReceipt));
        assertArrayEquals(firstBytes, Files.readAllBytes(firstJournal));
    }

    @Test
    void publishesCompletedScaffoldOnlyAfterExactSavedHouseAndFinalInstallation() throws Exception {
        var world = Files.createDirectory(directory.resolve("world"));
        var approval = MinecraftStarterApprovalTest.fixture(true);
        var stage = approval.stage();
        var selected = approval.publish(world, DirectorySync::forceNio).orElseThrow();
        var token = new UUID(0, 912);
        var first = selected.publishInstall(token, DirectorySync::forceNio);
        var point = first.permit().target();
        write(0, 0, starterScaffoldChunk(managedScaffoldState(), list(claimRow(point, stage.token(), token)), point));
        var installed = selected.confirmInstall(directory, VERSION, first, java.util.Optional.empty(),
                DirectorySync::forceNio).toOptional().orElseThrow();
        var result = selected.directory().resolve("permanent-complete.lrsc");
        assertTrue(selected.publishCompletedScaffold(directory, VERSION, installed, DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(result));
        var receipt = selected.directory().resolve("first-scaffold-confirmed.lrsr");
        byte[] before = Files.readAllBytes(receipt);
        var plan = approval.requirements().plan();
        var site = MinecraftSavedShelterObservation.footprintChunks(WORLD, plan.bounds()).getFirst();
        writeFootprintChunk(plan, site, null);
        Files.writeString(receipt, "edited receipt");
        assertThrows(IOException.class, () -> selected.publishCompletedScaffold(
                directory, VERSION, installed, DirectorySync::forceNio));
        assertFalse(Files.exists(result));
        Files.write(receipt, before);
        var completed = selected.publishCompletedScaffold(directory, VERSION, installed, DirectorySync::forceNio)
                .toOptional().orElseThrow();
        var checkpoint = completed.checkpoint();
        assertSame(installed, completed.installation());
        assertEquals(new ShelterScaffoldOrder.Progress(1, true, 0), checkpoint.progress());
        assertEquals(installed.request().permit().expectedSuccessor().serial() + 1, checkpoint.serial());
        var savedPlan = new ShelterPlacementJournal.SavedPlan(stage.token(), stage.settlement().id(), stage.worker(),
                stage.settlement().revision(), WORLD, approval.requirements());
        assertEquals(checkpoint, ShelterPlacementJournal.loadScaffold(
                result, savedPlan, stage.settlement().territory(), completed.digest()).checkpoint());
        var order = installed.request().order();
        assertEquals(ShelterScaffoldOrder.Kind.REMOVE,
                order.prepare(checkpoint, _ -> ShelterScaffoldOrder.Observation.OWNED)
                        .ok().toOptional().orElseThrow().decision().kind());
        assertTrue(order.prepare(checkpoint, _ -> ShelterScaffoldOrder.Observation.FOREIGN).isErr());
        byte[] archived = Files.readAllBytes(result);
        assertThrows(IOException.class, () -> selected.publishCompletedScaffold(
                directory, VERSION, installed, DirectorySync::forceNio));
        assertArrayEquals(archived, Files.readAllBytes(result));
        assertArrayEquals(before, Files.readAllBytes(receipt));
    }

    @Test
    void acknowledgesOnlyTheSavedReversePrefixWithTheCompletedHouse() throws Exception {
        var world = Files.createDirectory(directory.resolve("world"));
        var approval = MinecraftStarterApprovalTest.fixture(true);
        var selected = approval.publish(world, DirectorySync::forceNio).orElseThrow();
        var token = new UUID(0, 991);
        var first = selected.publishInstall(token, DirectorySync::forceNio);
        var point = first.permit().target();
        var stage = approval.stage();
        write(0, 0, starterScaffoldChunk(managedScaffoldState(), list(claimRow(point, stage.token(), token)), point));
        var installed = selected.confirmInstall(directory, VERSION, first, java.util.Optional.empty(),
                DirectorySync::forceNio).toOptional().orElseThrow();
        var result = selected.directory().resolve("permanent-complete.lrsc");
        var plan = approval.requirements().plan();
        var site = MinecraftSavedShelterObservation.footprintChunks(WORLD, plan.bounds()).getFirst();
        writeFootprintChunk(plan, site, null, point);
        assertThrows(IOException.class, () -> selected.publishCompletedScaffold(directory, VERSION, installed,
                List.of(new BlockPoint(point.x() + 1, point.y(), point.z())), DirectorySync::forceNio));
        assertFalse(Files.exists(result));
        assertTrue(selected.publishCompletedScaffold(directory, VERSION, installed, List.of(point), path -> {
            writeFootprintChunk(plan, site, plan.cellAt(0).point(), point);
            return DirectorySync.forceNio(path);
        }).isNone());
        assertFalse(Files.exists(result));
        writeFootprintChunk(plan, site, null, point);
        var completed = selected.publishCompletedScaffold(directory, VERSION, installed, List.of(point),
                DirectorySync::forceNio).toOptional().orElseThrow();
        assertEquals(new ShelterScaffoldOrder.Progress(1, true, 1), completed.checkpoint().progress());
        assertEquals(installed.request().permit().expectedSuccessor().serial() + 2, completed.checkpoint().serial());
        assertEquals(ShelterScaffoldOrder.Kind.COMPLETE, installed.request().order()
                .prepare(completed.checkpoint(), _ -> ShelterScaffoldOrder.Observation.UNKNOWN)
                .ok().toOptional().orElseThrow().decision().kind());
        assertTrue(Files.exists(result));
    }

    @Test
    void cleanupReachIsBoundedWithoutIntegerWraparound() {
        var refuge = new BlockPoint(3, 64, 5);
        assertTrue(MinecraftShelterPlacementProbe.withinCleanupReach(refuge, new BlockPoint(4, 63, 5)));
        assertFalse(MinecraftShelterPlacementProbe.withinCleanupReach(refuge, refuge));
        assertFalse(MinecraftShelterPlacementProbe.withinCleanupReach(refuge, new BlockPoint(6, 62, 5)));
        assertFalse(MinecraftShelterPlacementProbe.withinCleanupReach(new BlockPoint(Integer.MIN_VALUE, 64, 5),
                new BlockPoint(Integer.MAX_VALUE, 64, 5)));
    }

    @Test
    void selectedCleanupRefusesReplacementAndRequiresTheNativeEffect() throws Exception {
        var world = Files.createDirectory(directory.resolve("world"));
        var approval = MinecraftStarterApprovalTest.fixture(true);
        var selected = approval.publish(world, DirectorySync::forceNio).orElseThrow();
        var token = new UUID(0, 991);
        var first = selected.publishInstall(token, DirectorySync::forceNio);
        var point = first.permit().target();
        var stage = approval.stage();
        write(0, 0, starterScaffoldChunk(managedScaffoldState(), list(claimRow(point, stage.token(), token)), point));
        var installed = selected.confirmInstall(directory, VERSION, first, java.util.Optional.empty(),
                DirectorySync::forceNio).toOptional().orElseThrow();
        var plan = approval.requirements().plan();
        var site = MinecraftSavedShelterObservation.footprintChunks(WORLD, plan.bounds()).getFirst();
        var original = selected.directory().resolve("permanent-complete.lrsc");
        var marker = selected.directory().resolve("cleanup-0.lrc");
        var later = selected.directory().resolve("cleanup-0.lrsc");
        writeFootprintChunk(plan, site, null, point);
        var completion = selected.publishCompletedScaffold(directory, VERSION, installed, DirectorySync::forceNio)
                .toOptional().orElseThrow();
        var completionBytes = Files.readAllBytes(original);
        assertTrue(selected.prepareCleanup(directory, VERSION, completion, DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(marker));

        writeFootprintWithScaffold(plan, site, point, stage.token(), new UUID(0, 992));
        assertTrue(selected.prepareCleanup(directory, VERSION, completion, DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(marker));
        writeFootprintWithScaffold(plan, site, point, stage.token(), token);
        var pending = selected.prepareCleanup(directory, VERSION, completion, DirectorySync::forceNio)
                .toOptional().orElseThrow();
        assertEquals(point, pending.target());
        assertEquals(token, pending.claim().token());
        assertThrows(IOException.class, () -> selected.prepareCleanup(directory, VERSION, completion, DirectorySync::forceNio));
        assertTrue(selected.confirmCleanup(directory, VERSION, pending, DirectorySync::forceNio).isNone());
        assertFalse(Files.exists(later));
        byte[] intent = Files.readAllBytes(marker);
        Files.writeString(marker, "changed");
        writeFootprintChunk(plan, site, null, point);
        assertThrows(IOException.class, () -> selected.confirmCleanup(directory, VERSION, pending, DirectorySync::forceNio));
        assertFalse(Files.exists(later));
        Files.write(marker, intent);
        assertThrows(IOException.class, () -> selected.confirmCleanup(directory, VERSION, pending, path -> {
            Files.writeString(marker, "changed during native sync");
            return DirectorySync.forceNio(path);
        }));
        assertFalse(Files.exists(later));
        Files.write(marker, intent);

        var confirmed = selected.confirmCleanup(directory, VERSION, pending, DirectorySync::forceNio)
                .toOptional().orElseThrow();
        assertEquals(new ShelterScaffoldOrder.Progress(1, true, 1), confirmed.checkpoint().progress());
        assertTrue(selected.prepareCleanup(directory, VERSION, confirmed, DirectorySync::forceNio).isNone());
        assertThrows(IOException.class, () -> selected.confirmCleanup(directory, VERSION, pending, DirectorySync::forceNio));
        assertArrayEquals(completionBytes, Files.readAllBytes(original));
        assertArrayEquals(intent, Files.readAllBytes(marker));
    }

    private void writeFootprintWithScaffold(MaterializedShelter plan, ShelterPlacementSaveCoverage.Chunk site,
            BlockPoint target, UUID order, UUID token) throws IOException {
        var root = chunk(site.x(), site.z(), StringTag.valueOf("air"), StringTag.valueOf("cobblestone"),
                list(claimRow(target, order, token)));
        var states = root.getListOrEmpty("sections").getCompoundOrEmpty(0).getCompoundOrEmpty("block_states");
        var data = new long[256];
        for (int i = 0; i < plan.cellCount(); i++) {
            var cell = plan.cellAt(i);
            var point = cell.point();
            if (cell.block().isNone()) continue;
            int index = Math.floorMod(point.x(), 16) + 16 * (Math.floorMod(point.z(), 16)
                    + 16 * Math.floorMod(point.y(), 16));
            data[index / 16] |= 1L << (4 * (index % 16));
        }
        states.putLongArray("data", data);
        root.getListOrEmpty("sections").add(starterScaffoldChunk(managedScaffoldState(), list(), target)
                .getListOrEmpty("sections").getCompoundOrEmpty(0));
        write(site.x(), site.z(), root);
    }

    private static CompoundTag starterScaffoldChunk(CompoundTag state, ListTag claims, BlockPoint... points) {
        var terrain = scaffoldChunk(state, claims, points);
        terrain.getListOrEmpty("sections").getCompoundOrEmpty(0)
                .putByte("Y", (byte) Math.floorDiv(points[0].y(), 16));
        return terrain;
    }

    private static CompoundTag managedScaffoldState() {
        var state = new CompoundTag();
        state.putString("id", LivingRealmsCore.MOD_ID + ":" + RealmScaffolding.PATH);
        var properties = new CompoundTag();
        properties.putString("managed", "true");
        properties.putString("distance", "0");
        properties.putString("bottom", "false");
        properties.putString("waterlogged", "false");
        state.put("properties", properties);
        return state;
    }

    private static CompoundTag claimRow(BlockPoint target, UUID order, UUID token) {
        var entity = new CompoundTag();
        entity.putInt("x", target.x());
        entity.putInt("y", target.y());
        entity.putInt("z", target.z());
        entity.putString("id", LivingRealmsCore.MOD_ID + ":" + RealmScaffoldClaim.PATH);
        var claim = new CompoundTag();
        claim.putIntArray("order", net.minecraft.core.UUIDUtil.uuidToIntArray(order));
        claim.putIntArray("token", net.minecraft.core.UUIDUtil.uuidToIntArray(token));
        claim.put("position", NbtOps.INSTANCE.createIntList(
                java.util.stream.IntStream.of(target.x(), target.y(), target.z())));
        entity.put("construction_claim", claim);
        return entity;
    }

    @Test
    void savedStorageRequiresBothChestHalvesAndExactTargetComponents() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var pickaxe = Items.DIAMOND_PICKAXE.builtInRegistryHolder();
        pickaxe.bindComponents(DataComponentMap.builder()
                .set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, 1561).set(DataComponents.DAMAGE, 0).build());
        var item = new ItemStack(pickaxe, 1);
        item.setDamageValue(7);
        item.set(DataComponents.CUSTOM_NAME, Component.literal("Survey pick"));
        var registries = RegistryAccess.fromRegistryOfRegistries(
                BuiltInRegistries.REGISTRY);
        var left = new BlockPoint(-1, 64, 0);
        var right = new BlockPoint(0, 64, 0);
        var to = new BlockPoint(512, 64, 0);
        var origin = new ShelterStorageRelocation.Site(
                new NamespacedId("minecraft", "chest"), Cuboid.between(left, right), 54);
        var dest = new ShelterStorageRelocation.Site(
                new NamespacedId("minecraft", "barrel"), Cuboid.between(to, to), 27);
        var source = new SimpleContainer(54);
        source.setItem(2, item);
        var selected = ShelterStorageRelocation.prepareSlotMove(
                MinecraftShelterStorageProbe.contents(origin, source, registries).toOptional().orElseThrow(), 2,
                MinecraftShelterStorageProbe.contents(dest, new SimpleContainer(27), registries)
                        .toOptional().orElseThrow(), 5).toOptional().orElseThrow();
        var order = new ShelterStorageTransferJournal.Selection(
                new UUID(0, 5), new Revision(1), WORLD, 0, selected);
        var pending = directory.resolve("pending.lrst");
        var receipt = MinecraftShelterStorageProbe.prepareSlots(order, source, new SimpleContainer(27), registries)
                .toOptional().orElseThrow().publish(pending, DirectorySync::forceNio);
        var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        var finished = (CompoundTag) ItemStackWithSlot.CODEC.encodeStart(ops,
                new ItemStackWithSlot(5, item)).getOrThrow();
        var held = (CompoundTag) ItemStackWithSlot.CODEC.encodeStart(ops,
                new ItemStackWithSlot(2, item)).getOrThrow();
        write(-1, 0, chunk(-1, 0, chestState("left"), null, list(chest(left, list(held)))));
        write(0, 0, chunk(0, 0, chestState("right"), null, list(chest(right, list(held)))));
        write(32, 0, chunk(32, 0, barrelState(), null, list(barrel(to, list(finished)))));
        assertTrue(MinecraftSavedShelterObservation.observeStorageSave(directory, VERSION, WORLD, pending,
                order, receipt.identity(), registries).isNone()); // Duplicate across saved endpoints.
        write(0, 0, chunk(0, 0, chestState("right"), null, list(chest(right, list()))));
        var evidence = MinecraftSavedShelterObservation.forceStoragePhysicalSave(directory, VERSION, WORLD, pending,
                order, receipt.identity(), registries, DirectorySync::forceNio).toOptional().orElseThrow().saved();
        assertEquals(java.util.Set.of(ShelterPlacementSaveCoverage.chunkAt(WORLD, left),
                ShelterPlacementSaveCoverage.chunkAt(WORLD, right), ShelterPlacementSaveCoverage.chunkAt(WORLD, to)),
                evidence.chunks());
        assertTrue(Files.isRegularFile(pending));
        assertEquals(order, evidence.selection());
        assertEquals(receipt.identity(), evidence.identity());

        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.forceStoragePhysicalSave(
                directory, VERSION, WORLD, pending, order, receipt.identity(), registries, ignored -> DirectorySync.Outcome.UNSUPPORTED));
        assertTrue(MinecraftSavedShelterObservation.forceStoragePhysicalSave(directory, VERSION, WORLD, pending,
                order, receipt.identity(), registries, path -> {
                    write(32, 0, chunk(32, 0, barrelState(), null, list(barrel(to, list()))));
                    return DirectorySync.Outcome.FORCED;
                }).isNone()); // Effect changed between first inspection and reread.

        item.setDamageValue(8);
        var different = (CompoundTag) ItemStackWithSlot.CODEC.encodeStart(ops,
                new ItemStackWithSlot(5, item)).getOrThrow();
        write(32, 0, chunk(32, 0, barrelState(), null, list(barrel(to, list(different)))));
        assertTrue(MinecraftSavedShelterObservation.observeStorageSave(directory, VERSION, WORLD, pending,
                order, receipt.identity(), registries).isNone());
        write(-1, 0, chunk(-1, 0, chestState("right"), null, list(chest(left, list()))));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.observeStorageSave(directory,
                VERSION, WORLD, pending, order, receipt.identity(), registries));
    }

    @Test
    void storageOrderWillNotAdvanceOnLiveSlotsAndReturnsToOriginalSlotNumbers() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var pickaxe = Items.DIAMOND_PICKAXE.builtInRegistryHolder();
        pickaxe.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, 1561).set(DataComponents.DAMAGE, 0).build());
        var first = new ItemStack(pickaxe, 1);
        first.setDamageValue(7);
        var second = new ItemStack(pickaxe, 1);
        second.setDamageValue(11);
        second.set(DataComponents.CUSTOM_NAME, Component.literal("Keep the tool"));
        var source = new SimpleContainer(27);
        source.setItem(3, first);
        source.setItem(19, second);
        var temporary = new SimpleContainer(27);
        var restored = new SimpleContainer(27);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var originalSite = orderBarrel(-16);
        var bufferSite = orderBarrel(512);
        var restoredSite = orderBarrel(1024);
        var record = orderContents(originalSite, source, registries);
        var territory = Cuboid.between(new BlockPoint(-16, 63, 0), new BlockPoint(1024, 65, 0));
        var memory = new MemoryBudget(128L * 1024 * 1024);
        var plan = ShelterStorageRelocation.plan(record, originalSite.footprint(), territory,
                restoredSite, List.of(bufferSite), memory).ok().toOptional().orElseThrow();
        var scope = new ShelterStorageCheckpoint.Scope(new UUID(4, 20), new UUID(0, 25), new Revision(1),
                WORLD, plan.original().site().footprint(), territory);
        var stale = new ShelterStorageCheckpoint.Scope(scope.world(), scope.order(), new Revision(2),
                WORLD, scope.work(), territory);
        var reads = new java.util.ArrayDeque<Runnable>();
        try (var session = new MinecraftShelterStorageOrder.Session(reads::add)) {
            var order = session.start(scope, plan, directory).toOptional().orElseThrow();
            assertTrue(session.start(scope, plan, directory).isNone());
            try (var competing = new MinecraftShelterStorageOrder.Session(reads::add)) {
                assertTrue(competing.start(scope, plan, directory).isNone());
                assertFalse(competing.beginLookup(stale, directory, memory));
                assertTrue(reads.isEmpty());
            }

            assertFalse(order.observeRestoredStorage(scope, orderContents(restoredSite, restored, registries),
                    List.of(orderContents(bufferSite, temporary, registries))));
            for (int ordinal = 0; ordinal < 4; ordinal++) {
                boolean returning = ordinal >= 2;
                var activeSite = returning ? restoredSite : originalSite;
                var active = returning ? restored : source;
                var buffer = List.of(orderContents(bufferSite, temporary, registries));
                assertTrue(order.select(stale, orderContents(activeSite, active, registries), buffer).isNone());
                var step = order.select(scope, orderContents(activeSite, active, registries), buffer)
                        .toOptional().orElseThrow();
                var selection = step.selection();
                assertEquals(ordinal, selection.ordinal());
                assertEquals(directory.resolve(scope.order() + "-" + ordinal + ".lrst").toAbsolutePath(),
                        step.journal());
                int expected = ordinal % 2 == 0 ? 3 : 19;
                assertEquals(expected, returning ? selection.move().targetSlot() : selection.move().sourceSlot());
                order = verifyOrderStep(session, reads, order, plan, scope, stale, step, returning,
                        returning ? temporary : source, returning ? restored : temporary, registries, memory);
                assertTrue(Files.isRegularFile(step.journal()));
                if (ordinal == 1) {
                    buffer = List.of(orderContents(bufferSite, temporary, registries));
                    var empty = orderContents(originalSite, source, registries);
                    assertFalse(order.readyToMoveEmptyOriginal(stale, empty, buffer));
                    assertTrue(order.readyToMoveEmptyOriginal(scope, empty, buffer));
                    assertTrue(order.select(scope, orderContents(restoredSite, restored, registries), buffer).isNone());
                    assertFalse(order.observeRestoredStorage(scope, orderContents(originalSite, source, registries), buffer));
                    assertTrue(order.observeRestoredStorage(scope, orderContents(restoredSite, restored, registries), buffer));
                }
            }
            assertEquals(MinecraftShelterStorageOrder.Phase.VERIFY_CLEANUP, order.phase());
            assertEquals(record.slots(), orderContents(restoredSite, restored, registries).slots());
            assertTrue(ItemStack.matches(first, restored.getItem(3)));
            assertTrue(ItemStack.matches(second, restored.getItem(19)));
            var emptyBuffer = List.of(orderContents(bufferSite, temporary, registries));
            assertTrue(order.readyToRemoveEmptyBuffers(scope, orderContents(restoredSite, restored, registries), emptyBuffer));
            temporary.setItem(26, second.copy());
            assertFalse(order.readyToRemoveEmptyBuffers(scope, orderContents(restoredSite, restored, registries),
                    List.of(orderContents(bufferSite, temporary, registries))));
            session.close();
            assertTrue(session.pollLookup().isNone());
            assertFalse(session.beginLookup(scope, directory, memory));
            assertTrue(session.start(scope, plan, directory).isNone());
            assertFalse(order.readyToRemoveEmptyBuffers(scope, orderContents(restoredSite, restored, registries), emptyBuffer));
            assertEquals(0, memory.reservedBytes());
            try (var successor = new MinecraftShelterStorageOrder.Session(reads::add)) {
                assertTrue(successor.beginLookup(scope, directory, memory));
                reads.remove().run();
                successor.close();
                assertTrue(successor.pollLookup().isNone());
                assertFalse(successor.beginLookup(scope, directory, memory));
                assertEquals(0, memory.reservedBytes());
            }
        }
    }

    private MinecraftShelterStorageOrder verifyOrderStep(MinecraftShelterStorageOrder.Session session,
            java.util.ArrayDeque<Runnable> reads, MinecraftShelterStorageOrder order, ShelterStorageRelocation.Plan plan,
            ShelterStorageCheckpoint.Scope scope, ShelterStorageCheckpoint.Scope stale,
            MinecraftShelterStorageOrder.Step step,
            boolean returning, SimpleContainer from, SimpleContainer to, RegistryAccess registries,
            MemoryBudget memory) throws Exception {
        var selection = step.selection();
        var move = selection.move();
        var worker = new java.util.ArrayDeque<Runnable>();
        var prepared = MinecraftShelterStorageProbe.prepareSlots(selection, from, to, registries)
                .toOptional().orElseThrow();
        var save = new MinecraftShelterStorageCycle.QuiescentSave(directory, VERSION, WORLD, registries,
                DirectorySync::forceNio);
        var key = scope.key(selection.ordinal());
        try (var cycle = new MinecraftShelterStorageCycle(selection, step.journal(), memory, worker::add)) {
            if (selection.ordinal() == 0) {
                var isolated = Files.createDirectory(directory.resolve("failed-checkpoint"));
                var journal = isolated.resolve(step.journal().getFileName());
                try (var failed = new MinecraftShelterStorageCycle(selection, journal, memory, worker::add)) {
                    var separate = MinecraftShelterStorageProbe.prepareSlots(selection, from, to, registries)
                            .toOptional().orElseThrow();
                    assertFalse(order.begin(scope, step, failed, separate, DirectorySync::forceNio));
                    assertTrue(worker.isEmpty());
                    assertTrue(failed.beginOrder(separate, path -> Files.exists(key.file(path))
                            ? DirectorySync.Outcome.UNSUPPORTED : DirectorySync.forceNio(path), key, plan, journal));
                    worker.remove().run();
                    assertEquals(MinecraftShelterStorageCycle.Phase.UNCERTAIN, failed.poll());
                    assertFalse(failed.apply(selection, ignored -> fail("Missing checkpoint durability")));
                    assertTrue(Files.isRegularFile(journal));
                    assertTrue(Files.isRegularFile(key.file(isolated)));
                }
                assertEquals(0, memory.reservedBytes());
                var revokedPath = Files.createDirectory(directory.resolve("revoked-cycle")).resolve(step.journal().getFileName());
                try (var revoked = new MinecraftShelterStorageCycle(selection, revokedPath, memory, worker::add)) {
                    assertTrue(revoked.begin(prepared, DirectorySync::forceNio));
                    revoked.revoke();
                    worker.remove().run();
                    assertEquals(MinecraftShelterStorageCycle.Phase.READY, revoked.poll());
                    assertTrue(revoked.publishedIdentity().isNone());
                    assertFalse(revoked.apply(selection, ignored -> fail("Revoked cycle must not edit inventory")));
                    assertTrue(Files.isRegularFile(revokedPath));
                }
                assertEquals(0, memory.reservedBytes());
            }
            assertFalse(order.begin(stale, step, cycle, prepared, DirectorySync::forceNio));
            assertTrue(worker.isEmpty());
            assertTrue(order.begin(scope, step, cycle, prepared, DirectorySync::forceNio));
            try (var competing = new MinecraftShelterStorageCycle(selection, step.journal(), memory, worker::add)) {
                var duplicate = MinecraftShelterStorageProbe.prepareSlots(selection, from, to, registries)
                        .toOptional().orElseThrow();
                assertFalse(order.begin(scope, step, competing, duplicate, DirectorySync::forceNio));
                assertEquals(1, worker.size());
            }
            worker.remove().run();
            assertEquals(MinecraftShelterStorageCycle.Phase.READY, cycle.poll());
            assertTrue(Files.isRegularFile(key.file(directory)));
            assertTrue(cycle.apply(selection, receipt -> MinecraftShelterStorageProbe.transferSlots(
                    selection, receipt, from, to, registries)));
            var active = returning ? orderContents(move.target(), to, registries)
                    : orderContents(move.source(), from, registries);
            var buffer = returning ? orderContents(move.source(), from, registries)
                    : orderContents(move.target(), to, registries);
            var buffers = List.of(buffer);
            assertFalse(order.confirm(scope, step, cycle, active, buffers), "Memory effects do not advance the order");
            writeOrderBarrel(move.source(), from, registries);
            writeOrderBarrel(move.target(), to, registries);
            // Interrupt the final move of each leg before the live cycle can acknowledge it.
            if (selection.ordinal() % 2 == 0) {
                assertTrue(cycle.verifySave(save));
                assertFalse(order.confirm(scope, step, cycle, active, buffers));
                worker.remove().run();
                assertEquals(MinecraftShelterStorageCycle.Phase.SAVED, cycle.poll());
                assertTrue(cycle.savedAt(selection, step.journal().resolveSibling("other.lrst")).isNone());
                assertFalse(order.confirm(stale, step, cycle, active, buffers));
                assertFalse(order.confirm(scope, step, cycle, active, List.of()));
                // The journalled pair is correct, but another slot changed after the physical save.
                var extra = new ArrayList<>(buffer.slots());
                extra.set(26, some(move.expected()));
                var changed = new ShelterStorageRelocation.Observation(buffer.site(), extra);
                assertFalse(order.confirm(scope, step, cycle, active, List.of(changed)));
                assertTrue(order.select(scope, active, buffers).isNone());
                var freshSource = orderContents(move.source(), from, registries);
                var freshTarget = orderContents(move.target(), to, registries);
                assertTrue(order.confirm(scope, step, cycle, returning ? freshTarget : freshSource,
                        List.of(returning ? freshSource : freshTarget)));
                assertEquals(MinecraftShelterStorageCycle.Phase.CLOSED, cycle.phase());
                assertFalse(order.confirm(scope, step, cycle, active, buffers));
            } else {
                order.hold();
                assertFalse(session.beginLookup(scope, directory, memory));
                assertTrue(reads.isEmpty());
            }
        }
        // Recreate the pending step from the independently addressed file.
        order.hold();
        assertTrue(session.start(scope, plan, directory).isNone());
        assertFalse(session.beginLookup(stale, directory, memory));
        assertTrue(session.beginLookup(scope, directory, new MemoryBudget(0)));
        assertFalse(session.beginLookup(scope, directory, memory));
        assertTrue(session.pollLookup().isNone());
        reads.remove().run();
        assertTrue(session.pollLookup().isSomeAnd(result -> result.isErr()));
        assertTrue(session.start(scope, plan, directory).isNone());
        assertFalse(session.beginLookup(stale, directory, memory));
        assertTrue(session.beginLookup(scope, directory, memory));
        reads.remove().run();
        var cursor = session.pollLookup().toOptional().orElseThrow().ok().toOptional().orElseThrow();
        assertFalse(session.beginLookup(scope, directory, memory));
        assertEquals(key, cursor.key());
        assertEquals(selection.ordinal() % 2 == 0, cursor.physicallySaved());
        var pending = cursor.pending();
        assertEquals(plan, pending.plan());
        assertEquals(selection, pending.selection());
        var identity = pending.identity();
        var savedPlan = pending.plan();
        var changed = new ShelterStorageCheckpoint.Pending(savedPlan, pending.selection(), "invalid");
        var savedStep = pending.selection();
        var active = returning ? orderContents(move.target(), to, registries)
                : orderContents(move.source(), from, registries);
        var buffer = returning ? orderContents(move.source(), from, registries)
                : orderContents(move.target(), to, registries);
        var buffers = List.of(buffer);
        var refused = new MemoryBudget(0);
        try (var recovery = new MinecraftShelterStorageCycle(savedStep, step.journal(), refused, worker::add)) {
            assertFalse(recovery.verifyInterruptedSave(save, cursor));
            assertTrue(worker.isEmpty());
            assertEquals(0, refused.reservedBytes());
        }
        try (var invalid = new MinecraftShelterStorageCycle(savedStep, step.journal(), memory, worker::add)) {
            assertTrue(invalid.verifyInterruptedSave(save, new ShelterStorageCheckpoint.Current(key, changed, false)));
            worker.remove().run();
            assertEquals(MinecraftShelterStorageCycle.Phase.UNCERTAIN, invalid.poll());
            assertTrue(invalid.saved(selection).isNone());
        }
        try (var recovery = new MinecraftShelterStorageCycle(savedStep, step.journal(), memory, worker::add)) {
            assertFalse(session.beginVerification(stale, recovery, save));
            try (var foreignJournal = new MinecraftShelterStorageCycle(savedStep,
                    step.journal().resolveSibling("foreign.lrst"), memory, worker::add)) {
                assertFalse(session.beginVerification(scope, foreignJournal, save));
                assertTrue(worker.isEmpty());
            }
            assertTrue(session.beginVerification(scope, recovery, save));
            try (var duplicate = new MinecraftShelterStorageCycle(savedStep, step.journal(), memory, worker::add)) {
                assertFalse(session.beginVerification(scope, duplicate, save));
                assertEquals(1, worker.size());
            }
            assertFalse(recovery.begin(prepared, DirectorySync::forceNio));
            assertFalse(recovery.apply(selection, ignored -> fail("Recovery must never replay a transfer")));
            assertTrue(session.resume(scope, directory, pending,
                    recovery, active, buffers).isNone());
            worker.remove().run();
            assertEquals(MinecraftShelterStorageCycle.Phase.SAVED, recovery.poll());
            assertTrue(ShelterStorageCheckpoint.current(directory, key.scope(), memory).physicallySaved());
            assertTrue(recovery.savedForLiveOrder(savedStep, step.journal(), scope, savedPlan).isNone());
            assertTrue(session.resume(stale, directory, pending,
                    recovery, active, buffers).isNone());
            assertTrue(session.resume(scope, directory.resolve("other"), pending, recovery, active, buffers).isNone());
            assertTrue(session.resume(scope, directory, changed,
                    recovery, active, buffers).isNone());
            assertTrue(session.resume(scope, directory, pending,
                    recovery, active, List.of()).isNone());
            var foreign = new ShelterStorageCheckpoint.Scope(new UUID(4, 21), scope.order(), scope.approval(),
                    WORLD, scope.work(), scope.territory());
            assertTrue(session.resume(foreign, directory, pending, recovery, active, buffers).isNone());
            if (!returning) {
                var swapped = new ShelterStorageRelocation.Plan(savedPlan.original(), orderBarrel(768),
                        savedPlan.buffers(), savedPlan.transfers());
                var forged = new ShelterStorageCheckpoint.Pending(swapped, savedStep, identity);
                assertTrue(session.resume(scope, directory, forged, recovery, active, buffers).isNone());
            }
            var resumed = session.resume(scope, directory, pending,
                    recovery, active, buffers).toOptional().orElseThrow();
            assertTrue(session.resume(scope, directory, pending,
                    recovery, active, buffers).isNone());
            try (var competing = new MinecraftShelterStorageOrder.Session(reads::add)) {
                assertFalse(competing.beginLookup(scope, directory, memory));
                assertTrue(reads.isEmpty());
                assertTrue(competing.resume(scope, directory, pending, recovery, active, buffers).isNone());
            }
            assertTrue(worker.isEmpty());
            return resumed;
        }
    }

    private static ShelterStorageRelocation.Site orderBarrel(int x) {
        var point = new BlockPoint(x, 64, 0);
        return new ShelterStorageRelocation.Site(new NamespacedId("minecraft", "barrel"),
                Cuboid.between(point, point), 27);
    }

    private static ShelterStorageRelocation.Observation orderContents(ShelterStorageRelocation.Site site,
            SimpleContainer inventory, RegistryAccess registries) {
        return MinecraftShelterStorageProbe.contents(site, inventory, registries).toOptional().orElseThrow();
    }

    private void writeOrderBarrel(ShelterStorageRelocation.Site site, SimpleContainer inventory,
            RegistryAccess registries) throws IOException {
        var point = site.footprint().min();
        int x = Math.floorDiv(point.x(), 16);
        var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        var items = new ArrayList<Tag>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (!inventory.getItem(i).isEmpty()) items.add(ItemStackWithSlot.CODEC.encodeStart(ops,
                    new ItemStackWithSlot(i, inventory.getItem(i))).getOrThrow());
        }
        write(x, 0, chunk(x, 0, barrelState(), null, list(barrel(point, list(items.toArray(Tag[]::new))))));
    }

    @Test
    void cycleMovesNativeStackOnceAndRequiresPersistedEffects() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var pickaxe = Items.DIAMOND_PICKAXE.builtInRegistryHolder();
        pickaxe.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 1)
                .set(DataComponents.MAX_DAMAGE, 1561).set(DataComponents.DAMAGE, 0).build());
        var item = new ItemStack(pickaxe, 1);
        item.setDamageValue(9);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var from = new BlockPoint(-16, 64, 0);
        var to = new BlockPoint(512, 64, 0);
        var kind = new NamespacedId("minecraft", "barrel");
        var origin = new ShelterStorageRelocation.Site(kind, new Cuboid(from, from), 27);
        var dest = new ShelterStorageRelocation.Site(kind, new Cuboid(to, to), 27);
        var source = new SimpleContainer(27);
        var target = new SimpleContainer(27);
        source.setItem(3, item);
        var move = ShelterStorageRelocation.prepareSlotMove(
                MinecraftShelterStorageProbe.contents(origin, source, registries).toOptional().orElseThrow(), 3,
                MinecraftShelterStorageProbe.contents(dest, target, registries).toOptional().orElseThrow(), 4)
                .toOptional().orElseThrow();
        var selection = new ShelterStorageTransferJournal.Selection(new UUID(0, 7), new Revision(1), WORLD, 0, move);
        var foreign = new ShelterStorageTransferJournal.Selection(selection.order(), new Revision(2), WORLD, 0, move);
        var pending = directory.resolve("cycle.lrst");
        var worker = new java.util.ArrayDeque<Runnable>();
        var memory = new MemoryBudget(128L * 1024 * 1024);
        var prepared = MinecraftShelterStorageProbe.prepareSlots(selection, source, target, registries)
                .toOptional().orElseThrow();
        var save = new MinecraftShelterStorageCycle.QuiescentSave(directory, VERSION, WORLD, registries,
                DirectorySync::forceNio);
        try (var cycle = new MinecraftShelterStorageCycle(selection, pending, memory, worker::add)) {
            assertFalse(cycle.verifySave(save));
            assertTrue(cycle.begin(prepared, DirectorySync::forceNio));
            assertFalse(cycle.begin(prepared, DirectorySync::forceNio));
            assertFalse(cycle.apply(selection, ignored -> fail("Must not write before the journal")));
            assertEquals(MinecraftShelterStorageCycle.Phase.JOURNALING, cycle.poll());
            assertFalse(Files.exists(pending));
            assertTrue(memory.reservedBytes() > 0);
            Thread.ofVirtual().start(worker.remove()).join();
            assertEquals(MinecraftShelterStorageCycle.Phase.READY, cycle.poll());
            assertFalse(cycle.apply(foreign, ignored -> fail("Stale selection must not write")));
            assertTrue(cycle.apply(selection, receipt -> {
                assertFalse(cycle.apply(selection, ignored -> fail("Re-entry must not write")));
                return MinecraftShelterStorageProbe.transferSlots(selection, receipt, source, target, registries);
            }));
            assertTrue(source.getItem(3).isEmpty());
            assertTrue(ItemStack.matches(item, target.getItem(4)));
            assertEquals(MinecraftShelterStorageCycle.Phase.WAITING_SAVE, cycle.poll());
            assertTrue(cycle.saved(selection).isNone());
            assertFalse(cycle.apply(selection, ignored -> fail("Must not replay after a memory move")));

            var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
            var row = ItemStackWithSlot.CODEC.encodeStart(ops, new ItemStackWithSlot(4, target.getItem(4))).getOrThrow();
            write(-1, 0, chunk(-1, 0, barrelState(), null, list(barrel(from, list()))));
            write(32, 0, chunk(32, 0, barrelState(), null, list(barrel(to, list(row)))));
            assertTrue(cycle.verifySave(save));
            assertTrue(cycle.saved(selection).isNone());
            assertEquals(MinecraftShelterStorageCycle.Phase.VERIFYING, cycle.poll());
            Thread.ofVirtual().start(worker.remove()).join();
            assertEquals(MinecraftShelterStorageCycle.Phase.SAVED, cycle.poll());
            assertTrue(cycle.saved(selection).isSome());
            assertTrue(cycle.saved(foreign).isNone());
        }
        assertEquals(0, memory.reservedBytes());
        assertTrue(Files.isRegularFile(pending));

        var chunkA = new ShelterPlacementSaveCoverage.Chunk(WORLD, -1, 0);
        var chunkB = new ShelterPlacementSaveCoverage.Chunk(WORLD, 32, 0);
        var loaded = new java.util.HashMap<>(java.util.Map.of(chunkA, new Object(), chunkB, new Object()));
        var queued = new ArrayList<Object>();
        var batch = MinecraftStorageChunkSave.prepare(selection, loaded::get, chunk -> {
            queued.add(chunk);
            return chunk == loaded.get(chunkB); // Destination queues, source refuses.
        });
        assertNotNull(batch);
        var chunkBefore = loaded.put(chunkA, new Object());
        assertFalse(batch.getAsBoolean());
        assertTrue(queued.isEmpty(), "Replaced chunk aborts preflight before any write");
        loaded.remove(chunkA);
        assertNull(MinecraftStorageChunkSave.prepare(selection, loaded::get, queued::add));
        loaded.put(chunkA, chunkBefore);

        source.setItem(3, item);
        target.setItem(4, ItemStack.EMPTY);
        var another = MinecraftShelterStorageProbe.prepareSlots(selection, source, target, registries)
                .toOptional().orElseThrow();
        var partial = directory.resolve("partial.lrst");
        try (var cycle = new MinecraftShelterStorageCycle(selection, partial, memory, worker::add)) {
            assertTrue(cycle.begin(another, DirectorySync::forceNio));
            Thread.ofVirtual().start(worker.remove()).join();
            assertEquals(MinecraftShelterStorageCycle.Phase.READY, cycle.poll());
            assertTrue(cycle.apply(selection, receipt -> MinecraftShelterStorageProbe.transferSlots(
                    selection, receipt, source, target, registries), batch));
            assertEquals(List.of(loaded.get(chunkB), chunkBefore), queued, "Save destination before source");
            assertEquals(MinecraftShelterStorageCycle.Phase.UNCERTAIN, cycle.poll());
            assertTrue(source.getItem(3).isEmpty());
            assertTrue(ItemStack.matches(item, target.getItem(4)));
            assertTrue(cycle.failure().isSome());
            assertTrue(cycle.saved(selection).isNone());
            assertFalse(cycle.verifySave(save));
            assertFalse(cycle.apply(selection, ignored -> fail("Must not replay a partially queued move")));
        }
        assertTrue(Files.isRegularFile(partial));
        assertEquals(0, memory.reservedBytes());

        source.setItem(3, item);
        target.setItem(4, ItemStack.EMPTY);
        var again = MinecraftShelterStorageProbe.prepareSlots(selection, source, target, registries)
                .toOptional().orElseThrow();
        try (var cycle = new MinecraftShelterStorageCycle(selection, pending, memory, worker::add)) {
            assertTrue(cycle.begin(again, DirectorySync::forceNio));
            Thread.ofVirtual().start(worker.remove()).join();
            assertEquals(MinecraftShelterStorageCycle.Phase.UNCERTAIN, cycle.poll());
            assertTrue(cycle.failure().isSome());
            assertFalse(cycle.apply(selection, ignored -> fail("A pending record must not be overwritten")));
        }
        assertEquals(0, memory.reservedBytes());
        assertSame(item, source.getItem(3));
        assertTrue(target.getItem(4).isEmpty());
    }

    private static CompoundTag chestState(String type) {
        var state = new CompoundTag();
        state.putString("id", "minecraft:chest");
        var properties = new CompoundTag();
        properties.putString("facing", "north");
        properties.putString("type", type);
        properties.putString("waterlogged", "false");
        state.put("properties", properties);
        return state;
    }

    private static CompoundTag chest(BlockPoint point, ListTag items) {
        var value = barrel(point, items);
        value.putString("id", "minecraft:chest");
        return value;
    }

    private static ShelterPlacementIntent intent(BlockPoint source, int before, int cost) {
        return new ShelterPlacementIntent(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                new Revision(1), 0, WORLD, new BlockPoint(-16, 64, 0), AIR, STONE,
                source, 3, STONE, before, cost);
    }

    private static CompoundTag barrelState() {
        var state = new CompoundTag();
        state.putString("id", "minecraft:barrel");
        var properties = new CompoundTag();
        properties.putString("facing", "north");
        properties.putString("open", "false");
        state.put("properties", properties);
        return state;
    }

    private static CompoundTag stack(int slot, int count) {
        var stack = new CompoundTag();
        stack.putByte("Slot", (byte) slot);
        stack.putString("id", "minecraft:stone");
        if (count != 1) stack.putInt("count", count);
        return stack;
    }

    private static CompoundTag barrel(BlockPoint source, ListTag items) {
        var row = new CompoundTag();
        row.putString("id", "minecraft:barrel");
        row.putInt("x", source.x());
        row.putInt("y", source.y());
        row.putInt("z", source.z());
        row.put("Items", items);
        return row;
    }

    private static ListTag list(Tag... rows) {
        var list = new ListTag();
        for (var row : rows) list.add(row);
        return list;
    }

    private static CompoundTag chunk(int x, int z, Tag first, Tag second, ListTag entities) {
        var root = new CompoundTag();
        root.putInt("DataVersion", VERSION);
        root.putInt("xPos", x);
        root.putInt("zPos", z);
        root.putString("Status", "minecraft:full");
        var section = new CompoundTag();
        section.putByte("Y", (byte) 4);
        var states = new CompoundTag();
        if (second == null) {
            states.put("palette", list(first));
        } else {
            states.put("palette", list(first, second));
            long[] data = new long[256];
            data[0] = 1L << 4; // local (1,0,0) selects the second palette entry
            states.putLongArray("data", data);
        }
        section.put("block_states", states);
        root.put("sections", list(section));
        root.put("block_entities", entities);
        return root;
    }

    private static CompoundTag scaffoldChunk(CompoundTag state, CompoundTag entity, BlockPoint section) {
        return scaffoldChunk(state, list(entity), section);
    }

    private static CompoundTag scaffoldChunk(CompoundTag state, ListTag entities, BlockPoint... sections) {
        var root = chunk(0, 0, StringTag.valueOf("air"), state, entities);
        var sectionStates = root.getListOrEmpty("sections").getCompoundOrEmpty(0)
                .getCompoundOrEmpty("block_states");
        var data = new long[256];
        for (var section : sections) {
            int index = Math.floorMod(section.x(), 16) + 16 * (Math.floorMod(section.z(), 16)
                    + 16 * Math.floorMod(section.y(), 16));
            data[index / 16] |= 1L << (4 * (index % 16));
        }
        sectionStates.putLongArray("data", data);
        return root;
    }

    /** Serialize with the actual loader's NBT implementation, not a hand-built NBT encoder. */
    private Path write(int x, int z, CompoundTag root) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            NbtIo.write(root, out);
        }
        byte[] payload = buffer.toByteArray();
        int sectors = (payload.length + 5 + SECTOR - 1) / SECTOR;
        var region = ByteBuffer.allocate((sectors + 2) * SECTOR);
        int entry = Math.floorMod(x, 32) + 32 * Math.floorMod(z, 32);
        region.putInt(entry * Integer.BYTES, (2 << 8) | sectors);
        region.position(2 * SECTOR);
        region.putInt(payload.length + 1).put((byte) 3).put(payload);
        return Files.write(directory.resolve("r." + Math.floorDiv(x, 32) + "."
                + Math.floorDiv(z, 32) + ".mca"), region.array());
    }

    @Test
    void realServerSavedWorld() throws IOException {
        var world = System.getProperty("livingrealms.smoke.shelterWorld");
        org.junit.jupiter.api.Assumptions.assumeTrue(world != null, "Explicit isolated server fixture required");
        var expected = ShelterPlacementIntent.Recovery.valueOf(
                System.getProperty("livingrealms.smoke.shelterExpected"));
        assertTrue(expected == ShelterPlacementIntent.Recovery.UNCHANGED
                || expected == ShelterPlacementIntent.Recovery.APPLIED);
        var root = Path.of(world);
        // level.dat is gzip-compressed NBT; use the actual saved world's version.
        int version;
        try (var input = new DataInputStream(new java.util.zip.GZIPInputStream(
                Files.newInputStream(root.resolve("level.dat"))))) {
            var level = NbtIo.read(input, net.minecraft.nbt.NbtAccounter.create(32L * 1024 * 1024));
            var data = level.getCompound("Data").orElseThrow(() -> new IOException("Missing level data"));
            version = data.getInt("DataVersion").orElseThrow(() -> new IOException("Missing level data version"));
        }
        var intent = new ShelterPlacementIntent(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3),
                new Revision(1), 0, WORLD, new BlockPoint(15, 100, 0), AIR, STONE,
                new BlockPoint(16, 100, 0), 3, STONE, 32, 2);
        // 26.3 may relocate the overworld dimension directory. Do not select
        // an arbitrary matching region elsewhere in the world.
        var modern = root.resolve("dimensions/minecraft/overworld/region");
        var legacy = root.resolve("region");
        if (Files.isDirectory(modern) == Files.isDirectory(legacy)) {
            throw new IOException("Missing or ambiguous overworld region directory");
        }
        var observed = MinecraftSavedShelterObservation.read(
                Files.isDirectory(modern) ? modern : legacy, version, intent);
        var expectedObservation = expected == ShelterPlacementIntent.Recovery.UNCHANGED
                ? new ShelterPlacementIntent.Observation(AIR, STONE, 32)
                : new ShelterPlacementIntent.Observation(STONE, STONE, 30);
        assertEquals(expectedObservation, observed);
        assertEquals(expected, intent.classify(some(observed)));
    }

    @Test
    void persistedPrefixChecksExactSolidsClearanceAndBlockEntities() throws IOException {
        var point = new BlockPoint(-16, 64, 0);
        var next = new BlockPoint(-15, 64, 0);
        var stone = new MaterializedShelter.Cell(point, ShelterPlan.Role.FLOOR, some(STONE));
        var clear = new MaterializedShelter.Cell(next, ShelterPlan.Role.CLEARANCE, none());
        var wrong = new MaterializedShelter.Cell(point, ShelterPlan.Role.FLOOR,
                some(new NamespacedId("minecraft", "dirt")));
        var reader = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD);
        var match = ShelterPlacementJournal.PrefixObservation.MATCH;
        var conflict = ShelterPlacementJournal.PrefixObservation.CONFLICT;
        var unavailable = ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
        assertEquals(unavailable, reader.prefix(WORLD, stone));
        assertEquals(unavailable, reader.prefix(new NamespacedId("minecraft", "the_nether"), stone));
        for (String air : new String[]{"air", "minecraft:cave_air", "void_air", "water"}) {
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), StringTag.valueOf(air), list()));
            reader = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD);
            assertEquals(match, reader.prefix(WORLD, stone));
            assertEquals(conflict, reader.prefix(WORLD, wrong));
            assertEquals(air.equals("air") || air.equals("minecraft:cave_air") ? match : conflict,
                    reader.prefix(WORLD, clear));
        }
        write(-1, 0, chunk(-1, 0, barrelState(), null, list()));
        assertEquals(conflict, new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD)
                .prefix(WORLD, stone));
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list(barrel(point, list()))));
        assertEquals(conflict, new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD)
                .prefix(WORLD, stone));
    }

    @Test
    void boundColdReaderRejectsForeignPendingAndCanReadAfterFailedChunkLookup() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        var reader = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION, WORLD);
        assertThrows(IOException.class, () -> reader.pending(intent));
        var path = write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(),
                list(barrel(intent.source(), list(stack(3, 30))))));
        var bytes = Files.readAllBytes(path);
        assertEquals(some(new ShelterPlacementIntent.Observation(STONE, STONE, 30)), reader.pending(intent));
        var wrongDimension = new MinecraftSavedShelterObservation.ColdReader(directory, VERSION,
                new NamespacedId("minecraft", "the_nether"));
        assertThrows(IOException.class, () -> wrongDimension.pending(intent));
        assertArrayEquals(bytes, Files.readAllBytes(path));
    }

    @Test
    void scaffoldRecoveryRequiresExactOwnedBlockButNeverReadsOrChangesTheBarrel(@TempDir Path journals) throws IOException {
        var origin = new BlockPoint(8, 64, 8);
        var refuge = new BlockPoint(7, 65, 10);
        var target = new BlockPoint(7, 64, 9);
        var source = new BlockPoint(512, 64, 0);
        var plot = new Cuboid(origin, new BlockPoint(12, 68, 12));
        var site = new Cuboid(new BlockPoint(6, 63, 6), new BlockPoint(14, 69, 14));
        var territory = new Cuboid(new BlockPoint(0, 63, 0), new BlockPoint(513, 69, 14));
        var budget = new MemoryBudget(512_000);
        var shape = ShelterPlan.create(origin, 5, 5, 3, plot).ok().toOptional().orElseThrow();
        var family = new NamespacedId("livingrealms", "stone");
        var pref = new MaterializedShelter.Preference(family, java.util.Set.of());
        var material = new ConstructionPalette.Candidate(STONE, family, java.util.Set.of(
                new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof")), 96, true);
        var model = MaterializedShelter.create(shape, pref, pref, pref, java.util.List.of(material))
                .ok().toOptional().orElseThrow();
        var cost = new PlacementMaterialDemand.Cost(STONE, 1);
        var requirements = ShelterMaterialRequirements.resolve(model, state -> some(cost), budget)
                .ok().toOptional().orElseThrow();
        var approved = new ShelterPlacementJournal.SavedPlan(new UUID(1, 2), new UUID(3, 4), new UUID(5, 6),
                new Revision(7), WORLD, requirements);
        var permanent = ShelterBuildSite.plan(model, site, refuge, 512, budget, STONE::equals,
                point -> point.y() == 63 || (point.y() == 64 && !plot.contains(point))
                        ? ShelterBuildSite.Sample.SOLID_SUPPORT : ShelterBuildSite.Sample.OPEN)
                .ok().toOptional().orElseThrow();
        var action = new ShelterBuildSite.SupportAction(target, refuge);
        var secondTarget = new BlockPoint(target.x(), target.y(), target.z() + 1);
        var second = new ShelterBuildSite.SupportAction(secondTarget, refuge);
        var thirdTarget = new BlockPoint(target.x(), target.y(), target.z() + 2);
        var third = new ShelterBuildSite.SupportAction(thirdTarget, refuge);
        var schedule = new ShelterBuildSite.Schedule(List.of(action, second, third), permanent,
                List.of(third, second, action));
        var order = ShelterScaffoldOrder.bind(approved, refuge, territory, schedule).ok().toOptional().orElseThrow();
        var checkpoint = new ShelterScaffoldOrder.Checkpoint(order.identity(),
                new ShelterScaffoldOrder.Progress(0, false, 0), 0);
        var prepared = order.prepare(checkpoint, p -> ShelterScaffoldOrder.Observation.ABSENT).ok()
                .toOptional().orElseThrow();
        var checkpointFile = journals.resolve("scaffold.lrsc");
        String chosen = ShelterPlacementJournal.saveScaffold(checkpointFile, approved, territory,
                new ShelterPlacementJournal.SavedScaffold(refuge, schedule, checkpoint));
        var token = new UUID(8, 9);
        var pending = journals.resolve("pending.lrsf");
        String ticket = ShelterPlacementJournal.saveScaffoldInstall(pending, approved, territory,
                chosen, order, checkpoint, prepared, token);
        var permit = ShelterPlacementJournal.loadScaffoldInstall(pending, checkpointFile, approved, territory,
                chosen, ticket, order, checkpoint, prepared, token);

        var state = new CompoundTag();
        state.putString("id", (LivingRealmsCore.MOD_ID + ":" + RealmScaffolding.PATH));
        var properties = new CompoundTag();
        properties.putString("managed", "true");
        properties.putString("distance", "0");
        properties.putString("bottom", "false");
        properties.putString("waterlogged", "false");
        state.put("properties", properties);
        var entity = new CompoundTag();
        entity.putInt("x", target.x());
        entity.putInt("y", target.y());
        entity.putInt("z", target.z());
        entity.putString("id", (LivingRealmsCore.MOD_ID + ":" + RealmScaffoldClaim.PATH));
        var claim = new CompoundTag();
        claim.putIntArray("order", net.minecraft.core.UUIDUtil.uuidToIntArray(approved.order()));
        claim.putIntArray("token", net.minecraft.core.UUIDUtil.uuidToIntArray(token));
        claim.put("position", NbtOps.INSTANCE.createIntList(java.util.stream.IntStream.of(target.x(), target.y(), target.z())));
        entity.put("construction_claim", claim);

        Path stock = write(32, 0, chunk(32, 0, barrelState(), null, list(barrel(source, list(stack(3, 32))))));
        Path block = write(0, 0, chunk(0, 0, StringTag.valueOf("air"), null, list()));
        assertEquals(ShelterPlacementIntent.Recovery.UNCHANGED,
                MinecraftSavedShelterObservation.observeScaffoldSave(directory, VERSION, WORLD, permit));
        write(0, 0, scaffoldChunk(state, entity, target));
        assertEquals(ShelterPlacementIntent.Recovery.APPLIED,
                MinecraftSavedShelterObservation.observeScaffoldSave(directory, VERSION, WORLD, permit));
        var originalStock = Files.readAllBytes(stock);
        var originalBlock = Files.readAllBytes(block);
        assertTrue(MinecraftSavedShelterObservation.forceScaffoldPhysicalSave(directory, VERSION, WORLD, permit,
                path -> DirectorySync.Outcome.FORCED));
        assertArrayEquals(originalStock, Files.readAllBytes(stock));
        assertArrayEquals(originalBlock, Files.readAllBytes(block));
        var receiptFile = journals.resolve("receipt.lrsr");
        var successorFile = journals.resolve("successor.lrsc");
        var initialBytes = Files.readAllBytes(checkpointFile);
        var pendingBytes = Files.readAllBytes(pending);
        assertEquals(MinecraftSavedShelterObservation.SelectedPublication.UNCONFIRMED,
                MinecraftSavedShelterObservation.publishScaffoldSave(directory, VERSION, WORLD, receiptFile,
                        successorFile, approved, territory, permit, path -> DirectorySync.Outcome.FORCED,
                        expected -> none()));
        assertFalse(Files.exists(receiptFile));
        assertEquals(MinecraftSavedShelterObservation.SelectedPublication.UNCERTAIN,
                MinecraftSavedShelterObservation.publishScaffoldSave(directory, VERSION, WORLD, receiptFile,
                        successorFile, approved, territory, permit, path -> DirectorySync.Outcome.FORCED,
                        expected -> some(chosen))); // not even the expected file, let alone the successor
        assertFalse(Files.exists(receiptFile));

        var next = permit.expectedSuccessor();
        assertEquals(1, next.serial());
        assertEquals(1, next.progress().installed());
        String successorIdentity = ShelterPlacementJournal.saveScaffold(successorFile, approved, territory,
                new ShelterPlacementJournal.SavedScaffold(refuge, schedule, next));
        var syncs = new ArrayList<Path>();
        assertEquals(MinecraftSavedShelterObservation.SelectedPublication.DURABLE,
                MinecraftSavedShelterObservation.publishScaffoldSave(directory, VERSION, WORLD, receiptFile,
                        successorFile, approved, territory, permit, path -> {
                            syncs.add(path);
                            return DirectorySync.Outcome.FORCED;
                        }, expected -> {
                            assertEquals(next, expected);
                            return some(successorIdentity);
                        }));
        assertEquals(List.of(directory, journals, journals), syncs);
        var receipt = ShelterPlacementJournal.loadScaffoldReceipt(receiptFile, successorFile, approved, territory,
                permit, successorIdentity);
        assertEquals(next, receipt.successor());
        assertEquals(ticket, receipt.installIdentity());
        assertArrayEquals(initialBytes, Files.readAllBytes(checkpointFile));
        assertArrayEquals(pendingBytes, Files.readAllBytes(pending));
        assertEquals(MinecraftSavedShelterObservation.SelectedPublication.UNCONFIRMED,
                MinecraftSavedShelterObservation.publishScaffoldSave(directory, VERSION, WORLD, receiptFile,
                        successorFile, approved, territory, permit, path -> fail("existing receipt must not force"),
                        expected -> fail("existing receipt must not repeat logical mutation")));

        var continuation = new MinecraftSavedShelterObservation.ScaffoldContinuation(checkpointFile, chosen,
                pending, receiptFile, successorFile, successorIdentity, journals.resolve("next.lrsf"));
        var first = new MinecraftShelterPlacementProbe.ScaffoldInstall(order, checkpoint, prepared, permit, List.of());
        var follow = new UUID(8, 11);
        ShelterScaffoldOrder.Reader observations = point -> point.equals(target)
                ? ShelterScaffoldOrder.Observation.OWNED : point.equals(secondTarget)
                ? ShelterScaffoldOrder.Observation.ABSENT : ShelterScaffoldOrder.Observation.UNKNOWN;
        var sync = (DirectorySync) path -> DirectorySync.Outcome.FORCED;
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, continuation, observations, token, sync).isNone());
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, continuation, point -> ShelterScaffoldOrder.Observation.ABSENT,
                follow, sync).isNone()); // cannot turn a missing first section into a second install
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, continuation, point -> ShelterScaffoldOrder.Observation.OWNED,
                follow, sync).isNone()); // cannot adopt the unacknowledged second section
        write(0, 0, chunk(0, 0, state, null, list(entity)));
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, continuation, observations, follow, sync).isNone());
        assertFalse(Files.exists(continuation.nextIntent())); // archive disagrees with reported empty target
        write(0, 0, scaffoldChunk(state, entity, target));
        var unsupported = new MinecraftSavedShelterObservation.ScaffoldContinuation(checkpointFile, chosen,
                pending, receiptFile, successorFile, successorIdentity, journals.resolve("next-uncertain.lrsf"));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.journalFollowingScaffold(
                directory, VERSION, WORLD, approved, territory, first, unsupported, observations, follow,
                path -> DirectorySync.Outcome.UNSUPPORTED));
        assertTrue(Files.exists(unsupported.nextIntent()));
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, unsupported, observations, follow, sync).isNone());
        Files.delete(pending);
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.journalFollowingScaffold(
                directory, VERSION, WORLD, approved, territory, first, continuation, observations, follow, sync));
        assertFalse(Files.exists(continuation.nextIntent()));
        Files.write(pending, pendingBytes);
        var secondInstall = MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, continuation, observations, follow, sync).toOptional().orElseThrow();
        assertEquals(secondTarget, secondInstall.permit().target());
        assertEquals(next, secondInstall.before());
        assertEquals(2, secondInstall.permit().expectedSuccessor().progress().installed());
        var expectedClaim = new RealmScaffoldClaim.Installation(permit.orderId(), token,
                new BlockPos(target.x(), target.y(), target.z()));
        assertEquals(List.of(expectedClaim), secondInstall.installed());
        assertTrue(secondInstall.matchesInstalled(pos -> java.util.Optional.of(expectedClaim)));
        assertFalse(secondInstall.matchesInstalled(pos -> java.util.Optional.empty()));
        assertFalse(secondInstall.matchesInstalled(pos -> java.util.Optional.of(
                new RealmScaffoldClaim.Installation(permit.orderId(), follow, pos))));
        assertThrows(IllegalArgumentException.class, () -> new MinecraftShelterPlacementProbe.ScaffoldInstall(
                order, secondInstall.before(), secondInstall.prepared(), secondInstall.permit(), List.of()));

        var wrongOrder = new RealmScaffoldClaim.Installation(new UUID(100, 200), token, expectedClaim.position());
        var wrongPoint = new RealmScaffoldClaim.Installation(permit.orderId(), token,
                expectedClaim.position().above());
        for (var invalidClaim : List.of(wrongOrder, wrongPoint)) {
            assertThrows(IllegalArgumentException.class, () -> new MinecraftShelterPlacementProbe.ScaffoldInstall(
                    order, secondInstall.before(), secondInstall.prepared(), secondInstall.permit(), List.of(invalidClaim)));
        }
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, first, continuation, observations, follow, sync).isNone());
        assertArrayEquals(originalStock, Files.readAllBytes(stock));
        assertArrayEquals(originalBlock, Files.readAllBytes(block));
        assertArrayEquals(pendingBytes, Files.readAllBytes(pending));

        var secondEntity = entity.copy();
        secondEntity.putInt("z", secondTarget.z());
        var secondClaim = secondEntity.getCompoundOrEmpty("construction_claim");
        secondClaim.putIntArray("token", net.minecraft.core.UUIDUtil.uuidToIntArray(follow));
        secondClaim.put("position", NbtOps.INSTANCE.createIntList(java.util.stream.IntStream.of(
                secondTarget.x(), secondTarget.y(), secondTarget.z())));
        write(0, 0, scaffoldChunk(state, list(entity, secondEntity), target, secondTarget));
        var secondSuccessor = journals.resolve("second-successor.lrsc");
        var secondReceipt = journals.resolve("second-receipt.lrsr");
        String secondDigest = ShelterPlacementJournal.saveScaffold(secondSuccessor, approved, territory,
                new ShelterPlacementJournal.SavedScaffold(refuge, schedule, secondInstall.permit().expectedSuccessor()));
        assertEquals(MinecraftSavedShelterObservation.SelectedPublication.DURABLE,
                MinecraftSavedShelterObservation.publishScaffoldSave(directory, VERSION, WORLD, secondReceipt,
                        secondSuccessor, approved, territory, secondInstall.permit(), sync, expected -> some(secondDigest)));
        var thirdContinuation = new MinecraftSavedShelterObservation.ScaffoldContinuation(successorFile,
                successorIdentity, continuation.nextIntent(), secondReceipt, secondSuccessor, secondDigest,
                journals.resolve("third.lrsf"));
        ShelterScaffoldOrder.Reader later = point -> point.equals(target) || point.equals(secondTarget)
                ? ShelterScaffoldOrder.Observation.OWNED : point.equals(thirdTarget)
                ? ShelterScaffoldOrder.Observation.ABSENT : ShelterScaffoldOrder.Observation.UNKNOWN;
        var thirdToken = new UUID(8, 12);
        // The latest receipt and second section are genuine, but the first section is gone.
        write(0, 0, scaffoldChunk(state, list(secondEntity), secondTarget));
        assertEquals(ShelterPlacementIntent.Recovery.APPLIED,
                MinecraftSavedShelterObservation.observeScaffoldSave(directory, VERSION, WORLD, secondInstall.permit()));
        assertTrue(MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD, approved,
                territory, secondInstall, thirdContinuation, later, thirdToken, sync).isNone());
        assertFalse(Files.exists(thirdContinuation.nextIntent()));
        write(0, 0, scaffoldChunk(state, list(entity, secondEntity), target, secondTarget));
        var thirdInstall = MinecraftSavedShelterObservation.journalFollowingScaffold(directory, VERSION, WORLD,
                approved, territory, secondInstall, thirdContinuation, later, thirdToken, sync)
                .toOptional().orElseThrow();
        assertEquals(thirdTarget, thirdInstall.permit().target());
        assertEquals(2, thirdInstall.installed().size());
        assertArrayEquals(originalStock, Files.readAllBytes(stock));

        write(0, 0, chunk(0, 0, StringTag.valueOf("air"), null, list()));
        assertEquals(ShelterPlacementIntent.Recovery.UNCHANGED,
                MinecraftSavedShelterObservation.observeScaffoldSave(directory, VERSION, WORLD, permit));
        claim.putIntArray("token", net.minecraft.core.UUIDUtil.uuidToIntArray(new UUID(8, 10)));
        write(0, 0, scaffoldChunk(state, entity, target));
        assertEquals(ShelterPlacementIntent.Recovery.CONFLICT,
                MinecraftSavedShelterObservation.observeScaffoldSave(directory, VERSION, WORLD, permit));
    }

    @Test
    void archivedRecoveryChecksSavedPrefixBeforePendingAndNeverMutatesRecords() throws IOException {
        var origin = new BlockPoint(-16, 64, 0);
        var plot = new Cuboid(origin, new BlockPoint(-9, 74, 10));
        var geometry = ShelterPlan.create(origin, 6, 7, 4, plot).ok().toOptional().orElseThrow();
        var family = new NamespacedId("livingrealms", "material/mineral");
        var pref = new MaterializedShelter.Preference(family, java.util.Set.of());
        var tags = java.util.Set.of(new NamespacedId("livingrealms", "construction/floor"),
                new NamespacedId("livingrealms", "construction/wall"),
                new NamespacedId("livingrealms", "construction/roof"));
        var material = new io.github.f000nkkk.livingrealms.core.knowledge.ConstructionPalette.Candidate(
                STONE, family, tags, 300, true);
        var plan = MaterializedShelter.create(geometry, pref, pref, pref, java.util.List.of(material))
                .ok().toOptional().orElseThrow();
        var requirements = io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements.resolve(
                plan, state -> some(new io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand.Cost(STONE, 2)),
                new io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget(64)).ok().toOptional().orElseThrow();
        var seed = intent(new BlockPoint(512, 64, 0), 32, 2);
        var approved = new ShelterPlacementJournal.SavedPlan(seed.order(), seed.settlement(), seed.worker(),
                seed.approval(), WORLD, requirements);
        var archive = directory.resolve("approved.lrps");
        var pending = directory.resolve("pending.lrpj");
        var receipt = directory.resolve("applied.lrpc");
        ShelterPlacementJournal.savePlan(archive, approved);
        var first = new ShelterPlacementIntent(seed.order(), seed.settlement(), seed.worker(), seed.approval(),
                0, WORLD, plan.cellAt(0).point(), AIR, STONE, seed.source(), 3, STONE, 32, 2);
        var second = new ShelterPlacementIntent(seed.order(), seed.settlement(), seed.worker(), seed.approval(),
                1, WORLD, plan.cellAt(1).point(), AIR, STONE, seed.source(), 3, STONE, 30, 2);
        // Both first paid floor cells are in the same section and chunk.
        for (var step : java.util.List.of(first, second)) {
            assertEquals(-1, Math.floorDiv(step.target().x(), 16));
            assertEquals(4, Math.floorDiv(step.target().y(), 16));
            assertEquals(0, Math.floorDiv(step.target().z(), 16));
        }
        var checkpoint = new io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.AppliedCheckpoint(
                first, new io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder.Progress(
                        1, plan.cellCount(),
                        io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder.Status.READY));
        ShelterPlacementJournal.saveCheckpoint(receipt, checkpoint);
        ShelterPlacementJournal.save(pending, second);
        var archiveBytes = Files.readAllBytes(archive);
        var pendingBytes = Files.readAllBytes(pending);
        var receiptBytes = Files.readAllBytes(receipt);
        var sequence = ShelterPlacementJournal.RecoverySequence.PREDECESSOR;
        var selectedPlacements = new ArrayList<ShelterBuildPlan.Placement>();
        for (int i = 0; i < plan.cellCount(); i++) {
            var cell = plan.cellAt(i);
            if (cell.block().isNone()) continue;
            var at = cell.point();
            selectedPlacements.add(new ShelterBuildPlan.Placement(i, new BlockPoint(at.x(), at.y() + 1, at.z())));
        }
        // The selected sequence pays for cell 1 first. Cell 0 is not a
        // prerequisite for that checkpoint even though it precedes it geometrically.
        Collections.swap(selectedPlacements, 0, 1);
        var selectedPath = directory.resolve("route.lrsq");
        var selectedIdentity = ShelterPlacementJournal.saveSchedule(selectedPath, approved,
                new ShelterPlacementJournal.SavedSchedule(new BlockPoint(-18, 64, 0), selectedPlacements));
        var selected = ShelterSelectedApproach.load(selectedPath, approved, selectedIdentity);
        var checkpointForSecond = new ShelterPlacementJournal.SelectedCheckpoint(selectedIdentity, 0, second);


        // A missing prefix blocks the pending read even though its barrel is also missing.
        var missing = MinecraftSavedShelterObservation.inspect(directory, VERSION, WORLD, archive, pending, receipt);
        assertEquals(sequence, missing.sequence());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(0,
                ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)), missing.prefix());
        assertTrue(missing.pendingState().isNone());

        write(-1, 0, chunk(-1, 0, StringTag.valueOf("dirt"), null, list()));
        var conflict = MinecraftSavedShelterObservation.inspect(directory, VERSION, WORLD, archive, pending, receipt);
        assertEquals(sequence, conflict.sequence());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(0,
                ShelterPlacementJournal.PrefixObservation.CONFLICT)), conflict.prefix());
        assertTrue(conflict.pendingState().isNone());

        var targetRegion = write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list()));
        var missingStock = MinecraftSavedShelterObservation.inspect(directory, VERSION, WORLD, archive, pending, receipt);
        assertEquals(sequence, missingStock.sequence());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(1,
                ShelterPlacementJournal.PrefixObservation.MATCH)), missingStock.prefix());
        assertEquals(some(ShelterPlacementIntent.Recovery.UNAVAILABLE), missingStock.pendingState());
        var live = new ShelterWorkReservations.AppliedCheckpoint(second,
                new ShelterConstructionOrder.Progress(2, plan.cellCount(), ShelterConstructionOrder.Status.READY));
        write(32, 0, chunk(32, 0, StringTag.valueOf("barrel"), null,
                list(barrel(seed.source(), list(stack(3, 30))))));
        assertEquals(ShelterPlacementJournal.RecoveryFinding.BLOCK_ONLY,
                MinecraftSavedShelterObservation.inspect(directory, VERSION, WORLD, archive, pending, receipt)
                        .finding());
        assertTrue(MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION, WORLD,
                archive, pending, receipt, live).isNone());
        assertTrue(MinecraftSavedShelterObservation.observeSelectedAppliedSave(directory, VERSION, WORLD,
                pending, selected, checkpointForSecond).isNone());
        var sourceRegion = write(32, 0, chunk(32, 0, StringTag.valueOf("barrel"), null,
                list(barrel(seed.source(), list(stack(3, 28))))));

        // The inverse torn save retains the settled prefix but not the pending block.
        var oldTarget = chunk(-1, 0, StringTag.valueOf("stone"), StringTag.valueOf("air"), list());
        var states = oldTarget.getList("sections").orElseThrow().getCompound(0).orElseThrow()
                .getCompound("block_states").orElseThrow();
        long[] data = new long[256];
        int offset = Math.floorMod(second.target().z(), 16) * 16 + Math.floorMod(second.target().x(), 16);
        data[offset / 16] = 1L << (4 * (offset % 16));
        states.putLongArray("data", data);
        write(-1, 0, oldTarget);
        assertEquals(ShelterPlacementJournal.RecoveryFinding.ITEM_ONLY,
                MinecraftSavedShelterObservation.inspect(directory, VERSION, WORLD, archive, pending, receipt)
                        .finding());
        assertTrue(MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION, WORLD,
                archive, pending, receipt, live).isNone());
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list()));
        var targetBytes = Files.readAllBytes(targetRegion);
        var sourceBytes = Files.readAllBytes(sourceRegion);
        var applied = MinecraftSavedShelterObservation.inspect(directory, VERSION, WORLD, archive, pending, receipt);
        assertEquals(sequence, applied.sequence());
        assertEquals(some(new ShelterPlacementJournal.PrefixCheck(1,
                ShelterPlacementJournal.PrefixObservation.MATCH)), applied.prefix());
        assertEquals(some(ShelterPlacementIntent.Recovery.APPLIED), applied.pendingState());
        var physical = MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION, WORLD,
                archive, pending, receipt, live).toOptional().orElseThrow();
        assertSame(live, physical.checkpoint());
        assertEquals(new ShelterPlacementIntent.Observation(STONE, STONE, 28), physical.observation());
        // Keep the paid target, but remove canonical cell 0 from the native save.
        var onlySelected = chunk(-1, 0, StringTag.valueOf("stone"), StringTag.valueOf("air"), list());
        var selectedStates = onlySelected.getList("sections").orElseThrow().getCompound(0).orElseThrow()
                .getCompound("block_states").orElseThrow();
        long[] onlySelectedStates = new long[256];
        onlySelectedStates[0] = 1L;
        selectedStates.putLongArray("data", onlySelectedStates);
        write(-1, 0, onlySelected);
        var selectedEvidence = MinecraftSavedShelterObservation.observeSelectedAppliedSave(directory, VERSION, WORLD,
                pending, selected, checkpointForSecond).toOptional().orElseThrow();
        assertSame(checkpointForSecond, selectedEvidence.checkpoint());
        assertEquals(physical.observation(), selectedEvidence.observation());
        assertEquals(physical.chunks(), selectedEvidence.chunks());
        var directoryCalls = new java.util.concurrent.atomic.AtomicInteger();
        var forced = MinecraftSavedShelterObservation.forceSelectedPhysicalSave(directory, VERSION, WORLD,
                pending, selected, checkpointForSecond, path -> {
                    assertEquals(directory, path);
                    directoryCalls.incrementAndGet();
                    return DirectorySync.Outcome.FORCED;
                });
        assertEquals(some(selectedEvidence), forced);
        assertEquals(1, directoryCalls.get());

        var selectedReceipt = directory.resolve("selected.lrsp");
        var selectedUnconfirmed = MinecraftSavedShelterObservation.SelectedPublication.UNCONFIRMED;
        var selectedDurable = MinecraftSavedShelterObservation.SelectedPublication.DURABLE;
        var selectedUncertain = MinecraftSavedShelterObservation.SelectedPublication.UNCERTAIN;
        var journalLock = Files.createDirectory(directory.resolve("journal"));
        var abortReceipt = journalLock.resolve("unconfirmed.lrsp");
        assertEquals(selectedUnconfirmed, MinecraftSavedShelterObservation.publishSelectedSave(directory, VERSION, WORLD,
                pending, selectedReceipt, selected, none(), checkpointForSecond,
                path -> DirectorySync.Outcome.FORCED, saved -> none()));
        assertEquals(selectedUnconfirmed, MinecraftSavedShelterObservation.publishSelectedSave(directory, VERSION, WORLD,
                pending, selectedReceipt, selected, none(), checkpointForSecond,
                path -> DirectorySync.Outcome.FORCED, saved -> some(new ShelterPlacementJournal.SelectedCheckpoint(
                        saved.sequenceIdentity(), saved.ordinal(), saved.intent()))));
        assertFalse(Files.exists(selectedReceipt));

        var order = new ArrayList<String>();
        assertEquals(selectedDurable, MinecraftSavedShelterObservation.publishSelectedSave(directory, VERSION, WORLD,
                pending, journalLock.resolve("applied.lrsp"), selected, none(), checkpointForSecond, path -> {
                    order.add(path.equals(directory) ? "region" : "receipt");
                    return DirectorySync.Outcome.FORCED;
                }, saved -> {
                    order.add("logical");
                    assertSame(checkpointForSecond, saved);
                    return some(saved);
                }));
        assertEquals(List.of("region", "logical", "receipt"), order);
        assertEquals(checkpointForSecond,
                ShelterPlacementJournal.loadSelectedCheckpoint(journalLock.resolve("applied.lrsp"), selected));
        assertArrayEquals(pendingBytes, Files.readAllBytes(pending));
        assertEquals(selectedUncertain, MinecraftSavedShelterObservation.publishSelectedSave(directory, VERSION, WORLD,
                pending, abortReceipt, selected, none(), checkpointForSecond,
                path -> path.equals(directory) ? DirectorySync.Outcome.FORCED : DirectorySync.Outcome.UNSUPPORTED,
                saved -> some(saved)));
        assertTrue(Files.exists(abortReceipt)); // uncertain means it may already exist
        assertArrayEquals(pendingBytes, Files.readAllBytes(pending));
        assertEquals(selectedUncertain, MinecraftSavedShelterObservation.publishSelectedSave(directory, VERSION, WORLD,
                pending, abortReceipt, selected, none(), checkpointForSecond,
                path -> DirectorySync.Outcome.FORCED, saved -> some(saved)));

        var changedReceipt = journalLock.resolve("changed.lrsp");
        assertEquals(selectedUnconfirmed, MinecraftSavedShelterObservation.publishSelectedSave(directory, VERSION, WORLD,
                pending, changedReceipt, selected, none(), checkpointForSecond, path -> DirectorySync.Outcome.FORCED,
                saved -> {
                    write(32, 0, chunk(32, 0, StringTag.valueOf("barrel"), null,
                            list(barrel(seed.source(), list(stack(3, 30))))));
                    return some(saved);
                }));
        assertFalse(Files.exists(changedReceipt));
        write(32, 0, chunk(32, 0, StringTag.valueOf("barrel"), null,
                list(barrel(seed.source(), list(stack(3, 28))))));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.forceSelectedPhysicalSave(
                directory, VERSION, WORLD, pending, selected, checkpointForSecond,
                path -> DirectorySync.Outcome.UNSUPPORTED));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.forceSelectedPhysicalSave(
                directory, VERSION, WORLD, pending, selected, checkpointForSecond,
                path -> { throw new UnsupportedOperationException("test provider"); }));
        assertTrue(MinecraftSavedShelterObservation.forceSelectedPhysicalSave(directory, VERSION, WORLD,
                pending, selected, checkpointForSecond, path -> {
                    // Simulate violation of the caller's quiescent-save requirement.
                    write(32, 0, chunk(32, 0, StringTag.valueOf("barrel"), null,
                            list(barrel(seed.source(), list(stack(3, 30))))));
                    return DirectorySync.Outcome.FORCED;
                }).isNone());
        assertTrue(MinecraftSavedShelterObservation.forceSelectedPhysicalSave(directory, VERSION, WORLD,
                pending, selected, checkpointForSecond, path -> fail("no barrier on partial effects")).isNone());
        write(32, 0, chunk(32, 0, StringTag.valueOf("barrel"), null,
                list(barrel(seed.source(), list(stack(3, 28))))));
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list()));
        var wrongOrdinal = new ShelterPlacementJournal.SelectedCheckpoint(selectedIdentity, 1, second);
        assertTrue(MinecraftSavedShelterObservation.observeSelectedAppliedSave(directory, VERSION, WORLD,
                pending, selected, wrongOrdinal).isNone());
        assertTrue(MinecraftSavedShelterObservation.observeSelectedAppliedSave(directory, VERSION,
                new NamespacedId("minecraft", "the_nether"), pending, selected, checkpointForSecond).isNone());

        assertEquals(Set.of(new ShelterPlacementSaveCoverage.Chunk(WORLD, -1, 0),
                new ShelterPlacementSaveCoverage.Chunk(WORLD, 32, 0)), physical.chunks());
        assertFalse(new ShelterPlacementSaveCoverage(live, physical.chunks(), false).covers(live));
        assertTrue(MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION, WORLD,
                archive, pending, receipt, checkpoint).isNone()); // prior, not the live placement
        var invalid = new ShelterWorkReservations.AppliedCheckpoint(second,
                new ShelterConstructionOrder.Progress(1, plan.cellCount(), ShelterConstructionOrder.Status.READY));
        assertTrue(MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION, WORLD,
                archive, pending, receipt, invalid).isNone());
        assertTrue(MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION - 1, WORLD,
                archive, pending, receipt, live).isNone());
        assertTrue(MinecraftSavedShelterObservation.observeAppliedSave(directory, VERSION,
                new NamespacedId("minecraft", "the_nether"), archive, pending, receipt, live).isNone());

        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.inspect(directory, VERSION,
                new NamespacedId("minecraft", "the_nether"), archive, pending, receipt));
        assertArrayEquals(archiveBytes, Files.readAllBytes(archive));
        assertArrayEquals(pendingBytes, Files.readAllBytes(pending));
        assertArrayEquals(receiptBytes, Files.readAllBytes(receipt));
        assertArrayEquals(targetBytes, Files.readAllBytes(targetRegion));
        assertArrayEquals(sourceBytes, Files.readAllBytes(sourceRegion));

        // A catalog is not sufficient while the intent remains unresolved.
        var catalog = directory.resolve("completed.lrbc");
        ShelterPlacementJournal.saveCompletedCatalog(catalog, List.of());
        var budget = new MemoryBudget(ShelterWorkReservations.MEMORY_BYTES);
        var unresolved = ShelterPlacementJournal.readApprovedRecovery(archive, pending, receipt);
        assertTrue(MinecraftSavedShelterObservation.recoverCatalog(directory, VERSION, WORLD, catalog,
                budget, MemoryBackend.HEAP, List.of(unresolved), List.of(), item -> fail("unexpected stock read"))
                .isErrAnd(new ShelterWorkReservations.RecoveryRejected(seed.order(),
                        ShelterWorkReservations.Admission.UNRESOLVED_JOURNAL)::equals));
        assertEquals(0, budget.reservedBytes());

        // Synthetic fixture only: remove the pending record to exercise the
        // cleared-checkpoint entry point. This does not establish reconciliation.
        ShelterPlacementJournal.remove(pending, second);
        var cleared = ShelterPlacementJournal.readApprovedRecovery(archive, pending, receipt);
        var foreign = new NamespacedId("minecraft", "the_nether");
        var missingCatalog = directory.resolve("absent.lrbc");
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.recoverCatalog(
                directory, VERSION, foreign, missingCatalog, budget, MemoryBackend.HEAP,
                List.of(cleared), List.of(), item -> fail("unexpected stock read")));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.recoverCatalog(
                directory, VERSION, foreign, missingCatalog, budget, MemoryBackend.HEAP,
                List.of(), List.of(cleared), item -> fail("unexpected stock read")));
        assertTrue(MinecraftSavedShelterObservation.recoverCatalog(directory, VERSION, WORLD, missingCatalog,
                budget, MemoryBackend.HEAP, java.util.Collections.nCopies(ShelterWorkReservations.CAPACITY + 1, cleared),
                List.of(), item -> fail("unexpected stock read"))
                .isErrAnd(ShelterWorkReservations.Admission.CAPACITY::equals));
        assertEquals(0, budget.reservedBytes());

        // Saved region fixture: mismatching version must stop before stock.
        assertTrue(MinecraftSavedShelterObservation.recoverCatalog(directory, VERSION - 1, WORLD, catalog,
                budget, MemoryBackend.HEAP, List.of(cleared), List.of(), item -> fail("unexpected stock read"))
                .isErrAnd(new ShelterWorkReservations.RecoveryRejected(seed.order(),
                        new ShelterWorkReservations.PrefixRejected(new ShelterPlacementJournal.PrefixCheck(
                                0, ShelterPlacementJournal.PrefixObservation.UNAVAILABLE)))::equals));
        assertEquals(0, budget.reservedBytes());
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        try (var work = MinecraftSavedShelterObservation.recoverCatalog(directory, VERSION, WORLD, catalog,
                budget, MemoryBackend.HEAP, List.of(cleared), List.of(), item -> {
                    assertEquals(STONE, item);
                    reads.incrementAndGet();
                    return some(1000);
                }).ok().toOptional().orElseThrow()) {
            assertEquals(checkpoint.progress(), work.progress(seed.order()).toOptional().orElseThrow());
            // The fixture uses one material and one fixed unit cost.
            // Compare against public demand minus the acknowledged first debit.
            assertEquals(1, requirements.demand().size());
            assertEquals(STONE, requirements.demand().getFirst().item());
            assertEquals(requirements.demand().getFirst().count() - first.cost(), work.reserved(STONE));
            assertEquals(1, reads.get());
            assertTrue(work.completedSnapshot().isEmpty());
        }
        assertEquals(0, budget.reservedBytes());

        // Exercise the same native recovery through the shared server owner.
        var lifecycle = new io.github.f000nkkk.livingrealms.platform.runtime.ServerSimulationLifecycle();
        assertThrows(IllegalStateException.class, () -> MinecraftShelterStartup.attachCatalog(
                lifecycle, directory, VERSION, WORLD, catalog, budget, MemoryBackend.HEAP,
                List.of(cleared), List.of(), item -> fail("unexpected stock read")));
        lifecycle.start();
        try {
            assertThrows(IOException.class, () -> MinecraftShelterStartup.attachCatalog(
                    lifecycle, directory, VERSION, WORLD, missingCatalog, budget, MemoryBackend.HEAP,
                    List.of(cleared), List.of(), item -> fail("unexpected stock read")));
            assertTrue(MinecraftShelterStartup.attachCatalog(lifecycle, directory, VERSION - 1, WORLD,
                    catalog, budget, MemoryBackend.HEAP, List.of(cleared), List.of(),
                    item -> fail("unexpected stock read")).isErr());
            assertEquals(0, budget.reservedBytes());
            var attached = MinecraftShelterStartup.attachCatalog(lifecycle, directory, VERSION, WORLD,
                    catalog, budget, MemoryBackend.HEAP, List.of(cleared), List.of(), item -> some(1000))
                    .ok().toOptional().orElseThrow();
            assertEquals(checkpoint.progress(), attached.work().progress(seed.order()).toOptional().orElseThrow());
            assertEquals(requirements.demand().getFirst().count() - first.cost(), attached.work().reserved(STONE));
            assertEquals(ShelterWorkReservations.MEMORY_BYTES, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> MinecraftShelterStartup.attachCatalog(
                    lifecycle, directory, VERSION, WORLD, catalog, budget, MemoryBackend.HEAP,
                    List.of(cleared), List.of(), item -> fail("unexpected stock read")));
            lifecycle.tick();
            var closed = new java.util.concurrent.atomic.AtomicBoolean();
            lifecycle.stop(() -> {
                assertTrue(attached.placement().stopped());
                assertEquals(0, budget.reservedBytes());
                closed.set(true);
            });
            assertTrue(closed.get());
            assertThrows(IllegalStateException.class, attached.work()::completedSnapshot);
        } finally {
            lifecycle.stop();
        }
        assertEquals(0, budget.reservedBytes());
        // Exercise persisted independent order inventory and canonical directory.
        var recordDirectory = Files.createDirectory(directory.resolve("orders"));
        Files.copy(archive, recordDirectory.resolve(seed.order() + ".lrps"));
        Files.copy(receipt, recordDirectory.resolve(seed.order() + ".lrpc"));
        var manifest = directory.resolve("orders.lrbi");
        var foreignManifest = directory.resolve("foreign.lrbi");
        ShelterPlacementJournal.saveExpectedOrders(manifest,
                new ShelterPlacementJournal.ExpectedOrders(WORLD, List.of(seed.order())));
        ShelterPlacementJournal.saveExpectedOrders(foreignManifest,
                new ShelterPlacementJournal.ExpectedOrders(new NamespacedId("minecraft", "the_nether"),
                        List.of(seed.order())));
        lifecycle.start();
        try {
            assertThrows(IOException.class, () -> MinecraftShelterStartup.attachManifest(lifecycle,
                    directory, VERSION, WORLD, catalog, recordDirectory, foreignManifest, budget,
                    MemoryBackend.HEAP, item -> fail("unexpected stock read")));
            assertEquals(0, budget.reservedBytes());
            var attached = MinecraftShelterStartup.attachManifest(lifecycle, directory, VERSION, WORLD,
                    catalog, recordDirectory, manifest, budget, MemoryBackend.HEAP, item -> some(1000))
                    .ok().toOptional().orElseThrow();
            assertEquals(checkpoint.progress(), attached.work().progress(seed.order()).toOptional().orElseThrow());
        } finally {
            lifecycle.stop();
        }
        assertEquals(0, budget.reservedBytes());
        var generationPath = directory.resolve("generation.lrbg");
        var inventory = new ShelterPlacementJournal.ExpectedOrders(WORLD, List.of(seed.order()));
        ShelterPlacementJournal.saveRecoveryGeneration(generationPath,
                new ShelterPlacementJournal.RecoveryGeneration(7, inventory, List.of(),
                        io.github.f000nkkk.livingrealms.core.knowledge.ShelterRecoveryDirectory.fingerprint(
                                recordDirectory, inventory)));
        lifecycle.start();
        try {
            assertThrows(IOException.class, () -> MinecraftShelterStartup.attachGeneration(lifecycle,
                    directory, VERSION, WORLD, generationPath, 8, recordDirectory,
                    budget, MemoryBackend.HEAP, item -> fail("unexpected stock read")));
            assertEquals(0, budget.reservedBytes());
            var attached = MinecraftShelterStartup.attachGeneration(lifecycle, directory, VERSION, WORLD,
                    generationPath, 7, recordDirectory, budget, MemoryBackend.HEAP, item -> some(1000))
                    .ok().toOptional().orElseThrow();
            assertEquals(checkpoint.progress(), attached.work().progress(seed.order()).toOptional().orElseThrow());
            assertEquals(requirements.demand().getFirst().count() - first.cost(), attached.work().reserved(STONE));
        } finally {
            lifecycle.stop();
        }
        assertEquals(0, budget.reservedBytes());
        var generationRoot = Files.createDirectory(directory.resolve("generations"));
        var selectedDirectory = Files.createDirectory(generationRoot.resolve("7"));
        var selectedRecords = Files.createDirectory(selectedDirectory.resolve("records"));
        Files.copy(generationPath, selectedDirectory.resolve("generation.lrbg"));
        Files.copy(archive, selectedRecords.resolve(seed.order() + ".lrps"));
        Files.copy(receipt, selectedRecords.resolve(seed.order() + ".lrpc"));
        lifecycle.start();
        try {
            assertThrows(IOException.class, () -> MinecraftShelterStartup.attachSelectedGeneration(lifecycle,
                    directory, VERSION, WORLD, generationRoot, budget, MemoryBackend.HEAP,
                    item -> fail("unexpected stock read")));
            assertEquals(0, budget.reservedBytes());
            var marker = generationRoot.resolve("selected.lrbs");
            var proofCalls = new java.util.concurrent.atomic.AtomicInteger();
            var barriers = new java.util.ArrayList<Path>();
            var proof = new ShelterPlacementJournal.GenerationSaveAuthority() {
                @Override
                public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) {
                    proofCalls.incrementAndGet();
                    assertEquals(7, candidate.generation().generation());
                    assertEquals(checkpoint.progress(), candidate.records().incomplete().getFirst()
                            .evidence().receipt().toOptional().orElseThrow().progress());
                    return true; // Synthetic fixture, not real native durability.
                }

                @Override
                public void forceDirectory(Path path) {
                    barriers.add(path);
                }
            };
            assertThrows(IOException.class, () -> MinecraftShelterStartup.publishSavedGeneration(
                    directory, VERSION - 1, WORLD, generationRoot, 0, 7, proof));
            assertEquals(0, proofCalls.get());
            assertTrue(barriers.isEmpty());
            assertFalse(Files.exists(marker));
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("dirt"), null, list()));
            assertThrows(IOException.class, () -> MinecraftShelterStartup.publishSavedGeneration(
                    directory, VERSION, WORLD, generationRoot, 0, 7, proof));
            assertEquals(0, proofCalls.get());
            assertTrue(barriers.isEmpty());
            assertFalse(Files.exists(marker));
            Files.write(targetRegion, targetBytes);
            MinecraftShelterStartup.publishSavedGeneration(directory, VERSION, WORLD, generationRoot, 0, 7, proof);
            assertEquals(1, proofCalls.get());
            assertEquals(List.of(selectedRecords, selectedDirectory, generationRoot, generationRoot), barriers);
            var attached = MinecraftShelterStartup.attachSelectedGeneration(lifecycle,
                    directory, VERSION, WORLD, generationRoot, budget, MemoryBackend.HEAP, item -> some(1000))
                    .ok().toOptional().orElseThrow();
            assertEquals(checkpoint.progress(), attached.work().progress(seed.order()).toOptional().orElseThrow());
            assertEquals(requirements.demand().getFirst().count() - first.cost(), attached.work().reserved(STONE));
        } finally {
            lifecycle.stop();
        }
        assertEquals(0, budget.reservedBytes());
        assertFalse(Files.exists(pending));
        assertArrayEquals(archiveBytes, Files.readAllBytes(archive));
        assertArrayEquals(receiptBytes, Files.readAllBytes(receipt));
        assertArrayEquals(targetBytes, Files.readAllBytes(targetRegion));
        assertArrayEquals(sourceBytes, Files.readAllBytes(sourceRegion));
    }

    @Test
    void transportStockProofRequiresExactSavedImageAndAllThreeJournalRecords() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var stoneHolder = Items.STONE.builtInRegistryHolder();
        if (!stoneHolder.areComponentsBound()) {
            stoneHolder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
        }
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var point = new BlockPoint(0, 64, 0);
        var order = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order(
                new UUID(0, 81), new UUID(0, 82), new UUID(0, 83), WORLD,
                new BlockPoint(16, 64, 0), point, STONE, 32,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.NORMAL);
        var selected = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                order, new UUID(0, 84),
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT);
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, registries);
        var stone = new com.google.gson.JsonObject();
        stone.add("item", ItemStack.CODEC.encodeStart(ops, new ItemStack(Items.STONE, 32)).getOrThrow());
        var before = new com.google.gson.JsonArray();
        var after = new com.google.gson.JsonArray();
        for (int i = 0; i < 27; i++) {
            before.add(new com.google.gson.JsonObject());
            after.add(i == 3 ? stone.deepCopy() : new com.google.gson.JsonObject());
        }
        var cell = new com.google.gson.JsonObject();
        cell.addProperty("index", 0);
        cell.add("before", stone.deepCopy());
        cell.add("after", new com.google.gson.JsonObject());
        var cargoImage = new com.google.gson.JsonArray();
        cargoImage.add(cell);
        var image = new com.google.gson.JsonObject();
        image.add("stock_before", before);
        image.add("stock_after", after);
        image.add("cargo", cargoImage);
        byte[] bytes = image.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var journal = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.intentPath(directory, selected);
        var admission = journal.resolveSibling(journal.getFileName() + ".admission");
        var receipt = journal.resolveSibling(journal.getFileName() + ".receipt");
        DirectorySync sync = ignored -> DirectorySync.Outcome.FORCED;
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(admission, selected, new byte[]{1}, sync);
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(journal, selected, bytes, sync);
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(receipt, selected,
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes), sync);
        write(0, 0, chunk(0, 0, barrelState(), null, list(barrel(point, list(stack(3, 32))))));
        var stockProof = MinecraftSavedShelterObservation.forceTransportStock(directory, VERSION, WORLD,
                journal, selected, registries, sync).toOptional().orElseThrow();
        assertEquals(selected, stockProof.selected());
        var domain = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders();
        assertTrue(domain.submit(order));
        var assigned = domain.assign(order.id(), selected.worker(), 32, 32, 32).orElseThrow();
        var carrying = domain.pickedUp(assigned, 32).orElseThrow();
        var archive = new MinecraftTransportArchive();
        var checkpointFile = net.minecraft.resources.Identifier.fromNamespaceAndPath("livingrealms", "transport_orders")
                .withSuffix(".dat").resolveAgainst(directory);
        Files.createDirectories(checkpointFile.getParent());
        assertTrue(MinecraftTransportArchive.forceConfirmedDelivery(directory, VERSION, journal, selected, sync).isEmpty());
        archive.capture(domain);
        writeTransportSavedData(checkpointFile, MinecraftTransportArchive.CODEC.encodeStart(NbtOps.INSTANCE, archive)
                .getOrThrow());
        assertTrue(MinecraftTransportArchive.forceConfirmedDelivery(directory, VERSION, journal, selected, sync).isEmpty());
        assertTrue(domain.abandonPublication(domain.holdPublication(carrying, selected.transfer()).orElseThrow()));
        var confirmed = domain.recoverConfirmedDeposit(domain.current(order.id()).orElseThrow(), selected).orElseThrow();
        archive.capture(domain);
        var confirmedData = MinecraftTransportArchive.CODEC.encodeStart(NbtOps.INSTANCE, archive).getOrThrow();
        writeTransportSavedData(checkpointFile, confirmedData);
        var checkpoint = MinecraftTransportArchive.forceConfirmedDelivery(directory, VERSION, journal, selected, sync)
                .orElseThrow();
        assertEquals(stockProof.evidenceIdentity(), checkpoint.evidenceIdentity());
        assertTrue(MinecraftTransportArchive.forceConfirmedDelivery(directory, VERSION + 1, journal, selected, sync).isEmpty());
        assertThrows(IOException.class, () -> MinecraftTransportArchive.forceConfirmedDelivery(
                directory, VERSION, journal, selected, ignored -> DirectorySync.Outcome.UNSUPPORTED));

        var pocketFile = net.minecraft.resources.Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets")
                .withSuffix(".dat").resolveAgainst(directory);
        var reserved = new CompoundTag();
        reserved.putInt("index", 0);
        reserved.put("claim", net.minecraft.core.UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, order.id()).getOrThrow());
        var resident = new CompoundTag();
        resident.put("resident", net.minecraft.core.UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, selected.worker()).getOrThrow());
        resident.put("slots", list(reserved));
        var pockets = new CompoundTag();
        pockets.put("residents", list(resident));
        writeTransportSavedData(pocketFile, pockets);
        var cargo = io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo.forceDeposit(
                directory, VERSION, journal, selected, registries, sync).orElseThrow();
        var joined = MinecraftTransportDeliveryEvidence.join(directory, VERSION, domain, confirmed, stockProof, cargo, checkpoint)
                .orElseThrow();
        assertEquals(selected, joined.selected());
        assertTrue(joined.isCurrent(domain));
        assertTrue(domain.ownsWorker(selected.worker()));
        assertTrue(MinecraftTransportDeliveryEvidence.join(directory.resolve("other"), VERSION, domain, confirmed,
                stockProof, cargo, checkpoint).isEmpty());
        assertTrue(MinecraftTransportDeliveryEvidence.join(directory, VERSION + 1, domain, confirmed,
                stockProof, cargo, checkpoint).isEmpty());
        var restored = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.restore(
                domain.limits(), domain.snapshot()).orElseThrow();
        assertFalse(joined.isCurrent(restored));
        assertTrue(MinecraftTransportDeliveryEvidence.join(directory, VERSION, restored, confirmed,
                stockProof, cargo, checkpoint).isEmpty());
        assertTrue(MinecraftTransportDeliveryEvidence.join(directory, VERSION, domain, carrying,
                stockProof, cargo, checkpoint).isEmpty());
        assertTrue(MinecraftTransportArchive.forceConfirmedDelivery(directory, VERSION, journal, selected, ignored -> {
            writeTransportSavedData(checkpointFile, new CompoundTag());
            return DirectorySync.Outcome.FORCED;
        }).isEmpty());
        writeTransportSavedData(checkpointFile, confirmedData);
        var completion = joined.completionWrite().seal(sync);
        assertTrue(MinecraftTransportArchive.forceReleasedDelivery(directory, VERSION, journal, completion, sync).isEmpty());
        var emptyPockets = new CompoundTag();
        emptyPockets.put("residents", new ListTag());
        writeTransportSavedData(pocketFile, emptyPockets);
        var released = io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo
                .forceReleasedDeposit(directory, VERSION, journal, completion, registries, sync).orElseThrow();
        assertTrue(joined.confirmReleased(restored, completion, released).isEmpty());
        var releaseTicket = joined.confirmReleased(domain, completion, released).orElseThrow();
        assertEquals(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.RELEASE_CONFIRMED,
                releaseTicket.phase());
        assertTrue(domain.ownsWorker(selected.worker()));
        assertTrue(joined.confirmReleased(domain, completion, released).isEmpty());
        archive.capture(domain);
        writeTransportSavedData(checkpointFile, MinecraftTransportArchive.CODEC.encodeStart(NbtOps.INSTANCE, archive)
                .getOrThrow());
        var releasedCheckpoint = MinecraftTransportArchive.forceReleasedDelivery(directory, VERSION, journal, completion, sync)
                .orElseThrow();
        assertEquals(releaseTicket.phase(), releasedCheckpoint.phase());
        assertTrue(MinecraftTransportArchive.forceConfirmedDelivery(directory, VERSION, journal, selected, sync).isEmpty());
        assertEquals(completion.evidenceIdentity(), releasedCheckpoint.evidenceIdentity());
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.forceTransportStock(
                directory, VERSION, WORLD, journal, selected, registries, ignored -> DirectorySync.Outcome.UNSUPPORTED));
        write(0, 0, chunk(0, 0, barrelState(), null, list(barrel(point, list(stack(3, 32), stack(7, 1))))));
        assertTrue(MinecraftSavedShelterObservation.forceTransportStock(directory, VERSION, WORLD,
                journal, selected, registries, sync).isNone());
        write(0, 0, chunk(0, 0, barrelState(), null, list(barrel(point, list(stack(3, 32))))));
        assertTrue(MinecraftSavedShelterObservation.forceTransportStock(directory, VERSION, WORLD,
                journal, selected, registries, ignored -> {
                    try {
                        write(0, 0, chunk(0, 0, barrelState(), null, list(barrel(point, list(stack(3, 31))))));
                    } catch (IOException failure) {
                        throw new java.io.UncheckedIOException(failure);
                    }
                    return DirectorySync.Outcome.FORCED;
                }).isNone());
        Files.delete(receipt);
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.forceTransportStock(
                directory, VERSION, WORLD, journal, selected, registries, sync));
        // Restore the exact publication receipt for the retirement fixture.
        io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.seal(receipt, selected,
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes), sync);
        var retirement = MinecraftTransportRetirement.begin(directory, directory, VERSION, domain, releaseTicket, registries)
                .orElseThrow();
        assertTrue(MinecraftTransportRetirement.begin(directory, directory, VERSION, domain, confirmed, registries).isEmpty());
        var cleaned = retirement.cleanup().run(sync).orElseThrow();
        assertFalse(Files.exists(journal));
        assertTrue(domain.ownsWorker(selected.worker()));
        assertFalse(retirement.finish(restored, cleaned));
        assertTrue(retirement.finish(domain, cleaned));
        assertFalse(retirement.finish(domain, cleaned));
        assertFalse(domain.ownsWorker(selected.worker()));
        assertTrue(domain.current(order.id()).isEmpty());
        // Crash before saving the row removal: the old inert release row still
        // permits an empty cleanup retry, never a new transfer.
        var afterCrash = io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.restore(
                domain.limits(), java.util.List.of(cleaned.released())).orElseThrow();
        var retry = MinecraftTransportRetirement.begin(directory, directory, VERSION, afterCrash,
                afterCrash.current(order.id()).orElseThrow(), registries).orElseThrow();
        assertTrue(retry.finish(afterCrash, retry.cleanup().run(sync).orElseThrow()));
        assertFalse(afterCrash.ownsWorker(selected.worker()));
    }

    private static void writeTransportSavedData(Path file, Tag data) throws IOException {
        var root = new CompoundTag();
        root.putInt("DataVersion", VERSION);
        root.put("data", data);
        NbtIo.writeCompressed(root, file);
    }

    @Test
    void mixedPaletteRoundTripAndDefaultBarrelState() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        for (var source : new Tag[]{barrelState(), StringTag.valueOf("barrel")}) {
            var root = chunk(-1, 0, StringTag.valueOf("minecraft:stone"), source,
                    list(barrel(intent.source(), list(stack(3, 30), stack(7, 4)))));
            var path = write(-1, 0, root);
            var original = Files.readAllBytes(path);
            var observed = MinecraftSavedShelterObservation.read(directory, VERSION, intent);
            assertEquals(new ShelterPlacementIntent.Observation(STONE, STONE, 30), observed);
            assertEquals(ShelterPlacementIntent.Recovery.APPLIED, intent.classify(some(observed)));
            assertArrayEquals(original, Files.readAllBytes(path));
        }
    }

    @Test
    void vanillaEmptyBarrelComponentsRetainRecoveryEvidenceButNonemptyOnesDoNot() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        var row = barrel(intent.source(), list(stack(3, 30)));
        var components = new CompoundTag();
        row.put("components", components);
        row.putBoolean("keepPacked", false);
        var root = chunk(-1, 0, StringTag.valueOf("stone"), barrelState(), list(row));
        var path = write(-1, 0, root);
        var original = Files.readAllBytes(path);
        assertEquals(ShelterPlacementIntent.Recovery.APPLIED,
                intent.classify(some(MinecraftSavedShelterObservation.read(directory, VERSION, intent))));
        assertArrayEquals(original, Files.readAllBytes(path));

        components.putString("minecraft:custom_name", "fixture");
        write(-1, 0, root);
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
    }

    @Test
    void distinctRegionsAndExhaustedOrDefaultCountSlot() throws IOException {
        var intent = intent(new BlockPoint(512, 64, 0), 1, 1);
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), null, list()));
        var source = chunk(32, 0, StringTag.valueOf("minecraft:barrel"), null,
                list(barrel(intent.source(), list(stack(5, 2)))));
        write(32, 0, source);
        var empty = MinecraftSavedShelterObservation.read(directory, VERSION, intent);
        assertEquals(0, empty.count());
        assertEquals(ShelterPlacementIntent.Recovery.APPLIED, intent.classify(some(empty)));
        var defaultCount = barrel(intent.source(), list(stack(3, 1)));
        var defaultChunk = chunk(32, 0, StringTag.valueOf("barrel"), null, list(defaultCount));
        write(32, 0, defaultChunk);
        var one = MinecraftSavedShelterObservation.read(directory, VERSION, intent);
        assertEquals(1, one.count());
        assertEquals(ShelterPlacementIntent.Recovery.BLOCK_ONLY, intent.classify(some(one)));
    }

    @Test
    void rejectsWrongVersionCoordinatesAndUnexpectedTargetProperties() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        var entities = list(barrel(intent.source(), list(stack(3, 30))));
        write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(), entities));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION - 1, intent));
        write(-1, 0, chunk(0, 0, StringTag.valueOf("stone"), barrelState(), entities));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
        write(-1, 0, chunk(-1, 0, barrelState(), barrelState(), entities));
        assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
    }

    @Test
    void rejectsLockedPackedDuplicateAndNonordinaryInventoryEvidence() throws IOException {
        var intent = intent(new BlockPoint(-15, 64, 0), 32, 2);
        for (String key : new String[]{"lock", "Lock", "LootTable", "loot_table", "components", "keepPacked"}) {
            var row = barrel(intent.source(), list(stack(3, 30)));
            row.putString(key, "fixture");
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(), list(row)));
            assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent), key);
        }
        var modified = stack(3, 30);
        modified.put("components", new CompoundTag());
        for (var items : new ListTag[]{list(stack(3, 30), stack(3, 30)), list(stack(27, 1)),
                list(stack(3, 0)), list(modified)}) {
            write(-1, 0, chunk(-1, 0, StringTag.valueOf("stone"), barrelState(),
                    list(barrel(intent.source(), items))));
            assertThrows(IOException.class, () -> MinecraftSavedShelterObservation.read(directory, VERSION, intent));
        }
    }
}
