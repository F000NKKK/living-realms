package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end independent model, intentionally outside the mutation-test suite. */
final class QueryEngineValidationTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final int A_BIT = 1;
    private static final int B_BIT = 2;
    private static final int MAX_LIVE = 24;
    private static final int ENTITY_CAPACITY = 128;
    private static final int CHUNK_CAPACITY = 8;
    private static final int COMMAND_CAPACITY = 16;
    private static final int ROUNDS = 300;
    private static final int REGISTRY_BYTES = 8192;
    private static final int COMMAND_BYTES = 512;
    private static final int BUDGET = 65536;
    private static final long[] SEEDS = {17L, 97L, 2026L};

    private record State(int tags, int value) {}
    private record Command(long handle, int operation, int component) {}
    private record Filter(int all, int any, int none, QuerySpecification spec, PreparedQuery plan) {}

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(A, 1, List.of()));
        builder.register(new ComponentSchema(B, 1, List.of()));
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeSignature tags(ComponentTypeRegistry catalog, int bits) {
        var ids = new java.util.ArrayList<NamespacedId>();
        if ((bits & A_BIT) != 0) {
            ids.add(A);
        }
        if ((bits & B_BIT) != 0) {
            ids.add(B);
        }
        return ArchetypeSignature.of(catalog, ids);
    }

    private static Filter filter(EcsStorage store, ComponentTypeRegistry catalog, int all, int any, int none) {
        var spec = new QuerySpecification(tags(catalog, all), tags(catalog, any), tags(catalog, none));
        return new Filter(all, any, none, spec, store.prepareQuery(spec));
    }

    private static Set<Long> expected(Map<Long, State> model, Filter filter) {
        var expected = new HashSet<Long>();
        model.forEach((handle, state) -> {
            int bits = state.tags();
            if ((bits & filter.all()) == filter.all() && (bits & filter.none()) == 0
                    && (filter.any() == 0 || (bits & filter.any()) != 0)) {
                expected.add(handle);
            }
        });
        return expected;
    }

    private static void verify(EcsStorage store, Map<Long, State> model, List<Filter> filters) {
        assertEquals(model.size(), store.size());
        for (var filter : filters) {
            var expected = expected(model, filter);
            assertEquals(expected.size(), store.countMatching(filter.spec()));
            assertEquals(expected.size(), filter.plan().count());
            long[] output = new long[MAX_LIVE];
            int count = filter.plan().copyHandles(output, 0);
            assertEquals(expected.size(), count);
            var copied = new HashSet<Long>();
            for (int i = 0; i < count; i++) {
                assertTrue(copied.add(output[i]));
            }
            assertEquals(expected, copied);
            var visited = new HashSet<Long>();
            filter.plan().forEachChunk(chunk -> {
                for (int row = 0; row < chunk.size(); row++) {
                    long handle = chunk.handleAt(row);
                    assertTrue(visited.add(handle));
                    var state = model.get(handle);
                    assertEquals(state.value(), chunk.getInt(row, 2, 0));
                }
            });
            assertEquals(expected, visited);
        }
        model.forEach((handle, state) -> {
            assertTrue(store.isLiveLocal(handle));
            assertEquals((state.tags() & A_BIT) != 0, store.hasComponent(handle, 0));
            assertEquals((state.tags() & B_BIT) != 0, store.hasComponent(handle, 1));
            assertEquals(state.value(), store.getInt(handle, 2, 0));
        });
    }

    private static StructuralCommandReport applyModel(Map<Long, State> model, ArrayDeque<Command> queue, int limit) {
        int changed = 0;
        int unchanged = 0;
        int stale = 0;
        for (int i = 0; i < limit && !queue.isEmpty(); i++) {
            var command = queue.removeFirst();
            var state = model.get(command.handle());
            if (state == null) {
                stale++;
            } else if (command.operation() == 0) {
                model.remove(command.handle());
                changed++;
            } else {
                int bit = 1 << command.component();
                int next = command.operation() == 1 ? state.tags() | bit : state.tags() & ~bit;
                if (next == state.tags()) {
                    unchanged++;
                } else {
                    model.put(command.handle(), new State(next, state.value()));
                    changed++;
                }
            }
        }
        return new StructuralCommandReport(changed, unchanged, stale, 0);
    }

    private static void enqueue(StructuralCommandBuffer buffer, ArrayDeque<Command> queue, Command command) {
        boolean accepted = switch (command.operation()) {
            case 0 -> buffer.tryDestroy(command.handle());
            case 1 -> buffer.tryAdd(command.handle(), command.component(), CHUNK_CAPACITY);
            default -> buffer.tryRemove(command.handle(), command.component(), CHUNK_CAPACITY);
        };
        assertEquals(queue.size() < COMMAND_CAPACITY, accepted);
        if (accepted) {
            queue.addLast(command);
        }
    }

    @Test
    void queriesAndDeferredPlaybackAgreeWithIndependentModel() {
        for (var backend : MemoryBackend.values()) {
            for (long seed : SEEDS) {
                exercise(backend, seed);
            }
        }
    }

    private static void exercise(MemoryBackend backend, long seed) {
        var catalog = catalog();
        var random = new Random(seed);
        var budget = new MemoryBudget(BUDGET);
        var plain = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
        var model = new HashMap<Long, State>();
        var pending = new ArrayDeque<Command>();
        int changed = 0;
        int stale = 0;
        int unchanged = 0;
        try (var scope = new MemoryScope(budget, backend);
                var store = EcsStorage.openReclaimable(budget, backend, REGISTRY_BYTES, ENTITY_CAPACITY,
                        catalog, BUDGET).unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var arena = scope.allocateArena(COMMAND_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var buffer = store.allocateCommandBuffer(arena, COMMAND_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var filters = List.of(filter(store, catalog, 0, 0, 0),
                    filter(store, catalog, A_BIT, 0, B_BIT),
                    filter(store, catalog, 0, A_BIT | B_BIT, 0),
                    filter(store, catalog, A_BIT | B_BIT, 0, 0),
                    filter(store, catalog, 0, 0, A_BIT | B_BIT));
            for (int round = 0; round < ROUNDS; round++) {
                while (model.size() < MAX_LIVE && (model.isEmpty() || random.nextBoolean())) {
                    long handle = store.tryCreateLocal(plain, CHUNK_CAPACITY)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertNotEquals(GenerationalSlots.NO_HANDLE, handle);
                    model.put(handle, new State(0, random.nextInt()));
                    store.setInt(handle, 2, 0, model.get(handle).value());
                }
                verify(store, model, filters);
                filters.getFirst().plan().forEachChunk(chunk -> {
                    for (int row = 0; row < chunk.size(); row++) {
                        long handle = chunk.handleAt(row);
                        var state = model.get(handle);
                        int next = state.value() + 1;
                        chunk.setInt(row, 2, 0, next);
                        model.put(handle, new State(state.tags(), next));
                        enqueue(buffer, pending, new Command(handle, random.nextInt(3), random.nextInt(2)));
                    }
                });
                enqueue(buffer, pending, new Command(GenerationalSlots.NO_HANDLE, 0, 0));
                verify(store, model, filters);
                int limit = 1 + random.nextInt(COMMAND_CAPACITY);
                var expected = applyModel(model, pending, limit);
                assertEquals(expected, buffer.flush(limit));
                changed += expected.changed();
                stale += expected.stale();
                unchanged += expected.unchanged();
                assertEquals(pending.size(), buffer.size());
                store.maintainEmptyChunks(round, new ChunkReclamationPolicy(0, 0, ENTITY_CAPACITY));
                verify(store, model, filters);
                assertTrue(budget.reservedBytes() <= BUDGET);
            }
            assertEquals(applyModel(model, pending, COMMAND_CAPACITY), buffer.flush(COMMAND_CAPACITY));
            verify(store, model, filters);
            assertTrue(changed > ROUNDS);
            assertTrue(stale > 0);
            assertTrue(unchanged > 0);
            for (long handle : model.keySet()) {
                assertTrue(store.destroyLocal(handle));
            }
            model.clear();
            store.maintainEmptyChunks(ROUNDS, new ChunkReclamationPolicy(0, 0, ENTITY_CAPACITY));
            assertEquals(0, store.chunkCount());
            verify(store, model, filters);
            assertEquals(REGISTRY_BYTES + COMMAND_BYTES, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
