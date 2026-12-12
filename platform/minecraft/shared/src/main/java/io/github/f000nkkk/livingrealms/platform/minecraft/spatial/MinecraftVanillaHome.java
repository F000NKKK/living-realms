package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Read-only catalogue entry for the house shipped with the running game, not a placement command. */
final class MinecraftVanillaHome {
    private static final String RESOURCE = "/data/minecraft/structure/village/plains/houses/plains_small_house_1.nbt";
    private static final long MAX_TEMPLATE_BYTES = 1L << 20;
    private static final int SIDE = 7;
    private static final int CELLS = SIDE * SIDE * SIDE;
    private static final int MAX_PALETTE = 64;
    private static final BlockPos ENTRANCE = new BlockPos(0, 0, 3);
    private static final BlockPos INTERIOR = new BlockPos(3, 0, 3);
    private static final String ENTRANCE_STATE = "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]";
    private static final String INTERIOR_STATE = "minecraft:oak_planks";
    private static final Set<Block> ALLOWED = Set.of(Blocks.AIR, Blocks.JIGSAW,
            Blocks.COBBLESTONE, Blocks.OAK_PLANKS, Blocks.OAK_STAIRS, Blocks.STRIPPED_OAK_LOG,
            Blocks.BED.white(), Blocks.OAK_DOOR, Blocks.GLASS_PANE, Blocks.WALL_TORCH);

    enum Failure { UNAVAILABLE, INVALID_TEMPLATE, UNSUPPORTED_BLOCK }
    record Need(Item item, int count) {}
    record Quote(int width, int height, int depth, int blocks, List<Need> items) {}
    record Cell(BlockPos point, BlockState state) {}
    /** Paired cells consume one item; the eventual executor must accept or refuse them together. */
    record Placement(Item item, List<Cell> cells, List<BlockPos> supports) {
        Placement {
            cells = List.copyOf(cells);
            supports = List.copyOf(supports);
        }
    }

    /** Bounded cold catalogue data, not a route or approval to mutate the world. */
    record Plan(Quote quote, List<Placement> placements, List<BlockPos> groundSupports) {
        Plan {
            placements = List.copyOf(placements);
            groundSupports = List.copyOf(groundSupports);
        }
    }

    private MinecraftVanillaHome() {}

    static BlockPos entrance() {
        return ENTRANCE;
    }

    static Result<Quote, Failure> read() {
        return readPlan().map(Plan::quote);
    }

    static Result<Plan, Failure> readPlan() {
        try (var input = StructureTemplate.class.getResourceAsStream(RESOURCE)) {
            if (input == null) return err(Failure.UNAVAILABLE);
            return plan(NbtIo.readCompressed(input, NbtAccounter.create(MAX_TEMPLATE_BYTES)));
        } catch (IOException failure) {
            return err(Failure.UNAVAILABLE);
        }
    }

    static Result<Plan, Failure> plan(CompoundTag root) {
        var size = root.getListOrEmpty("size");
        var palette = root.getListOrEmpty("palette");
        var rows = root.getListOrEmpty("blocks");
        if (size.size() != 3 || size.getIntOr(0, 0) != SIDE || size.getIntOr(1, 0) != SIDE
                || size.getIntOr(2, 0) != SIDE || rows.size() != CELLS
                || palette.isEmpty() || palette.size() > MAX_PALETTE || root.contains("palettes")
                || !root.getListOrEmpty("entities").isEmpty() || root.getList("entities").isEmpty()) {
            return err(Failure.INVALID_TEMPLATE);
        }
        var states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++) {
            var tag = palette.getCompoundOrEmpty(i);
            var id = Identifier.tryParse(tag.getStringOr("id", ""));
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return err(Failure.UNSUPPORTED_BLOCK);
            var state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, tag);
            if (!ALLOWED.contains(state.getBlock()) || !NbtUtils.writeBlockState(state).equals(tag)) {
                return err(Failure.UNSUPPORTED_BLOCK);
            }
            states[i] = state;
        }
        var grid = new BlockState[CELLS];
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompoundOrEmpty(i);
            var at = row.getListOrEmpty("pos");
            int stateIndex = row.getIntOr("state", -1);
            if (at.size() != 3 || stateIndex < 0 || stateIndex >= states.length) {
                return err(Failure.INVALID_TEMPLATE);
            }
            var point = new BlockPos(at.getIntOr(0, -1), at.getIntOr(1, -1), at.getIntOr(2, -1));
            int key = index(point);
            if (key < 0 || grid[key] != null) return err(Failure.INVALID_TEMPLATE);
            var state = states[stateIndex];
            if (state.is(Blocks.JIGSAW)) {
                var finalState = row.getCompoundOrEmpty("nbt").getStringOr("final_state", "");
                if (point.equals(ENTRANCE) && finalState.equals(ENTRANCE_STATE)) {
                    state = Blocks.OAK_STAIRS.defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
                } else if (point.equals(INTERIOR) && finalState.equals(INTERIOR_STATE)) {
                    state = Blocks.OAK_PLANKS.defaultBlockState();
                } else {
                    return err(Failure.UNSUPPORTED_BLOCK);
                }
            } else if (row.contains("nbt") || point.equals(ENTRANCE) || point.equals(INTERIOR)) {
                return err(Failure.UNSUPPORTED_BLOCK);
            }
            grid[key] = state;
        }
        return placements(grid);
    }

    private static Result<Plan, Failure> placements(BlockState[] grid) {
        var totals = new TreeMap<Identifier, Integer>();
        var pending = new ArrayList<Placement>(CELLS);
        var ground = new ArrayList<BlockPos>();
        int blocks = 0;
        for (int y = 0; y < SIDE; y++) {
            for (int z = 0; z < SIDE; z++) {
                for (int x = 0; x < SIDE; x++) {
                    var point = new BlockPos(x, y, z);
                    var state = grid[index(point)];
                    if (state.isAir()) continue;
                    blocks++;
                    var group = new ArrayList<Cell>(2);
                    group.add(new Cell(point, state));
                    var supports = new ArrayList<BlockPos>(2);
                    if (y == 0) require(supports, point.below());
                    if (state.is(Blocks.OAK_DOOR)) {
                        var half = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
                        boolean upper = half == DoubleBlockHalf.UPPER;
                        var other = upper ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER;
                        if (!same(grid, upper ? point.below() : point.above(),
                                state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, other))) {
                            return err(Failure.INVALID_TEMPLATE);
                        }
                        if (upper) continue;
                        group.add(new Cell(point.above(), grid[index(point.above())]));
                        require(supports, point.below());
                    } else if (state.is(Blocks.BED.white())) {
                        var part = state.getValue(BlockStateProperties.BED_PART);
                        boolean head = part == BedPart.HEAD;
                        var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                        if (!same(grid, point.relative(head ? facing.getOpposite() : facing),
                                state.setValue(BlockStateProperties.BED_PART, head ? BedPart.FOOT : BedPart.HEAD))) {
                            return err(Failure.INVALID_TEMPLATE);
                        }
                        if (head) continue;
                        var headPoint = point.relative(facing);
                        group.add(new Cell(headPoint, grid[index(headPoint)]));
                        require(supports, point.below());
                        require(supports, headPoint.below());
                    } else if (state.is(Blocks.WALL_TORCH)) {
                        var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                        require(supports, point.relative(facing.getOpposite()));
                    }
                    var item = state.is(Blocks.WALL_TORCH) ? Items.TORCH : state.getBlock().asItem();
                    if (item == Items.AIR) return err(Failure.UNSUPPORTED_BLOCK);
                    for (var support : supports) {
                        if (support.getY() == -1) {
                            require(ground, support);
                        } else {
                            int supportIndex = index(support);
                            if (supportIndex < 0 || !structural(grid[supportIndex])) {
                                return err(Failure.INVALID_TEMPLATE);
                            }
                        }
                    }
                    pending.add(new Placement(item, group, supports));
                    totals.merge(BuiltInRegistries.ITEM.getKey(item), 1, Integer::sum);
                }
            }
        }
        var items = new ArrayList<Need>(totals.size());
        for (Map.Entry<Identifier, Integer> entry : totals.entrySet()) {
            items.add(new Need(BuiltInRegistries.ITEM.getValue(entry.getKey()), entry.getValue()));
        }
        // Preserve scan order within each pass. A same-level wall must precede its torch.
        var ordered = new ArrayList<Placement>(pending.size());
        var placed = new boolean[CELLS];
        while (!pending.isEmpty()) {
            int before = pending.size();
            for (var iter = pending.iterator(); iter.hasNext();) {
                var placement = iter.next();
                if (placement.supports().stream().anyMatch(at -> at.getY() >= 0 && !placed[index(at)])) continue;
                for (var cell : placement.cells()) placed[index(cell.point())] = true;
                ordered.add(placement);
                iter.remove();
            }
            if (pending.size() == before) return err(Failure.INVALID_TEMPLATE);
        }
        return ok(new Plan(new Quote(SIDE, SIDE, SIDE, blocks, List.copyOf(items)), ordered, ground));
    }

    /** Include grounded fill without charging twice for any paired house component. */
    static List<PlacementMaterialDemand.ItemCount> demand(Quote quote, MinecraftVanillaHomeSite.Site site) {
        var totals = new TreeMap<NamespacedId, Integer>();
        for (var need : quote.items()) {
            var key = BuiltInRegistries.ITEM.getKey(need.item());
            totals.put(new NamespacedId(key.getNamespace(), key.getPath()), need.count());
        }
        if (!site.foundation().isEmpty()) {
            var key = BuiltInRegistries.ITEM.getKey(Items.COBBLESTONE);
            totals.merge(new NamespacedId(key.getNamespace(), key.getPath()), site.foundation().size(), Integer::sum);
        }
        return totals.entrySet().stream()
                .map(entry -> new PlacementMaterialDemand.ItemCount(entry.getKey(), entry.getValue())).toList();
    }

    private static void require(List<BlockPos> positions, BlockPos support) {
        if (!positions.contains(support)) positions.add(support);
    }

    // Only the known structural palette may support attached furniture in this catalogue.
    // The corresponding native survival check still belongs to the world placement adapter.
    private static boolean structural(BlockState state) {
        return state.is(Blocks.COBBLESTONE) || state.is(Blocks.OAK_PLANKS)
                || state.is(Blocks.STRIPPED_OAK_LOG) || state.is(Blocks.OAK_STAIRS);
    }

    private static boolean same(BlockState[] grid, BlockPos point, BlockState expected) {
        int i = index(point);
        return i >= 0 && grid[i] == expected;
    }

    private static int index(BlockPos point) {
        int x = point.getX(), y = point.getY(), z = point.getZ();
        return x < 0 || x >= SIDE || y < 0 || y >= SIDE || z < 0 || z >= SIDE
                ? -1 : (y * SIDE + z) * SIDE + x;
    }
}
