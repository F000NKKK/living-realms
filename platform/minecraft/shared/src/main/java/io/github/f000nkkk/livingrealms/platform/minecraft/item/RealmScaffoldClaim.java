package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Local physical identity of one construction installation, not an order or save receipt. */
public final class RealmScaffoldClaim extends BlockEntity {
    public static final String PATH = "realm_scaffold_claim";
    public static final ResourceKey<BlockEntityType<?>> KEY = ResourceKey.create(Registries.BLOCK_ENTITY_TYPE,
            Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH));
    private static final String CLAIM = "construction_claim";
    private Installation installation;

    public record Installation(UUID order, UUID token, BlockPos position) {
        static final Codec<Installation> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("order").forGetter(Installation::order),
                UUIDUtil.CODEC.fieldOf("token").forGetter(Installation::token),
                BlockPos.CODEC.fieldOf("position").forGetter(Installation::position)
        ).apply(instance, Installation::new));

        /** Decode the recorded claim without initializing live registries or creating an entity. */
        public static Optional<Installation> fromSavedEntity(CompoundTag entity) {
            var tag = Objects.requireNonNull(entity).get(CLAIM);
            return tag == null ? Optional.empty() : CODEC.parse(NbtOps.INSTANCE, tag).result();
        }

        public Installation {
            Objects.requireNonNull(order);
            Objects.requireNonNull(token);
            position = Objects.requireNonNull(position).immutable();
        }
    }

    public static BlockEntityType<RealmScaffoldClaim> type(Block block) {
        return new BlockEntityType<>(RealmScaffoldClaim::new, Set.of(block)) {
            @Override
            public boolean onlyOpCanSetNbt() {
                return true;
            }
        };
    }

    static RealmScaffoldClaim create(BlockPos pos, BlockState state) {
        return new RealmScaffoldClaim(pos, state);
    }

    private RealmScaffoldClaim(BlockPos pos, BlockState state) {
        super(Objects.requireNonNull(BuiltInRegistries.BLOCK_ENTITY_TYPE.getValue(KEY.identifier())), pos, state);
    }

    /** Read only an already loaded block. A matching state without its tag is never owned. */
    public static Optional<Installation> observed(ServerLevel world, BlockPos position) {
        if (!world.getServer().isSameThread()) return Optional.empty();
        var claim = loadedClaim(world, position);
        return claim == null ? Optional.empty() : claim.installation();
    }

    private static RealmScaffoldClaim loadedClaim(ServerLevel world, BlockPos position) {
        var chunk = world.getChunkSource().getChunkNow(Math.floorDiv(position.getX(), 16),
                Math.floorDiv(position.getZ(), 16));
        if (chunk == null) return null;
        var state = chunk.getBlockState(position);
        if (!(state.getBlock() instanceof RealmScaffolding) || !state.getValue(RealmScaffolding.MANAGED)) return null;
        var entity = chunk.getBlockEntity(position, LevelChunk.EntityCreationType.CHECK);
        return entity instanceof RealmScaffoldClaim claim && claim.getBlockState() == state ? claim : null;
    }

    /** Bind only the new entity produced by an authorized host mutation. */
    public boolean bindNew(Installation candidate) {
        Objects.requireNonNull(candidate);
        if (installation != null || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || isRemoved() || !candidate.position().equals(worldPosition)
                || loadedClaim(server, worldPosition) != this) return false;
        installation = candidate;
        setChanged();
        return true;
    }

    /** To establish ownership the host must also match its independent durable order receipt. */
    public Optional<Installation> installation() {
        return managed() && !isRemoved() ? Optional.ofNullable(installation) : Optional.empty();
    }

    private boolean managed() {
        var state = getBlockState();
        return state.getBlock() instanceof RealmScaffolding && state.getValue(RealmScaffolding.MANAGED);
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.storeNullable(CLAIM, Installation.CODEC, installation().orElse(null));
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        installation = managed() ? in.read(CLAIM, Installation.CODEC)
                .filter(claim -> claim.position().equals(worldPosition)).orElse(null) : null;
    }
}
