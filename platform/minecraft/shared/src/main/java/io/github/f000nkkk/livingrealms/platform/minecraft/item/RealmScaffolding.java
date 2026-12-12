package io.github.f000nkkk.livingrealms.platform.minecraft.item;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ScaffoldingBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.Fluids;

/** Vanilla collision, climb, waterlogging and placement extension with an independent support network. */
public final class RealmScaffolding extends ScaffoldingBlock implements EntityBlock {
    public static final BooleanProperty MANAGED = BooleanProperty.create("managed");
    public static final String PATH = "realm_scaffolding";
    private static final Identifier ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH);
    public static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);
    public static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, ID);

    private RealmScaffolding(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(MANAGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(MANAGED);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos position, BlockState state) {
        return state.getValue(MANAGED) ? RealmScaffoldClaim.create(position, state) : null;
    }

    public static Block create() {
        return new RealmScaffolding(BlockBehaviour.Properties.ofFullCopy(Blocks.SCAFFOLDING)
                .setId(BLOCK_KEY).noLootTable());
    }

    public static Item item(Block block) {
        return new ScaffoldingBlockItem(block, new Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix()) {
            @Override
            public BlockPlaceContext updatePlacementContext(BlockPlaceContext context) {
                var world = context.getLevel();
                var clicked = context.getClickedPos();
                if (world.getBlockState(clicked).is(getBlock())) {
                    return super.updatePlacementContext(context);
                }
                // The inherited branch tests only vanilla block IDs for an initial placement.
                return supportDistance(world, clicked) < STABILITY_MAX_DISTANCE ? context : null;
            }
        };
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var world = context.getLevel();
        var position = context.getClickedPos();
        return withSupport(defaultBlockState().setValue(WATERLOGGED,
                world.getFluidState(position).is(Fluids.WATER)), world, position);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader world, BlockPos position) {
        return supportDistance(world, position) < STABILITY_MAX_DISTANCE;
    }

    @Override
    protected void tick(BlockState state, ServerLevel world, BlockPos position, RandomSource random) {
        var next = withSupport(state, world, position);
        if (next.getValue(DISTANCE) == STABILITY_MAX_DISTANCE) {
            if (state.getValue(DISTANCE) == STABILITY_MAX_DISTANCE) {
                FallingBlockEntity.fall(world, position, next.setValue(MANAGED, false)).dropItem = false;
            } else {
                world.destroyBlock(position, false);
            }
        } else if (next != state) {
            world.setBlockAndUpdate(position, next);
        }
    }

    private static BlockState withSupport(BlockState state, BlockGetter world, BlockPos position) {
        int distance = supportDistance(world, position);
        return state.setValue(DISTANCE, distance)
                .setValue(BOTTOM, distance > 0 && !isRealmScaffold(world.getBlockState(position.below())));
    }

    private static boolean isRealmScaffold(BlockState state) {
        return state.getBlock() instanceof RealmScaffolding;
    }

    private static int supportDistance(BlockGetter world, BlockPos position) {
        var below = position.below();
        var base = world.getBlockState(below);
        int distance = STABILITY_MAX_DISTANCE;
        if (isRealmScaffold(base)) {
            distance = base.getValue(DISTANCE);
        } else if (base.isFaceSturdy(world, below, Direction.UP)) {
            return 0;
        }
        for (var direction : Direction.Plane.HORIZONTAL) {
            var side = world.getBlockState(position.relative(direction));
            if (isRealmScaffold(side)) {
                distance = Math.min(distance, side.getValue(DISTANCE) + 1);
                if (distance == 1) break;
            }
        }
        return distance;
    }
}
