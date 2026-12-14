package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.ResidentTransferEvidence;
import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSelectedApproach;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import io.github.f000nkkk.livingrealms.platform.spatial.AnvilChunkPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ScaffoldingBlock;
import io.github.f000nkkk.livingrealms.platform.spatial.AnvilSectionPalette;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/**
 * Cold diagnostic decoder of the pinned 26.3 chunk layout. A trusted host
 * supplies the authenticated dimension's quiescent region directory and exact
 * current data version. No registry mutation, world access, data fixing or
 * save acknowledgement. Unsupported or incomplete observations are refused.
 */
final class MinecraftSavedShelterObservation {
    private static final int SIDE = 16;
    private static final int BARREL_SLOTS = 27;
    private static final long NBT_QUOTA = 32L * 1024 * 1024;
    private static final String BARREL = "minecraft:barrel";
    private static final String CHEST = "minecraft:chest";

    private MinecraftSavedShelterObservation() {}

    /**
     * Bind both recovery readers to one authenticated, quiescent dimension.
     * The host must authenticate archive ownership and stateless material
     * admission before interpreting evidence. No live server access or write.
     * One inspection owns one bounded chunk cache, discarded on return.
     */
    static ShelterPlacementJournal.RecoveryInspection inspect(Path regionDirectory, int dataVersion,
            NamespacedId dimension, Path planPath, Path pendingPath, Path receiptPath) throws IOException {
        var reader = new ColdReader(regionDirectory, dataVersion, dimension);
        // Validate the dimension on the exact archived snapshot being inspected.
        return ShelterPlacementJournal.inspectRecovery(planPath, pendingPath, receiptPath,
                dimension, reader::prefix, intent -> {
                    try {
                        return reader.pending(intent);
                    } catch (IOException unavailable) {
                        // A missing or unsupported saved chunk/slot is not evidence
                        // of an unchanged placement. Preserve the verified prefix.
                        return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
                    }
                });
    }

    /** Detached comparison with a stable saved world, not a save authorization. */
    record AppliedSaveEvidence(ShelterWorkReservations.AppliedCheckpoint checkpoint,
            ShelterPlacementIntent.Observation observation, Set<ShelterPlacementSaveCoverage.Chunk> chunks) {
        AppliedSaveEvidence {
            chunks = Set.copyOf(chunks);
        }
    }

    /**
     * Correlate a live checkpoint with its exact pending intent, approved
     * prefix and physically saved target and source slot before publishing the
     * receipt. The host must authenticate the archive and keep the directory
     * and world quiescent; matching bytes prove neither a flush nor logical
     * durability. All native inspection here is read-only against persisted files.
     */
    static Option<AppliedSaveEvidence> observeAppliedSave(Path regionDirectory, int dataVersion,
            NamespacedId dimension, Path planPath, Path pendingPath, Path receiptPath,
            ShelterWorkReservations.AppliedCheckpoint current) throws IOException {
        var reader = new ColdReader(regionDirectory, dataVersion, dimension);
        var recovered = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
        var plan = recovered.plan();
        var intent = requireNonNull(current).intent();
        if (!dimension.equals(plan.dimension()) || !recovered.evidence().pending().isSomeAnd(intent::equals)) {
            return none();
        }
        int total = plan.requirements().plan().cellCount();
        int applied = intent.cellIndex() + 1;
        var status = applied == total ? ShelterConstructionOrder.Status.COMPLETE : ShelterConstructionOrder.Status.READY;
        if (!current.progress().equals(new ShelterConstructionOrder.Progress(applied, total, status))) {
            return none();
        }
        class ExactSlot implements ShelterPlacementJournal.PendingReader {
            private Option<ShelterPlacementIntent.Observation> observed = none();

            @Override
            public Option<ShelterPlacementIntent.Observation> read(ShelterPlacementIntent pending) throws IOException {
                observed = reader.pending(pending);
                return observed;
            }
        }
        var slot = new ExactSlot();
        var result = ShelterPlacementJournal.inspectRecovery(recovered, reader::prefix, slot);
        if (result.finding() != ShelterPlacementJournal.RecoveryFinding.APPLIED_WITHOUT_MATCHING_RECEIPT) {
            return none();
        }
        return slot.observed.map(observation -> new AppliedSaveEvidence(current, observation,
                ShelterPlacementSaveCoverage.requiredChunks(intent)));
    }

    /** Only the target and stock chunks of this exact paid placement are reported. */
    record SelectedSaveEvidence(ShelterPlacementJournal.SelectedCheckpoint checkpoint,
            ShelterPlacementIntent.Observation observation, Set<ShelterPlacementSaveCoverage.Chunk> chunks) {
        SelectedSaveEvidence {
            chunks = Set.copyOf(chunks);
        }
    }

    /**
     * Read-only evidence for a selected placement. A trusted host supplies the
     * independent approved schedule and an exclusive, quiescent dimension.
     * Matching region bytes do not acknowledge a flush, logical save, or replay.
     */
    static Option<SelectedSaveEvidence> observeSelectedAppliedSave(Path regionDirectory, int dataVersion,
            NamespacedId dimension, Path pendingPath, ShelterSelectedApproach selected,
            ShelterPlacementJournal.SelectedCheckpoint current) throws IOException {
        var intent = requireNonNull(current).intent();
        if (!requireNonNull(dimension).equals(intent.dimension())
                || !ShelterPlacementJournal.load(pendingPath).equals(intent)) {
            return none();
        }
        var reader = new ColdReader(regionDirectory, dataVersion, dimension);
        if (!selected.verifySavedPredecessors(current, reader::prefix)) {
            return none();
        }
        var observation = reader.pending(intent);
        if (intent.classify(observation) != ShelterPlacementIntent.Recovery.APPLIED) {
            return none();
        }
        return observation.map(applied -> new SelectedSaveEvidence(current, applied,
                ShelterPlacementSaveCoverage.requiredChunks(intent)));
    }

    /**
     * Force the exact existing region files that contain the selected target
     * and debited slot, then their directory, and check the same evidence again.
     * This is a blocking, off-tick physical barrier only. The caller must own
     * the authenticated dimension, supply a pre-existing durable region
     * directory and exclude all writes throughout. Logical save, journal
     * publication, replay and authorization remain separate.
     */
    static Option<SelectedSaveEvidence> forceSelectedPhysicalSave(Path regionDirectory, int dataVersion,
            NamespacedId dimension, Path pendingPath, ShelterSelectedApproach selected,
            ShelterPlacementJournal.SelectedCheckpoint current, DirectorySync directorySync) throws IOException {
        requireNonNull(directorySync);
        var before = observeSelectedAppliedSave(regionDirectory, dataVersion, dimension, pendingPath, selected, current);
        if (before.isNone()) return none();
        forceRegions(regionDirectory, before.toOptional().orElseThrow().chunks(), directorySync);
        var after = observeSelectedAppliedSave(regionDirectory, dataVersion, dimension, pendingPath, selected, current);
        return before.equals(after) ? after : none();
    }

    /** Exact matching endpoint observations, not evidence that the game saved or flushed them. */
    record StorageSaveEvidence(ShelterStorageTransferJournal.Selection selection, String identity,
            Set<ShelterPlacementSaveCoverage.Chunk> chunks) {
        StorageSaveEvidence {
            chunks = Set.copyOf(chunks);
        }
    }

    /** Cannot be obtained from read-only observations or constructed by a caller. */
    static final class StoragePhysicalEvidence {
        private final StorageSaveEvidence saved;

        private StoragePhysicalEvidence(StorageSaveEvidence saved) { this.saved = saved; }

        StorageSaveEvidence saved() { return saved; }
    }

    /**
     * Off-tick only, with authenticated region directory, frozen registries and native
     * writes excluded by the host. A missing chunk or partial save cannot confirm a move.
     */
    static Option<StorageSaveEvidence> observeStorageSave(Path regions, int dataVersion, NamespacedId dimension,
            Path pending, ShelterStorageTransferJournal.Selection current, String identity,
            HolderLookup.Provider registries) throws IOException {
        if (!dimension.equals(current.dimension())) return none();
        var move = current.move();
        var journalStack = ShelterStorageTransferJournal.load(pending, current, identity);
        if (MinecraftShelterStorageProbe.decodeStack(journalStack, move.expected(), registries).isNone()) return none();
        var reader = new ColdReader(regions, dataVersion, dimension);
        if (savedStorageSlot(reader, move.source(), move.sourceSlot()) != null) return none();
        var saved = savedStorageSlot(reader, move.target(), move.targetSlot());
        if (saved == null || MinecraftShelterStorageProbe.fingerprint(saved).isNone()) return none();
        var decoded = ItemStackWithSlot.CODEC.parse(RegistryOps.create(NbtOps.INSTANCE, registries), saved).result();
        if (decoded.isEmpty() || !MinecraftShelterStorageProbe.exactStack(
                decoded.orElseThrow().stack(), move.expected(), registries)) return none();
        var chunks = java.util.Set.copyOf(MinecraftStorageChunkSave.chunks(current));
        return some(new StorageSaveEvidence(current, identity, chunks));
    }

    /** Force every matching endpoint region plus its directory and reread the same journal and slots. */
    static Option<StoragePhysicalEvidence> forceStoragePhysicalSave(Path regions, int dataVersion, NamespacedId dimension,
            Path pending, ShelterStorageTransferJournal.Selection current, String identity,
            HolderLookup.Provider registries, DirectorySync host) throws IOException {
        var before = observeStorageSave(regions, dataVersion, dimension, pending, current, identity, registries);
        if (before.isNone()) return none();
        forceRegions(regions, before.toOptional().orElseThrow().chunks(), host);
        var after = observeStorageSave(regions, dataVersion, dimension, pending, current, identity, registries);
        return before.equals(after) ? after.map(StoragePhysicalEvidence::new) : none();
    }

    /** Stock-only persistence evidence. Never sufficient to retire a transport by itself. */
    static final class TransportStockPhysicalEvidence {
        private final CitizenTransportJournal.Selection selected;
        private final String evidenceIdentity;
        private final Path journal;
        private final int dataVersion;

        private TransportStockPhysicalEvidence(CitizenTransportJournal.Selection selected, String evidenceIdentity,
                Path journal, int dataVersion) {
            this.selected = selected;
            this.evidenceIdentity = evidenceIdentity;
            this.journal = journal.toAbsolutePath().normalize();
            this.dataVersion = dataVersion;
        }

        CitizenTransportJournal.Selection selected() { return selected; }
        String evidenceIdentity() { return evidenceIdentity; }
        Path journal() { return journal; }
        int dataVersion() { return dataVersion; }
    }

    /**
     * Off-tick in the authenticated native terrain I/O lane only.
     * Independently selected deposit, complete sealed journal, exact 27-cell
     * stock after-image, region and directory force, then read both again.
     * The resident inventory and order checkpoint require separate evidence.
     */
    static Option<TransportStockPhysicalEvidence> forceTransportStock(Path regions, int dataVersion,
            NamespacedId dimension, Path journal, CitizenTransportJournal.Selection selected,
            HolderLookup.Provider registries, DirectorySync host) throws IOException {
        if (!dimension.equals(selected.order().dimension())
                || selected.transfer() != CitizenTransportOrders.Transfer.DEPOSIT) return none();
        byte[] before = CitizenTransportJournal.loadForReview(journal, selected);
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, registries);
        var evidence = ResidentTransferEvidence.decode(before, ops, selected).orElse(null);
        if (evidence == null || !savedTransportStockMatches(regions, dataVersion, selected, evidence, registries)) {
            return none();
        }
        var chunk = ShelterPlacementSaveCoverage.chunkAt(dimension, selected.order().destination());
        forceRegions(regions, Set.of(chunk), host);
        byte[] after = CitizenTransportJournal.loadForReview(journal, selected);
        if (!Arrays.equals(before, after)
                || !savedTransportStockMatches(regions, dataVersion, selected, evidence, registries)) return none();
        return some(new TransportStockPhysicalEvidence(selected, CitizenTransportJournal.evidenceIdentity(before),
                journal, dataVersion));
    }

    private static boolean savedTransportStockMatches(Path regions, int dataVersion,
            CitizenTransportJournal.Selection selected, ResidentTransferEvidence evidence,
            HolderLookup.Provider registries) throws IOException {
        var point = selected.order().destination();
        var root = readChunk(regions, dataVersion, point);
        if (!isBarrelState(paletteEntry(root, point))) return false;
        var storage = ordinaryStorage(root, point, BARREL);
        var entries = list(storage, "Items");
        if (entries.size() > BARREL_SLOTS) throw new IOException("Oversized transport stock");
        var stacks = new ArrayList<ItemStack>(java.util.Collections.nCopies(BARREL_SLOTS, ItemStack.EMPTY));
        int seen = 0;
        var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        for (int i = 0; i < entries.size(); i++) {
            var entry = compound(entries, i);
            if (!(entry.get("Slot") instanceof ByteTag marker)) throw new IOException("Invalid transport stock slot");
            int slot = Byte.toUnsignedInt(marker.value());
            if (slot >= BARREL_SLOTS || (seen & (1 << slot)) != 0) {
                throw new IOException("Duplicate or invalid transport stock slot");
            }
            seen |= 1 << slot;
            var decoded = ItemStackWithSlot.CODEC.parse(ops, entry).result()
                    .orElseThrow(() -> new IOException("Invalid persisted transport item"));
            var stack = decoded.stack();
            if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) {
                throw new IOException("Invalid persisted transport item count");
            }
            stacks.set(slot, stack);
        }
        return evidence.matchesStockAfter(stacks);
    }

    private record SavedChest(Direction facing, String type) {}

    private static CompoundTag savedStorageSlot(ColdReader reader, ShelterStorageRelocation.Site site, int slot)
            throws IOException {
        var first = site.footprint().min();
        var last = site.footprint().max();
        var actual = reader.chunk(first);
        var state = paletteEntry(actual, first);
        var name = site.kind().toString();
        if (name.equals(BARREL) && first.equals(last) && site.slots() == BARREL_SLOTS && isBarrelState(state)) {
            return savedStack(ordinaryStorage(actual, first, BARREL), slot);
        }
        if (!name.equals(CHEST)) throw new IOException("Unsupported saved storage kind");
        var leftOrRight = savedChest(state);
        var initial = ordinaryStorage(actual, first, CHEST);
        if (first.equals(last) && site.slots() == BARREL_SLOTS && leftOrRight.type().equals("single")) {
            return savedStack(initial, slot);
        }
        if (first.equals(last) || site.slots() != 2 * BARREL_SLOTS || !connected(first, leftOrRight).equals(last)) {
            throw new IOException("Wrong saved chest shape");
        }
        var remote = reader.chunk(last);
        var partner = savedChest(paletteEntry(remote, last));
        var opposite = ordinaryStorage(remote, last, CHEST);
        if (partner.facing() != leftOrRight.facing() || partner.type().equals(leftOrRight.type())
                || !connected(last, partner).equals(first)) {
            throw new IOException("Mismatched saved chest partner");
        }
        // Vanilla compound slot order is RIGHT, then LEFT, not position order.
        boolean firstHalf = (slot < BARREL_SLOTS) == leftOrRight.type().equals("right");
        var initialSlot = savedStack(initial, firstHalf ? slot % BARREL_SLOTS : -1);
        var oppositeSlot = savedStack(opposite, firstHalf ? -1 : slot % BARREL_SLOTS);
        return firstHalf ? initialSlot : oppositeSlot;
    }

    private static SavedChest savedChest(Tag state) throws IOException {
        if (state instanceof CompoundTag tag && matchesId(tag.getStringOr("id", ""), CHEST)) {
            var properties = tag.getCompound("properties").orElseThrow(() -> new IOException("Missing chest properties"));
            var facing = Direction.byName(properties.getStringOr("facing", ""));
            var type = properties.getStringOr("type", "");
            if (facing != null && facing.getAxis().isHorizontal()
                    && (type.equals("single") || type.equals("left") || type.equals("right"))) {
                return new SavedChest(facing, type);
            }
        }
        throw new IOException("Invalid persisted chest state");
    }

    private static BlockPoint connected(BlockPoint point, SavedChest chest) {
        var facing = chest.facing();
        var next = switch (chest.type()) {
            case "left" -> facing.getClockWise();
            case "right" -> facing.getCounterClockWise();
            default -> null;
        };
        return next == null ? point : new BlockPoint(point.x() + next.getStepX(), point.y(), point.z() + next.getStepZ());
    }

    private static CompoundTag ordinaryStorage(CompoundTag root, BlockPoint point, String kind) throws IOException {
        var entity = blockEntity(root, point);
        if (entity == null || !matchesId(entity.getStringOr("id", ""), kind) || packed(entity)
                || entity.contains("lock") || entity.contains("Lock") || entity.contains("LootTable")
                || entity.contains("loot_table") || entity.contains("CustomName") || entity.contains("custom_name")
                || nonordinaryComponents(entity)) throw new IOException("Saved storage is not ordinary");
        return entity;
    }

    private static CompoundTag savedStack(CompoundTag storage, int selected) throws IOException {
        var entries = list(storage, "Items");
        if (entries.size() > BARREL_SLOTS) throw new IOException("Oversized saved storage");
        int seen = 0;
        CompoundTag found = null;
        for (int i = 0; i < entries.size(); i++) {
            var entry = compound(entries, i);
            if (!(entry.get("Slot") instanceof ByteTag marker)) throw new IOException("Invalid saved slot type");
            int slot = Byte.toUnsignedInt(marker.value());
            if (slot >= BARREL_SLOTS || (seen & (1 << slot)) != 0) throw new IOException("Invalid or duplicate saved slot");
            seen |= 1 << slot;
            if (slot == selected) found = entry;
        }
        return found;
    }

    private static void forceRegions(Path regionDirectory, Set<ShelterPlacementSaveCoverage.Chunk> chunks,
            DirectorySync directorySync) throws IOException {
        var regions = new TreeSet<Path>();
        for (var chunk : chunks) {
            regions.add(AnvilChunkPayload.regionFile(regionDirectory, chunk.x(), chunk.z()));
        }
        try {
            for (var file : regions) {
                try (var channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                        LinkOption.NOFOLLOW_LINKS)) {
                    channel.force(true);
                }
            }
            if (directorySync.force(regionDirectory) != DirectorySync.Outcome.FORCED) {
                throw new IOException("Anvil region directory durability is unsupported");
            }
        } catch (UnsupportedOperationException failure) {
            throw new IOException("Anvil region durability is unsupported", failure);
        }
    }

    /** Exact footprint, including empty entrance and interior. Keep only one decompressed chunk at a time. */
    static List<ShelterPlacementSaveCoverage.Chunk> footprintChunks(NamespacedId dimension, Cuboid bounds) {
        var min = bounds.min();
        var max = bounds.max();
        return java.util.stream.Stream.of(min, new BlockPoint(min.x(), min.y(), max.z()),
                        new BlockPoint(max.x(), min.y(), min.z()), max)
                .map(point -> ShelterPlacementSaveCoverage.chunkAt(dimension, point)).distinct().toList();
    }

    /** Caller owns the native save lane and has verified the bounded starter selection. */
    static Option<Unit> forceStarterFootprint(Path directory, int version, NamespacedId dimension,
            Cuboid bounds, MaterializedShelter plan, DirectorySync sync) throws IOException {
        var chunks = footprintChunks(dimension, bounds);
        if (!starterFootprintMatches(directory, version, dimension, chunks, plan)) return none();
        forceRegions(directory, Set.copyOf(chunks), sync);
        return starterFootprintMatches(directory, version, dimension, chunks, plan) ? some(Unit.INSTANCE) : none();
    }

    private static boolean starterFootprintMatches(Path directory, int version, NamespacedId dimension,
            List<ShelterPlacementSaveCoverage.Chunk> chunks, MaterializedShelter plan) {
        if (plan.cellCount() != io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint.reference().cellCount()) {
            return false;
        }
        var reader = new ColdReader(directory, version, dimension);
        int matched = 0;
        for (var chunk : chunks) {
            for (int i = 0; i < plan.cellCount(); i++) {
                var cell = plan.cellAt(i);
                if (!chunk.equals(ShelterPlacementSaveCoverage.chunkAt(dimension, cell.point()))) continue;
                if (reader.prefix(dimension, cell) != ShelterPlacementJournal.PrefixObservation.MATCH) return false;
                matched++;
            }
        }
        return matched == plan.cellCount();
    }

    /**
     * Read persisted effects of the independently authenticated free
     * scaffold permit. This result never grants an automatic replay, repairs
     * a block, debits inventory or acknowledges the logical order.
     */
    static ShelterPlacementIntent.Recovery observeScaffoldSave(Path regionDirectory, int dataVersion,
            NamespacedId dimension, ShelterPlacementJournal.ScaffoldInstallPermit permit) {
        requireNonNull(permit);
        if (!requireNonNull(dimension).equals(permit.dimension())) {
            return ShelterPlacementIntent.Recovery.UNAVAILABLE;
        }
        try {
            var reader = new ColdReader(regionDirectory, dataVersion, dimension);
            var point = permit.target();
            var root = reader.chunk(point);
            var state = paletteEntry(root, point);
            var entity = blockEntity(root, point);
            boolean installed;
            if (entity == null && emptyScaffoldState(state)) {
                installed = false;
            } else if (matchesSavedScaffold(state, entity, permitClaim(permit))) {
                installed = true;
            } else {
                return ShelterPlacementIntent.Recovery.CONFLICT;
            }
            return installed ? ShelterPlacementIntent.Recovery.APPLIED : ShelterPlacementIntent.Recovery.UNCHANGED;
        } catch (IOException failure) {
            return ShelterPlacementIntent.Recovery.UNAVAILABLE;
        }
    }

    static RealmScaffoldClaim.Installation permitClaim(
            ShelterPlacementJournal.ScaffoldInstallPermit permit) {
        var point = permit.target();
        return new RealmScaffoldClaim.Installation(permit.orderId(), permit.token(),
                new BlockPos(point.x(), point.y(), point.z()));
    }

    private static boolean matchesSavedScaffold(Tag state, CompoundTag entity,
            RealmScaffoldClaim.Installation expected) {
        return isManagedScaffoldState(state) && entity != null && !packed(entity)
                && matchesId(entity.getStringOr("id", ""), LivingRealmsCore.MOD_ID + ":" + RealmScaffoldClaim.PATH)
                && RealmScaffoldClaim.Installation.fromSavedEntity(entity).filter(expected::equals).isPresent();
    }

    static boolean savedScaffoldPrefixMatches(Path regionDirectory, int dataVersion,
            NamespacedId dimension, List<RealmScaffoldClaim.Installation> prefix) {
        var reader = new ColdReader(regionDirectory, dataVersion, dimension);
        try {
            for (var claim : prefix) {
                var pos = claim.position();
                var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
                var root = reader.chunk(point);
                if (!matchesSavedScaffold(paletteEntry(root, point), blockEntity(root, point), claim)) return false;
            }
            return true;
        } catch (IOException failure) {
            return false;
        }
    }

    /**
     * Force only the existing region files covering the exact placed scaffold and
     * their directory, then re-read under the same exclusive quiescent host.
     * A partial or conflicting save is not forced as a completed operation.
     * This is a physical barrier only, not a completion receipt.
     */
    static boolean forceScaffoldPhysicalSave(Path regionDirectory, int dataVersion, NamespacedId dimension,
            ShelterPlacementJournal.ScaffoldInstallPermit permit, DirectorySync directorySync) throws IOException {
        requireNonNull(directorySync);
        if (observeScaffoldSave(regionDirectory, dataVersion, dimension, permit)
                != ShelterPlacementIntent.Recovery.APPLIED) return false;
        var target = ShelterPlacementSaveCoverage.chunkAt(dimension, permit.target());
        forceRegions(regionDirectory, Set.of(target), directorySync);
        return observeScaffoldSave(regionDirectory, dataVersion, dimension, permit)
                == ShelterPlacementIntent.Recovery.APPLIED;
    }

    static boolean forceRestoredScaffold(Path regions, int version, NamespacedId dimension,
            RealmScaffoldClaim.Installation claim, DirectorySync sync) throws IOException {
        var claims = List.of(claim);
        if (!savedScaffoldPrefixMatches(regions, version, dimension, claims)) return false;
        var pos = claim.position();
        var chunk = ShelterPlacementSaveCoverage.chunkAt(dimension, new BlockPoint(pos.getX(), pos.getY(), pos.getZ()));
        forceRegions(regions, Set.of(chunk), sync);
        return savedScaffoldPrefixMatches(regions, version, dimension, claims);
    }

    private static boolean isManagedScaffoldState(Tag state) {
        if (!(state instanceof CompoundTag tagged)
                || !matchesId(tagged.getStringOr("id", ""), (LivingRealmsCore.MOD_ID + ":" + RealmScaffolding.PATH))) {
            return false;
        }
        var properties = tagged.getCompound("properties").orElse(null);
        return properties != null && properties.size() == 4
                && properties.getStringOr("managed", "").equals("true")
                && properties.getStringOr("waterlogged", "").equals("false")
                && Set.of("true", "false").contains(properties.getStringOr("bottom", ""))
                && savedScaffoldDistance(properties.getStringOr("distance", ""));
    }

    private static boolean savedScaffoldDistance(String raw) {
        return raw.length() == 1 && raw.charAt(0) >= '0'
                && raw.charAt(0) < '0' + ScaffoldingBlock.STABILITY_MAX_DISTANCE;
    }

    enum SelectedPublication { UNCONFIRMED, DURABLE, UNCERTAIN }

    @FunctionalInterface
    interface ScaffoldLogicalSave {
        /** Return the independently chosen LRSC digest only after saving the exact logical successor. */
        Option<String> force(ShelterScaffoldOrder.Checkpoint successor) throws IOException;
    }

    /**
     * Owner-exclusive, off-tick publication for a quiescent authenticated world.
     * Physical proof is necessary but does not authorize choosing a logical
     * successor. The owner must retain the selected pending intent throughout.
     * No replay, stock mutation, or pending-record cleanup occurs here.
     * An unconfirmed result is never permission to reapply a native step.
     */
    static SelectedPublication publishScaffoldSave(Path regionDirectory, int dataVersion, NamespacedId dimension,
            Path receiptPath, Path successorPath, ShelterPlacementJournal.SavedPlan approved, Cuboid territory,
            ShelterPlacementJournal.ScaffoldInstallPermit permit, DirectorySync directorySync,
            ScaffoldLogicalSave logicalSave) throws IOException {
        requireNonNull(logicalSave);
        var receiptDirectory = receiptPath.toAbsolutePath().normalize().getParent();
        var successorDirectory = successorPath.toAbsolutePath().normalize().getParent();
        if (receiptDirectory == null || successorDirectory == null
                || receiptPath.toAbsolutePath().normalize().equals(successorPath.toAbsolutePath().normalize())
                || !Files.notExists(receiptPath, LinkOption.NOFOLLOW_LINKS)
                || !forceScaffoldPhysicalSave(regionDirectory, dataVersion, dimension, permit, directorySync)) {
            return SelectedPublication.UNCONFIRMED;
        }
        String successorIdentity;
        try {
            var chosen = logicalSave.force(permit.expectedSuccessor());
            if (chosen.isNone()) return SelectedPublication.UNCONFIRMED;
            successorIdentity = chosen.toOptional().orElseThrow();
            ShelterPlacementJournal.verifiedScaffoldSuccessor(successorPath, approved, territory, permit, successorIdentity);
            try (var channel = FileChannel.open(successorPath, StandardOpenOption.READ, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS)) {
                channel.force(true);
            }
            if (directorySync.force(successorDirectory) != DirectorySync.Outcome.FORCED
                    || observeScaffoldSave(regionDirectory, dataVersion, dimension, permit)
                            != ShelterPlacementIntent.Recovery.APPLIED) {
                return SelectedPublication.UNCERTAIN;
            }
        } catch (IOException | UnsupportedOperationException failure) {
            return SelectedPublication.UNCERTAIN;
        }
        try {
            var receipt = ShelterPlacementJournal.saveScaffoldReceipt(receiptPath, successorPath, approved,
                    territory, permit, successorIdentity);
            if (directorySync.force(receiptDirectory) != DirectorySync.Outcome.FORCED) {
                return SelectedPublication.UNCERTAIN;
            }
            return receipt.equals(ShelterPlacementJournal.loadScaffoldReceipt(receiptPath, successorPath,
                    approved, territory, permit, successorIdentity))
                    ? SelectedPublication.DURABLE : SelectedPublication.UNCERTAIN;
        } catch (IOException | UnsupportedOperationException failure) {
            return SelectedPublication.UNCERTAIN;
        }
    }

    /** Check the house and any already-cleared supports on both sides of one native force. */
    static boolean forceStarterCompletion(Path regions, int version, NamespacedId dimension,
            Cuboid bounds, MaterializedShelter plan, List<BlockPoint> cleared, DirectorySync sync) throws IOException {
        var house = footprintChunks(dimension, bounds);
        var chunks = new java.util.HashSet<>(house);
        for (var point : cleared) chunks.add(ShelterPlacementSaveCoverage.chunkAt(dimension, point));
        if (chunks.size() > 4 || !starterFootprintMatches(regions, version, dimension, house, plan)
                || !clearedScaffoldsMatch(regions, version, dimension, cleared)) return false;
        forceRegions(regions, chunks, sync);
        return starterFootprintMatches(regions, version, dimension, house, plan)
                && clearedScaffoldsMatch(regions, version, dimension, cleared);
    }

    private static boolean clearedScaffoldsMatch(Path regions, int version, NamespacedId dimension,
            List<BlockPoint> exact) {
        var reader = new ColdReader(regions, version, dimension);
        try {
            for (var point : exact) {
                var chunk = reader.chunk(point);
                if (!emptyScaffoldState(paletteEntry(chunk, point)) || blockEntity(chunk, point) != null) return false;
            }
            return true;
        } catch (IOException failure) {
            return false;
        }
    }

    private static boolean savedScaffoldCellEmpty(Path regionDirectory, int dataVersion,
            NamespacedId dimension, BlockPoint target) {
        return clearedScaffoldsMatch(regionDirectory, dataVersion, dimension, List.of(target));
    }

    private static boolean emptyScaffoldState(Tag tag) {
        return tag instanceof StringTag id
                && (matchesId(id.value(), "minecraft:air") || matchesId(id.value(), "minecraft:cave_air"));
    }

    /** Exact disk evidence supplied by the exclusive owner, not inferred from directory contents. */
    record ScaffoldContinuation(Path previousCheckpoint, String previousIdentity, Path previousIntent,
            Path receipt, Path successor, String successorIdentity, Path nextIntent) {}

    /**
     * Prepare the next existing scheduled section only on a quiescent archive.
     * The owner supplies the same selected order and a detached observation of
     * the complete approved support set. Broken or foreign sections cannot be
     * silently adopted, repaired, or skipped by this continuation. No world or
     * inventory mutation and no promotion of the next checkpoint occurs here.
     */
    static Option<MinecraftShelterPlacementProbe.ScaffoldInstall> journalFollowingScaffold(
            Path regionDirectory, int dataVersion, NamespacedId dimension,
            ShelterPlacementJournal.SavedPlan approved, Cuboid territory,
            MinecraftShelterPlacementProbe.ScaffoldInstall previous, ScaffoldContinuation files,
            ShelterScaffoldOrder.Reader observed, java.util.UUID token, DirectorySync directorySync)
            throws IOException {
        var permit = previous.permit();
        var order = previous.order();
        var nextFile = files.nextIntent().toAbsolutePath().normalize();
        if (previous.prepared().decision().kind() != ShelterScaffoldOrder.Kind.INSTALL
                || !dimension.equals(permit.dimension()) || permit.token().equals(token)
                || previous.installed().stream().anyMatch(claim -> claim.token().equals(token))
                || !permit.matches(order, previous.before(), previous.prepared(), territory)
                || !Files.notExists(nextFile, LinkOption.NOFOLLOW_LINKS)) {
            return none();
        }
        ShelterPlacementJournal.verifyScaffoldInstall(files.previousIntent(), files.previousCheckpoint(),
                approved, territory, files.previousIdentity(), permit);
        var receipt = ShelterPlacementJournal.loadScaffoldReceipt(files.receipt(), files.successor(), approved,
                territory, permit, files.successorIdentity());
        var next = receipt.successor();
        var prepared = order.prepare(next, observed).ok().toOptional();
        if (prepared.isEmpty() || prepared.orElseThrow().decision().kind() != ShelterScaffoldOrder.Kind.INSTALL) {
            return none();
        }
        var proposal = prepared.orElseThrow();
        var target = proposal.decision().target().toOptional().orElseThrow().point();
        var prefix = new java.util.ArrayList<RealmScaffoldClaim.Installation>(previous.installed().size() + 1);
        prefix.addAll(previous.installed());
        prefix.add(permitClaim(permit));
        if (!savedScaffoldPrefixMatches(regionDirectory, dataVersion, dimension, prefix)
                || !savedScaffoldCellEmpty(regionDirectory, dataVersion, dimension, target)) return none();
        var identity = ShelterPlacementJournal.saveScaffoldInstall(nextFile, approved, territory,
                files.successorIdentity(), order, next, proposal, token);
        if (directorySync.force(nextFile.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Cannot confirm durability of next scaffold intent");
        }
        // Uncertain publication is never permission to replay. Retain the
        // new pending file for inspection instead of replacing it on failure.
        ShelterPlacementJournal.verifyScaffoldInstall(files.previousIntent(), files.previousCheckpoint(),
                approved, territory, files.previousIdentity(), permit);
        ShelterPlacementJournal.loadScaffoldReceipt(files.receipt(), files.successor(), approved,
                territory, permit, files.successorIdentity());
        if (!savedScaffoldPrefixMatches(regionDirectory, dataVersion, dimension, prefix)
                || !savedScaffoldCellEmpty(regionDirectory, dataVersion, dimension, target)) return none();
        var following = ShelterPlacementJournal.loadScaffoldInstall(nextFile, files.successor(), approved,
                territory, files.successorIdentity(), identity, order, next, proposal, token);
        return some(new MinecraftShelterPlacementProbe.ScaffoldInstall(order, next, proposal, following, prefix));
    }

    @FunctionalInterface
    interface SelectedLogicalSave {
        /** Return the same checkpoint only after saving its exact logical order state. */
        Option<ShelterPlacementJournal.SelectedCheckpoint> force(ShelterPlacementJournal.SelectedCheckpoint current)
                throws IOException;
    }

    /**
     * Off-tick composition for an exclusive, quiescent host. Physical evidence
     * is not a logical acknowledgement. Missing or foreign acknowledgements
     * never write a receipt. A failure once publication begins is uncertain,
     * so the pending intent is retained and the caller must not retry blindly.
     */
    static SelectedPublication publishSelectedSave(Path regionDirectory, int dataVersion, NamespacedId dimension,
            Path pendingPath, Path receiptPath, ShelterSelectedApproach selected,
            Option<ShelterPlacementJournal.SelectedCheckpoint> previous,
            ShelterPlacementJournal.SelectedCheckpoint current, DirectorySync directorySync,
            SelectedLogicalSave logicalSave) throws IOException {
        requireNonNull(previous);
        requireNonNull(logicalSave);
        var journalDirectory = requireNonNull(receiptPath).toAbsolutePath().normalize().getParent();
        if (journalDirectory == null) throw new IOException("Selected receipt needs a durable parent directory");
        var physical = forceSelectedPhysicalSave(regionDirectory, dataVersion, dimension, pendingPath, selected,
                current, directorySync);
        if (physical.isNone() || !logicalSave.force(current).isSomeAnd(saved -> saved == current)) {
            return SelectedPublication.UNCONFIRMED;
        }
        if (!physical.equals(observeSelectedAppliedSave(regionDirectory, dataVersion, dimension, pendingPath,
                selected, current))) {
            return SelectedPublication.UNCONFIRMED;
        }
        try {
            ShelterPlacementJournal.advanceSelectedCheckpoint(receiptPath, pendingPath, selected, previous, current);
            if (directorySync.force(journalDirectory) != DirectorySync.Outcome.FORCED) {
                return SelectedPublication.UNCERTAIN;
            }
            return ShelterPlacementJournal.loadSelectedCheckpoint(receiptPath, selected).equals(current)
                    ? SelectedPublication.DURABLE : SelectedPublication.UNCERTAIN;
        } catch (IOException | UnsupportedOperationException failure) {
            return SelectedPublication.UNCERTAIN;
        }
    }

    /** Read-only terminal verification for an authenticated quiescent dimension. */
    static Result<ShelterConstructionOrder.Progress, ShelterWorkReservations.Failure> verifyCompleted(
            Path regionDirectory, int dataVersion, NamespacedId dimension,
            Path planPath, Path pendingPath, Path receiptPath) throws IOException {
        var reader = new ColdReader(regionDirectory, dataVersion, dimension);
        var recovered = ShelterPlacementJournal.readApprovedRecovery(planPath, pendingPath, receiptPath);
        if (!recovered.plan().dimension().equals(dimension)) {
            throw new IOException("Archived shelter is outside the authenticated dimension");
        }
        return ShelterWorkReservations.verifyCompleted(recovered, reader::prefix);
    }

    /**
     * Cold catalog recovery bound to one authenticated saved dimension.
     * The owner supplies independently authenticated and reconciled complete
     * records and stable authorized stock quantities, and excludes all native
     * changes. Reject foreign archives before any region or catalog read.
     * The bounded reader is confined to this invocation; no native save,
     * inventory mutation, or automatic server startup is performed.
     */
    static Result<ShelterWorkReservations, ShelterWorkReservations.Failure> recoverCatalog(
            Path regionDirectory, int dataVersion, NamespacedId dimension, Path catalogPath,
            MemoryBudget budget, MemoryBackend backend,
            List<ShelterPlacementJournal.ApprovedRecovery> incomplete,
            List<ShelterPlacementJournal.ApprovedRecovery> completed,
            PlacementMaterialAvailability.Reader stock) throws IOException {
        requireNonNull(dimension);
        requireNonNull(incomplete);
        requireNonNull(completed);
        if (incomplete.size() > ShelterWorkReservations.CAPACITY
                || completed.size() > ShelterWorkReservations.CAPACITY) {
            return err(ShelterWorkReservations.Admission.CAPACITY);
        }
        var active = List.copyOf(incomplete);
        var terminal = List.copyOf(completed);
        for (var order : active) {
            if (!dimension.equals(order.plan().dimension())) {
                throw new IOException("Incomplete shelter outside authenticated dimension");
            }
        }
        for (var building : terminal) {
            if (!dimension.equals(building.plan().dimension())) {
                throw new IOException("Completed shelter outside authenticated dimension");
            }
        }
        var reader = new ColdReader(regionDirectory, dataVersion, dimension);
        return ShelterPlacementJournal.recoverCatalogDomain(catalogPath, budget, backend,
                active, terminal, reader::prefix, stock);
    }

    /** Single-entry cache: bounded independently of shelter volume or number of regions. */
    static final class ColdReader {
        private final Path directory;
        private final int dataVersion;
        private final NamespacedId dimension;
        private BlockPoint cachedPoint;
        private CompoundTag cachedChunk;

        ColdReader(Path directory, int dataVersion, NamespacedId dimension) {
            this.directory = requireNonNull(directory);
            this.dataVersion = dataVersion;
            this.dimension = requireNonNull(dimension);
        }

        private CompoundTag chunk(BlockPoint point) throws IOException {
            if (cachedPoint == null || !sameChunk(cachedPoint, point)) {
                var next = readChunk(directory, dataVersion, point);
                cachedPoint = point;
                cachedChunk = next;
            }
            return cachedChunk;
        }

        ShelterPlacementJournal.PrefixObservation prefix(NamespacedId current, MaterializedShelter.Cell expected) {
            requireNonNull(current);
            requireNonNull(expected);
            if (!dimension.equals(current)) {
                return ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
            }
            try {
                var root = chunk(expected.point());
                var selected = paletteEntry(root, expected.point());
                if (!(selected instanceof StringTag string) || blockEntity(root, expected.point()) != null) {
                    return ShelterPlacementJournal.PrefixObservation.CONFLICT;
                }
                boolean matches = expected.block().isNone()
                        ? matchesId(string.value(), "minecraft:air") || matchesId(string.value(), "minecraft:cave_air")
                        : matchesId(string.value(), expected.block().toOptional().orElseThrow().toString());
                return matches ? ShelterPlacementJournal.PrefixObservation.MATCH
                        : ShelterPlacementJournal.PrefixObservation.CONFLICT;
            } catch (IOException failure) {
                return ShelterPlacementJournal.PrefixObservation.UNAVAILABLE;
            }
        }

        Option<ShelterPlacementIntent.Observation> pending(ShelterPlacementIntent intent) throws IOException {
            requireNonNull(intent);
            if (!dimension.equals(intent.dimension())) {
                throw new IOException("Pending placement is outside the authenticated dimension");
            }
            return some(read(this, intent));
        }
    }

    static ShelterPlacementIntent.Observation read(Path regionDirectory, int dataVersion,
            ShelterPlacementIntent intent) throws IOException {
        requireNonNull(intent);
        return read(new ColdReader(regionDirectory, dataVersion, intent.dimension()), intent);
    }

    private static ShelterPlacementIntent.Observation read(ColdReader reader,
            ShelterPlacementIntent intent) throws IOException {
        if (intent.slot() >= BARREL_SLOTS) {
            throw new IOException("Not an ordinary barrel slot");
        }
        var target = reader.chunk(intent.target());
        var source = reader.chunk(intent.source());
        var selected = paletteEntry(target, intent.target());
        // Placement intents only cover stateless blocks. A compact identifier
        // encodes the default state; trusted plan admission separately excludes
        // blocks with properties. Refuse explicit property maps at this target.
        if (!(selected instanceof StringTag string)) {
            throw new IOException("Persisted target is not a stateless block");
        }
        var block = matchingBlock(string.value(), intent);
        if (blockEntity(target, intent.target()) != null) {
            throw new IOException("Unexpected block entity at placement target");
        }
        return new ShelterPlacementIntent.Observation(block, intent.item(),
                savedBarrelCount(source, intent.source(), intent.slot(), intent.item()));
    }

    private static int savedBarrelCount(CompoundTag source, BlockPoint point, int slot, NamespacedId item)
            throws IOException {
        if (slot < 0 || slot >= BARREL_SLOTS || !isBarrelState(paletteEntry(source, point))) {
            throw new IOException("Persisted source is not an ordinary barrel state");
        }
        var barrel = blockEntity(source, point);
        if (barrel == null || !matchesId(barrel.getStringOr("id", ""), BARREL)
                || barrel.contains("lock") || barrel.contains("Lock")
                || barrel.contains("LootTable") || barrel.contains("loot_table")
                || nonordinaryComponents(barrel) || packed(barrel)) {
            throw new IOException("Persisted source is not an unlocked materialized barrel");
        }
        return slotCount(barrel, slot, item);
    }

    private static boolean isBarrelState(Tag state) {
        if (state instanceof StringTag string) {
            return matchesId(string.value(), BARREL);
        }
        return state instanceof CompoundTag compound
                && matchesId(compound.getStringOr("id", ""), BARREL)
                && compound.getCompound("properties").isPresent();
    }

    /** Vanilla can serialize an ordinary barrel with an explicit empty component compound. */
    private static boolean nonordinaryComponents(CompoundTag barrel) {
        var components = barrel.get("components");
        return components != null && (!(components instanceof CompoundTag tag) || !tag.isEmpty());
    }

    private static boolean packed(CompoundTag barrel) {
        return barrel.contains("keepPacked")
                && (!(barrel.get("keepPacked") instanceof ByteTag) || barrel.getBooleanOr("keepPacked", false));
    }

    private static boolean sameChunk(BlockPoint a, BlockPoint b) {
        return Math.floorDiv(a.x(), SIDE) == Math.floorDiv(b.x(), SIDE)
                && Math.floorDiv(a.z(), SIDE) == Math.floorDiv(b.z(), SIDE);
    }

    private static CompoundTag readChunk(Path directory, int dataVersion, BlockPoint point) throws IOException {
        int x = Math.floorDiv(point.x(), SIDE);
        int z = Math.floorDiv(point.z(), SIDE);
        byte[] payload = AnvilChunkPayload.read(directory, x, z);
        try (var input = new DataInputStream(new ByteArrayInputStream(payload))) {
            var root = NbtIo.read(input, NbtAccounter.create(NBT_QUOTA));
            if (input.read() != -1 || exactInt(root, "DataVersion") != dataVersion
                    || exactInt(root, "xPos") != x || exactInt(root, "zPos") != z
                    || !matchesId(root.getStringOr("Status", ""), "minecraft:full")) {
                throw new IOException("Unexpected persisted chunk identity, version or status");
            }
            return root;
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode saved chunk NBT", failure);
        }
    }

    private static Tag paletteEntry(CompoundTag root, BlockPoint point) throws IOException {
        var sections = list(root, "sections");
        CompoundTag selected = null;
        int y = Math.floorDiv(point.y(), SIDE);
        for (int i = 0; i < sections.size(); i++) {
            var section = compound(sections, i);
            var coordinate = section.get("Y");
            if (!(coordinate instanceof ByteTag) && !(coordinate instanceof IntTag)) {
                throw new IOException("Invalid persisted section coordinate");
            }
            if (section.getIntOr("Y", Integer.MIN_VALUE) == y) {
                if (selected != null) throw new IOException("Duplicate persisted section");
                selected = section;
            }
        }
        if (selected == null) throw new IOException("Missing persisted section");
        var states = selected.getCompound("block_states")
                .orElseThrow(() -> new IOException("Missing persisted block states"));
        var palette = list(states, "palette");
        long[] data = states.contains("data") ? states.getLongArray("data")
                .orElseThrow(() -> new IOException("Invalid packed section data")) : new long[0];
        return palette.get(AnvilSectionPalette.indexAt(palette.size(), data, point));
    }

    private static CompoundTag blockEntity(CompoundTag root, BlockPoint point) throws IOException {
        var entities = list(root, "block_entities");
        CompoundTag found = null;
        for (int i = 0; i < entities.size(); i++) {
            var row = compound(entities, i);
            if (exactInt(row, "x") == point.x() && exactInt(row, "y") == point.y()
                    && exactInt(row, "z") == point.z()) {
                if (found != null) throw new IOException("Duplicate persisted block entity");
                found = row;
            }
        }
        return found;
    }

    private static int slotCount(CompoundTag barrel, int requiredSlot, NamespacedId item) throws IOException {
        var items = list(barrel, "Items");
        boolean[] seen = new boolean[BARREL_SLOTS];
        int count = 0;
        for (int i = 0; i < items.size(); i++) {
            var stack = compound(items, i);
            if (!(stack.get("Slot") instanceof ByteTag)) throw new IOException("Invalid persisted item slot");
            int slot = Byte.toUnsignedInt(stack.getByteOr("Slot", (byte) -1));
            if (slot >= BARREL_SLOTS || seen[slot]) throw new IOException("Duplicate or invalid persisted item slot");
            seen[slot] = true;
            if (slot == requiredSlot) {
                if (!matchesId(stack.getStringOr("id", ""), item.toString())
                        || stack.contains("components")) {
                    throw new IOException("Unexpected persisted item identity or components");
                }
                // The modern item codec defaults an omitted count to one.
                count = stack.contains("count") ? exactInt(stack, "count") : 1;
                if (count <= 0) throw new IOException("Invalid persisted stack count");
            }
        }
        return count;
    }

    private static NamespacedId matchingBlock(String raw, ShelterPlacementIntent intent) throws IOException {
        if (matchesId(raw, intent.beforeBlock().toString())) return intent.beforeBlock();
        if (matchesId(raw, intent.desiredBlock().toString())) return intent.desiredBlock();
        throw new IOException("Unexpected persisted target block");
    }

    private static boolean matchesId(String raw, String canonical) {
        return canonical.equals(raw) || (canonical.startsWith("minecraft:") && canonical.substring(10).equals(raw));
    }

    private static int exactInt(CompoundTag tag, String name) throws IOException {
        if (!(tag.get(name) instanceof IntTag)) throw new IOException("Missing or invalid integer: " + name);
        return tag.getIntOr(name, 0);
    }

    private static ListTag list(CompoundTag tag, String name) throws IOException {
        return tag.getList(name).orElseThrow(() -> new IOException("Missing or invalid list: " + name));
    }

    private static CompoundTag compound(ListTag list, int index) throws IOException {
        return list.getCompound(index).orElseThrow(() -> new IOException("Invalid list compound"));
    }
}
