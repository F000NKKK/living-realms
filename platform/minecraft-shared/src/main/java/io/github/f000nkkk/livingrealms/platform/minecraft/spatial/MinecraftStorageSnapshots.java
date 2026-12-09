package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.core.knowledge.StorageStockGroup;
import io.github.f000nkkk.livingrealms.core.knowledge.StorageStockSnapshot;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Read-only vanilla physical block adapters. Not registered with live gameplay yet. */
final class MinecraftStorageSnapshots {

    private static final int STORAGE_SLOTS = 27;
    private static final int FURNACE_SLOTS = 3;
    private static final int FURNACE_INPUT = 0;
    private static final int FURNACE_FUEL = 1;

    sealed interface Failure permits Admission, SnapshotRejected {}

    enum Admission implements Failure { UNAVAILABLE, UNSUPPORTED, LOCKED, LOOT_PENDING, INVALID_ITEM }

    record SnapshotRejected(StorageStockSnapshot.Failure cause) implements Failure {}

    private MinecraftStorageSnapshots() {}

    /**
     * Trusted server-owner caller must already have resolved the loaded physical
     * block and authorized its settlement read and eligible output extraction.
     * Does not resolve chunks, open menus, unpack loot or combine chest halves.
     * No player inventory, arbitrary mod subclass or live reference escapes.
     */
    static Result<StorageStockGroup.Source, Failure> capture(BlockEntity entity, MemoryBudget budget) {
        requireNonNull(entity);
        requireNonNull(budget);
        if (!(entity.getLevel() instanceof ServerLevel level) || entity.isRemoved()
                || !level.getServer().isSameThread()) {
            return err(Admission.UNAVAILABLE);
        }
        if (!(entity instanceof BaseContainerBlockEntity container)) {
            return err(Admission.UNSUPPORTED);
        }
        var type = entity.getClass();
        boolean storage = type == ChestBlockEntity.class || type == TrappedChestBlockEntity.class
                || type == BarrelBlockEntity.class;
        boolean furnace = type == FurnaceBlockEntity.class || type == BlastFurnaceBlockEntity.class
                || type == SmokerBlockEntity.class;
        if (!storage && !furnace) {
            return err(Admission.UNSUPPORTED);
        }
        if (container.isLocked()) {
            return err(Admission.LOCKED);
        }
        if (container instanceof RandomizableContainerBlockEntity randomizable && randomizable.getLootTable() != null) {
            return err(Admission.LOOT_PENDING);
        }
        int size = container.getContainerSize();
        if (size != (storage ? STORAGE_SLOTS : FURNACE_SLOTS)) {
            return err(Admission.UNSUPPORTED);
        }
        var slots = new ArrayList<StorageStockSnapshot.Slot>(size);
        for (int index = 0; index < size; index++) {
            var stack = container.getItem(index);
            if (stack.isEmpty() || !stack.getComponentsPatch().isEmpty()) {
                continue;
            }
            var item = stack.getItem();
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (id == null || BuiltInRegistries.ITEM.getValue(id) != item) {
                return err(Admission.INVALID_ITEM);
            }
            var role = storage ? StorageStockSnapshot.Role.STORAGE
                    : index == FURNACE_INPUT ? StorageStockSnapshot.Role.PRODUCTION_INPUT
                    : index == FURNACE_FUEL ? StorageStockSnapshot.Role.FUEL
                    : StorageStockSnapshot.Role.PRODUCTION_OUTPUT;
            slots.add(new StorageStockSnapshot.Slot(new NamespacedId(id.getNamespace(), id.getPath()),
                    stack.getCount(), role));
        }
        var position = entity.getBlockPos();
        return StorageStockSnapshot.capture(slots, budget).<Failure>mapErr(SnapshotRejected::new)
                .map(snapshot -> new StorageStockGroup.Source(MinecraftRealmZones.dimension(level),
                        new BlockPoint(position.getX(), position.getY(), position.getZ()), snapshot));
    }
}
