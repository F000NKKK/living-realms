package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.StorageStockSnapshot;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtException;
import net.minecraft.nbt.ReportedNbtException;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Loaded-only owner snapshot; no transfer, loot generation, or block mutations. */
final class MinecraftShelterStorageProbe {
    private static final int CHUNK_BLOCKS = 16;
    private static final int MAX_TAG_BYTES = ShelterStorageTransferJournal.MAX_STACK_BYTES;
    private static final int MAX_NESTING = 16;
    private static final int MAX_ENTRIES = 256;
    private static final long VIEW_BYTES_PER_SLOT = 384;
    private static final long DIGEST_SCRATCH_BYTES = MAX_TAG_BYTES * 2L;

    /** Owner-confined references, not persisted or sent to the I/O worker. */
    record StorageIdentity(RandomizableContainerBlockEntity anchor, RandomizableContainerBlockEntity partner) {
        boolean matches(StorageIdentity observed) {
            return anchor == observed.anchor && partner == observed.partner;
        }
    }

    private record View(Container container, BlockPoint remote, StorageIdentity identity) {}

    /** One scoped owner preparation; send only detached() through the persistence queue. */
    static final class OwnerTransfer {
        private final ServerLevel level;
        private final UUID actor;
        private final Cuboid territory;
        private final StorageIdentity source;
        private final StorageIdentity target;
        private final PreparedTransfer detached;

        private OwnerTransfer(ServerLevel level, UUID actor, Cuboid territory,
                StorageIdentity source, StorageIdentity target, PreparedTransfer detached) {
            this.level = level;
            this.actor = actor;
            this.territory = territory;
            this.source = source;
            this.target = target;
            this.detached = detached;
        }

        PreparedTransfer detached() { return detached; }
    }

    /**
     * Bounded, cold pending transfer input. It owns the encoded bytes, carries no live
     * Minecraft references and cannot mutate inventory. I/O belongs off the server thread.
     */
    static final class PreparedTransfer {
        private final ShelterStorageTransferJournal.Selection selection;
        private final byte[] stack;
        private final Object binding = new Object();
        private final AtomicBoolean publishedOrPending = new AtomicBoolean();

        private PreparedTransfer(ShelterStorageTransferJournal.Selection selection, byte[] stack) {
            this.selection = selection;
            this.stack = stack;
        }

        boolean selected(ShelterStorageTransferJournal.Selection current) { return selection.equals(current); }

        DurableTransfer publish(Path path, DirectorySync host) throws IOException {
            if (!publishedOrPending.compareAndSet(false, true)) throw new IOException("Storage transfer already published or pending");
            return new DurableTransfer(selection, binding,
                    ShelterStorageTransferJournal.publish(path, selection, stack, host));
        }
    }

    /** Single-use in-memory receipt from successful I/O, not a save acknowledgement or recovery token. */
    static final class DurableTransfer {
        private final ShelterStorageTransferJournal.Selection selection;
        private final String identity;
        private final Object binding;
        private boolean attempted;

        private DurableTransfer(ShelterStorageTransferJournal.Selection selection, Object binding, String identity) {
            this.selection = selection;
            this.identity = identity;
            this.binding = binding;
        }

        String identity() { return identity; }
    }

    enum TransferOutcome { NO_EFFECT, MOVED_IN_MEMORY, UNCERTAIN, RECEIPT_CONSUMED }

    /**
     * Single owner-thread step for already resolved and access-checked native storage.
     * The caller must independently verify the active order and exact live block entities.
     * Do not dispatch this from a disk journal, use it for an open container, or retry a receipt.
     */
    static TransferOutcome transferSlots(ShelterStorageTransferJournal.Selection current, DurableTransfer intent,
            Container source, Container target, HolderLookup.Provider registries) {
        if (!intent.selection.equals(current)) return TransferOutcome.NO_EFFECT;
        if (intent.attempted) return TransferOutcome.RECEIPT_CONSUMED;
        intent.attempted = true;
        var move = current.move();
        var original = transferableStack(move, source, target);
        if (original.isEmpty() || !exactStack(original, move.expected(), registries)) return TransferOutcome.NO_EFFECT;
        try {
            // Keep the original in place until the target is proven exact. After the
            // first write, any unexpected observation is uncertain, not a replay signal.
            target.setItem(move.targetSlot(), original.copy());
            if (!exactStack(target.getItem(move.targetSlot()), move.expected(), registries)
                    || !exactStack(source.getItem(move.sourceSlot()), move.expected(), registries)) {
                return TransferOutcome.UNCERTAIN;
            }
            source.setItem(move.sourceSlot(), ItemStack.EMPTY);
            return source.getItem(move.sourceSlot()).isEmpty()
                    && exactStack(target.getItem(move.targetSlot()), move.expected(), registries)
                    ? TransferOutcome.MOVED_IN_MEMORY : TransferOutcome.UNCERTAIN;
        } catch (RuntimeException nativeFailure) {
            return TransferOutcome.UNCERTAIN;
        }
    }

    private MinecraftShelterStorageProbe() {}

    /**
     * Check both independently selected endpoints on the owner thread. Revalidation
     * of the active order, access and exact loaded containers is still required
     * before consuming any future durable intent.
     */
    static Option<OwnerTransfer> prepare(ServerLevel level, ServerPlayer player, Cuboid territory,
            ShelterStorageTransferJournal.Selection selection, MemoryBudget budget) {
        if (!ownerContext(level, player, selection)) return none();
        var move = selection.move();
        var source = resolve(level, player, territory, move.source());
        if (source == null) return none();
        var target = resolve(level, player, territory, move.target());
        if (target == null) return none();
        var admitted = budget.reserve(DIGEST_SCRATCH_BYTES + MAX_TAG_BYTES).ok().toOptional();
        if (admitted.isEmpty()) return none();
        try (var scratch = admitted.orElseThrow()) {
            return prepareSlots(selection, source.container(), target.container(), level.registryAccess())
                    .map(detached -> new OwnerTransfer(level, player.getUUID(), territory,
                            source.identity(), target.identity(), detached));
        }
    }

    /**
     * Accept only the independently current approved transfer, actor and exact world.
     * Same coordinates, block kinds and stack contents are not enough after a replacement.
     */
    static TransferOutcome apply(ServerLevel level, ServerPlayer player, Cuboid territory,
            ShelterStorageTransferJournal.Selection current, OwnerTransfer owner, DurableTransfer intent,
            MemoryBudget budget) {
        if (!ownerContext(level, player, current) || owner.level != level || !owner.actor.equals(player.getUUID())
                || !owner.territory.equals(territory) || !receiptMatches(owner.detached, current, intent)) {
            return TransferOutcome.NO_EFFECT;
        }
        if (intent.attempted) return TransferOutcome.RECEIPT_CONSUMED;
        var move = current.move();
        var source = resolve(level, player, territory, move.source());
        var target = resolve(level, player, territory, move.target());
        if (source == null || target == null || !owner.source.matches(source.identity())
                || !owner.target.matches(target.identity())) {
            intent.attempted = true;
            return TransferOutcome.NO_EFFECT;
        }
        var admitted = budget.reserve(DIGEST_SCRATCH_BYTES).ok().toOptional();
        if (admitted.isEmpty()) return TransferOutcome.NO_EFFECT;
        try (var scratch = admitted.orElseThrow()) {
            return transferSlots(current, intent, source.container(), target.container(), level.registryAccess());
        }
    }

    static boolean receiptMatches(PreparedTransfer prepared, ShelterStorageTransferJournal.Selection selected,
            DurableTransfer receipt) {
        return prepared.binding == receipt.binding && prepared.selection.equals(selected) && receipt.selection.equals(selected);
    }

    private static boolean ownerContext(ServerLevel level, ServerPlayer player,
            ShelterStorageTransferJournal.Selection selection) {
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return false;
        }
        var dimension = level.dimension().identifier();
        return selection.dimension().namespace().equals(dimension.getNamespace())
                && selection.dimension().path().equals(dimension.getPath());
    }

    private static View resolve(ServerLevel level, ServerPlayer player, Cuboid territory,
            ShelterStorageRelocation.Site expected) {
        var anchor = expected.footprint().min();
        var at = position(anchor);
        var state = MinecraftShelterBuildSnapshot.loadedState(level, player, territory::contains, at, anchor);
        if (state == null) return null;
        var block = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!expected.kind().namespace().equals(block.getNamespace())
                || !expected.kind().path().equals(block.getPath())) return null;
        var view = storage(level, player, territory, anchor, at, state);
        if (view == null || view.container().getContainerSize() != expected.slots()
                || !Cuboid.between(anchor, view.remote()).equals(expected.footprint())
                || !closed(level, view.identity().anchor())
                || view.identity().partner() != null && !closed(level, view.identity().partner())) return null;
        return view;
    }

    private static boolean closed(ServerLevel level, RandomizableContainerBlockEntity entity) {
        if (entity.getLevel() != level || entity.isRemoved()) return false;
        if (entity instanceof BarrelBlockEntity barrel) {
            return !barrel.getBlockState().getValue(BarrelBlock.OPEN) && barrel.getEntitiesWithContainerOpen().isEmpty();
        }
        return entity instanceof ChestBlockEntity chest && ChestBlockEntity.getOpenCount(level, chest.getBlockPos()) == 0
                && chest.getEntitiesWithContainerOpen().isEmpty();
    }

    static Option<PreparedTransfer> prepareSlots(ShelterStorageTransferJournal.Selection selection,
            Container source, Container target, HolderLookup.Provider registries) {
        var move = selection.move();
        var stack = transferableStack(move, source, target);
        return encodeStack(stack, move.expected(), registries).map(bytes -> new PreparedTransfer(selection, bytes));
    }

    private static ItemStack transferableStack(ShelterStorageRelocation.SlotMove move,
            Container source, Container target) {
        if (source == target || source.getContainerSize() != move.source().slots()
                || target.getContainerSize() != move.target().slots() || !target.getItem(move.targetSlot()).isEmpty()) {
            return ItemStack.EMPTY;
        }
        var stack = source.getItem(move.sourceSlot());
        if (stack.isEmpty() || !source.canTakeItem(target, move.sourceSlot(), stack)
                || !target.canPlaceItem(move.targetSlot(), stack) || stack.getCount() > target.getMaxStackSize(stack)) {
            return ItemStack.EMPTY;
        }
        return stack;
    }

    static Option<ShelterStorageRelocation.Observation> inspect(ServerLevel level, ServerPlayer player,
            Cuboid territory, BlockPoint source, MemoryBudget budget) {
        if (!level.getServer().isSameThread() || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return none();
        }
        var at = position(source);
        var state = MinecraftShelterBuildSnapshot.loadedState(level, player, territory::contains, at, source);
        if (state == null) return none();
        var view = storage(level, player, territory, source, at, state);
        if (view == null) return none();
        int count = view.container().getContainerSize();
        if (count < 1 || count > StorageStockSnapshot.MAX_SLOTS) return none();
        var admitted = budget.reserve(VIEW_BYTES_PER_SLOT * count + DIGEST_SCRATCH_BYTES).ok().toOptional();
        if (admitted.isEmpty()) return none();
        try (var scratch = admitted.orElseThrow()) {
            var block = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            var site = new ShelterStorageRelocation.Site(new NamespacedId(block.getNamespace(), block.getPath()),
                    Cuboid.between(source, view.remote()), count);
            return contents(site, view.container(), level.registryAccess());
        }
    }

    private static View storage(ServerLevel level, ServerPlayer player, Cuboid territory, BlockPoint source,
            BlockPos at, net.minecraft.world.level.block.state.BlockState state) {
        var local = entity(level, source, at);
        if (state.is(Blocks.BARREL) && local instanceof BarrelBlockEntity barrel) return new View(barrel, source, new StorageIdentity(barrel, null));
        if (!state.is(Blocks.CHEST) || !(local instanceof ChestBlockEntity chest)) return null;
        var type = state.getValue(ChestBlock.TYPE);
        if (type == ChestType.SINGLE) return new View(chest, source, new StorageIdentity(chest, null));
        var otherPos = at.relative(ChestBlock.getConnectedDirection(state));
        var other = new BlockPoint(otherPos.getX(), otherPos.getY(), otherPos.getZ());
        var partner = MinecraftShelterBuildSnapshot.loadedState(level, player, territory::contains, otherPos, other);
        if (partner == null || !partner.is(Blocks.CHEST) || partner.getValue(ChestBlock.TYPE) != type.getOpposite()
                || partner.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)
                || !otherPos.relative(ChestBlock.getConnectedDirection(partner)).equals(at)
                || !(entity(level, other, otherPos) instanceof ChestBlockEntity partnerChest)) return null;
        var joined = ChestBlock.getContainer((ChestBlock) Blocks.CHEST, state, level, at, true);
        return joined == null || joined.getContainerSize() != 54 ? null : new View(joined, other, new StorageIdentity(chest, partnerChest));
    }

    private static RandomizableContainerBlockEntity entity(ServerLevel level, BlockPoint point, BlockPos at) {
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), CHUNK_BLOCKS),
                Math.floorDiv(point.z(), CHUNK_BLOCKS));
        if (chunk == null || !(chunk.getBlockEntities().get(at) instanceof RandomizableContainerBlockEntity storage)
                || storage.isRemoved() || storage.isLocked() || storage.getLootTable() != null
                || storage.getCustomName() != null) return null;
        return storage;
    }

    static Option<ShelterStorageRelocation.Observation> contents(ShelterStorageRelocation.Site site,
            Container container, HolderLookup.Provider registries) {
        if (container.getContainerSize() != site.slots()) return none();
        var slots = new ArrayList<Option<ShelterStorageRelocation.Stack>>(site.slots());
        var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        for (int i = 0; i < site.slots(); i++) {
            var item = container.getItem(i);
            if (item.isEmpty()) {
                slots.add(none());
                continue;
            }
            var key = BuiltInRegistries.ITEM.getKey(item.getItem());
            var tag = ItemStack.CODEC.encodeStart(ops, item).result();
            if (tag.isEmpty()) return none();
            var digest = fingerprint(tag.orElseThrow()).toOptional();
            if (digest.isEmpty()) return none();
            slots.add(some(new ShelterStorageRelocation.Stack(new NamespacedId(key.getNamespace(), key.getPath()),
                    item.getCount(), digest.orElseThrow())));
        }
        return some(new ShelterStorageRelocation.Observation(site, slots));
    }

    /** Detached native item bytes; only a caller with an exact source observation can select this payload. */
    static Option<byte[]> encodeStack(ItemStack item, ShelterStorageRelocation.Stack expected, HolderLookup.Provider registries) {
        var tag = verifiedStackTag(item, expected, registries);
        if (tag.isNone()) return none();
        var result = new ByteArrayOutputStream();
        try (var sink = new DataOutputStream(new BoundedOutput(result))) {
            NbtIo.write(tag.toOptional().orElseThrow(), sink);
            return some(result.toByteArray());
        } catch (IOException outsideProfile) {
            return none();
        }
    }

    /** Decode only the independently selected bytes and recheck all native components before exposing a stack. */
    static Option<ItemStack> decodeStack(byte[] bytes, ShelterStorageRelocation.Stack expected, HolderLookup.Provider registries) {
        if (bytes.length == 0 || bytes.length > MAX_TAG_BYTES) return none();
        try (var input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var tag = NbtIo.read(input, new NbtAccounter(DIGEST_SCRATCH_BYTES, MAX_NESTING));
            if (input.read() != -1 || !fingerprint(tag).isSomeAnd(expected.componentsDigest()::equals)) return none();
            return ItemStack.CODEC.parse(RegistryOps.create(NbtOps.INSTANCE, registries), tag).result()
                    .filter(item -> matchesStackIdentity(item, expected)).map(item -> some(item)).orElseGet(
                            io.github.f000nkkk.livingrealms.foundation.prelude.Prelude::none);
        } catch (IOException | NbtException | ReportedNbtException outsideProfile) {
            return none();
        }
    }

    static boolean exactStack(ItemStack item, ShelterStorageRelocation.Stack expected,
            HolderLookup.Provider registries) {
        return verifiedStackTag(item, expected, registries).isSome();
    }

    private static Option<CompoundTag> verifiedStackTag(ItemStack item, ShelterStorageRelocation.Stack expected,
            HolderLookup.Provider registries) {
        if (!matchesStackIdentity(item, expected)) return none();
        var tag = ItemStack.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE, registries), item).result();
        if (tag.isEmpty() || !(tag.orElseThrow() instanceof CompoundTag compound)
                || !fingerprint(compound).isSomeAnd(expected.componentsDigest()::equals)) return none();
        return some(compound);
    }

    private static boolean matchesStackIdentity(ItemStack item, ShelterStorageRelocation.Stack expected) {
        if (item.isEmpty() || item.getCount() != expected.count()) return false;
        var id = BuiltInRegistries.ITEM.getKey(item.getItem());
        return expected.item().namespace().equals(id.getNamespace()) && expected.item().path().equals(id.getPath());
    }

    static Option<String> fingerprint(Tag tag) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var sink = new DataOutputStream(new BoundedOutput(new DigestOutputStream(OutputStream.nullOutputStream(), digest)))) {
                encode(tag, sink, 0);
            }
            return some(HexFormat.of().formatHex(digest.digest()));
        } catch (IOException outsideProfile) {
            return none();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static final class BoundedOutput extends OutputStream {
        private final OutputStream destination;
        private int remaining = MAX_TAG_BYTES;

        BoundedOutput(OutputStream destination) { this.destination = destination; }

        @Override public void write(int value) throws IOException {
            consume(1);
            destination.write(value);
        }

        @Override public void write(byte[] values, int offset, int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, values.length);
            consume(length);
            destination.write(values, offset, length);
        }

        private void consume(int length) throws IOException {
            if (length > remaining) throw new IOException("Storage stack exceeds byte budget");
            remaining -= length;
        }
    }

    private static void encode(Tag tag, DataOutputStream sink, int depth) throws IOException {
        if (depth > MAX_NESTING) throw new IOException("Storage stack nested too deeply");
        sink.writeByte(tag.getId());
        switch (tag) {
            case CompoundTag map -> {
                if (map.size() > MAX_ENTRIES) throw new IOException("Too many stack components");
                sink.writeInt(map.size());
                for (String key : map.keySet().stream().sorted().toList()) {
                    sink.writeUTF(key);
                    encode(map.get(key), sink, depth + 1);
                }
            }
            case ListTag list -> {
                if (list.size() > MAX_ENTRIES) throw new IOException("Too many stack component entries");
                sink.writeInt(list.size());
                for (int i = 0; i < list.size(); i++) encode(list.get(i), sink, depth + 1);
            }
            default -> tag.write(sink);
        }
    }

    private static BlockPos position(BlockPoint point) {
        return new BlockPos(point.x(), point.y(), point.z());
    }
}
