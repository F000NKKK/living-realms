package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.HashMap;
import java.util.IdentityHashMap;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleBlockState;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Request-local, server-thread reader; never requests chunk loading or generation. */
final class MinecraftSampleReader implements BlockSample.Reader {

    private static final int CHUNK_BLOCKS = 16;
    private static final java.util.Set<NamespacedId> VANILLA_AIR = java.util.Set.of(
            new NamespacedId("minecraft", "air"), new NamespacedId("minecraft", "cave_air"),
            new NamespacedId("minecraft", "void_air"));

    /** Conservative first-slice policy; modded air semantics require a capability adapter. */
    static boolean isVanillaAir(SampleBlockState state) {
        return VANILLA_AIR.contains(state.block());
    }

    private final ServerLevel level;
    private final int maxCachedStates;
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
    private final IdentityHashMap<BlockState, Option<SampleBlockState>> states = new IdentityHashMap<>();

    MinecraftSampleReader(ServerLevel level, int maxCachedStates) {
        this.level = requireNonNull(level);
        if (maxCachedStates <= 0) {
            throw new IllegalArgumentException("Invalid trusted reader capacity");
        }
        this.maxCachedStates = maxCachedStates;
    }

    @Override
    public Option<SampleBlockState> read(int x, int y, int z) {
        if (y < level.getMinY() || (long) y >= (long) level.getMinY() + level.getHeight()) {
            return none();
        }
        // getChunkNow never schedules loading; read directly from the returned loaded chunk.
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(x, CHUNK_BLOCKS),
                Math.floorDiv(z, CHUNK_BLOCKS));
        if (chunk == null) {
            return none();
        }
        var state = chunk.getBlockState(position.set(x, y, z));
        var cached = states.get(state);
        if (cached != null) {
            return cached;
        }
        var converted = convert(state);
        if (states.size() < maxCachedStates && converted.isSome()) {
            states.put(state, converted);
        }
        return converted;
    }

    private static Option<SampleBlockState> convert(BlockState state) {
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        var properties = state.getProperties();
        if (id == null || properties.size() > SampleBlockState.MAX_PROPERTIES
                || id.getNamespace().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH
                || id.getPath().length() > SampleBlockState.MAX_IDENTIFIER_LENGTH) {
            return none();
        }
        var values = new HashMap<String, String>();
        for (var property : properties) {
            var name = property.getName();
            var value = propertyValue(state, property);
            if (name.length() > SampleBlockState.MAX_PROPERTY_LENGTH
                    || value.length() > SampleBlockState.MAX_PROPERTY_LENGTH) {
                return none();
            }
            values.put(name, value);
        }
        return some(new SampleBlockState(new NamespacedId(id.getNamespace(), id.getPath()), values));
    }

    private static <T extends Comparable<T>> String propertyValue(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }
}
