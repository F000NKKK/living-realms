package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class SystemAccessEnforcementTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId OTHER = new NamespacedId("livingrealms", "other");
    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final int BYTES = 4096;
    private static final int CAPACITY = 8;
    private static final int BYTE_FIELD = 0;
    private static final int SHORT_FIELD = 1;
    private static final int INT_FIELD = 2;
    private static final int LONG_FIELD = 3;
    private static final int FLOAT_FIELD = 4;
    private static final int DOUBLE_FIELD = 5;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        var fields = new ArrayList<ComponentField>();
        for (var type : ArenaColumnType.values()) {
            fields.add(new ComponentField(new NamespacedId("livingrealms",
                    type.name().toLowerCase(java.util.Locale.ROOT)), type));
        }
        builder.register(new ComponentSchema(DATA, 1, fields));
        builder.register(new ComponentSchema(OTHER, 1, fields));
        return builder.build(Revision.INITIAL);
    }

    private static void write(EcsStorage store, long handle, int component) {
        store.setByte(handle, component, BYTE_FIELD, (byte) 11);
        store.setShort(handle, component, SHORT_FIELD, (short) 22);
        store.setInt(handle, component, INT_FIELD, 33);
        store.setLong(handle, component, LONG_FIELD, 44L);
        store.setFloat(handle, component, FLOAT_FIELD, 55f);
        store.setDouble(handle, component, DOUBLE_FIELD, 66d);
    }

    private static void read(EcsStorage store, long handle, int component) {
        assertEquals((byte) 11, store.getByte(handle, component, BYTE_FIELD));
        assertEquals((short) 22, store.getShort(handle, component, SHORT_FIELD));
        assertEquals(33, store.getInt(handle, component, INT_FIELD));
        assertEquals(44L, store.getLong(handle, component, LONG_FIELD));
        assertEquals(55f, store.getFloat(handle, component, FLOAT_FIELD));
        assertEquals(66d, store.getDouble(handle, component, DOUBLE_FIELD));
    }

    private static void denyReads(EcsStorage store, long handle, int component) {
        assertThrows(IllegalStateException.class, () -> store.getByte(handle, component, BYTE_FIELD));
        assertThrows(IllegalStateException.class, () -> store.getShort(handle, component, SHORT_FIELD));
        assertThrows(IllegalStateException.class, () -> store.getInt(handle, component, INT_FIELD));
        assertThrows(IllegalStateException.class, () -> store.getLong(handle, component, LONG_FIELD));
        assertThrows(IllegalStateException.class, () -> store.getFloat(handle, component, FLOAT_FIELD));
        assertThrows(IllegalStateException.class, () -> store.getDouble(handle, component, DOUBLE_FIELD));
    }

    private static void denyWrites(EcsStorage store, long handle, int component) {
        assertThrows(IllegalStateException.class, () -> store.setByte(handle, component, BYTE_FIELD, (byte) 0));
        assertThrows(IllegalStateException.class, () -> store.setShort(handle, component, SHORT_FIELD, (short) 0));
        assertThrows(IllegalStateException.class, () -> store.setInt(handle, component, INT_FIELD, 0));
        assertThrows(IllegalStateException.class, () -> store.setLong(handle, component, LONG_FIELD, 0L));
        assertThrows(IllegalStateException.class, () -> store.setFloat(handle, component, FLOAT_FIELD, 0f));
        assertThrows(IllegalStateException.class, () -> store.setDouble(handle, component, DOUBLE_FIELD, 0d));
    }

    private static void write(QueryChunk chunk, int component) {
        chunk.setByte(0, component, BYTE_FIELD, (byte) 11);
        chunk.setShort(0, component, SHORT_FIELD, (short) 22);
        chunk.setInt(0, component, INT_FIELD, 33);
        chunk.setLong(0, component, LONG_FIELD, 44L);
        chunk.setFloat(0, component, FLOAT_FIELD, 55f);
        chunk.setDouble(0, component, DOUBLE_FIELD, 66d);
    }

    private static void read(QueryChunk chunk, int component) {
        assertEquals((byte) 11, chunk.getByte(0, component, BYTE_FIELD));
        assertEquals((short) 22, chunk.getShort(0, component, SHORT_FIELD));
        assertEquals(33, chunk.getInt(0, component, INT_FIELD));
        assertEquals(44L, chunk.getLong(0, component, LONG_FIELD));
        assertEquals(55f, chunk.getFloat(0, component, FLOAT_FIELD));
        assertEquals(66d, chunk.getDouble(0, component, DOUBLE_FIELD));
    }

    private static void denyReads(QueryChunk chunk, int component) {
        assertThrows(IllegalStateException.class, () -> chunk.getByte(0, component, BYTE_FIELD));
        assertThrows(IllegalStateException.class, () -> chunk.getShort(0, component, SHORT_FIELD));
        assertThrows(IllegalStateException.class, () -> chunk.getInt(0, component, INT_FIELD));
        assertThrows(IllegalStateException.class, () -> chunk.getLong(0, component, LONG_FIELD));
        assertThrows(IllegalStateException.class, () -> chunk.getFloat(0, component, FLOAT_FIELD));
        assertThrows(IllegalStateException.class, () -> chunk.getDouble(0, component, DOUBLE_FIELD));
    }

    private static void denyWrites(QueryChunk chunk, int component) {
        assertThrows(IllegalStateException.class, () -> chunk.setByte(0, component, BYTE_FIELD, (byte) 0));
        assertThrows(IllegalStateException.class, () -> chunk.setShort(0, component, SHORT_FIELD, (short) 0));
        assertThrows(IllegalStateException.class, () -> chunk.setInt(0, component, INT_FIELD, 0));
        assertThrows(IllegalStateException.class, () -> chunk.setLong(0, component, LONG_FIELD, 0L));
        assertThrows(IllegalStateException.class, () -> chunk.setFloat(0, component, FLOAT_FIELD, 0f));
        assertThrows(IllegalStateException.class, () -> chunk.setDouble(0, component, DOUBLE_FIELD, 0d));
    }

    @Test
    void allPrimitiveAccessPathsUseCurrentSystemPermissionsEvenForCachedQueries() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var data = ArchetypeSignature.of(catalog, List.of(DATA));
            var both = ArchetypeSignature.of(catalog, List.of(DATA, OTHER));
            var budget = new MemoryBudget(BYTES);
            try (var store = EcsStorage.open(budget, backend, BYTES, CAPACITY, catalog)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                long handle = store.tryCreateLocal(new ArchetypeLayout(both), 2)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var query = store.prepareQuery(new QuerySpecification(both, empty, empty));
                write(store, handle, 1);
                assertEquals(1, query.count());
                var writer = new SystemDescriptor(A, new SystemAccess(empty, data), Set.of());
                var reader = new SystemDescriptor(B, new SystemAccess(data, empty), Set.of(A));
                var denied = new SystemDescriptor(C, new SystemAccess(empty, empty), Set.of(B));
                var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog,
                        List.of(denied, reader, writer)));
                var executor = new SequentialSystemExecutor(store, plan, Map.of(
                        A, (tick, current) -> {
                            write(current, handle, 0);
                            read(current, handle, 0);
                            denyReads(store, handle, 1);
                            denyWrites(store, handle, 1);
                            query.forEachChunk(chunk -> {
                                write(chunk, 0);
                                read(chunk, 0);
                                denyReads(chunk, 1);
                                denyWrites(chunk, 1);
                                assertThrows(IllegalStateException.class, () -> chunk.addFloats(1, FLOAT_FIELD, 1));
                                assertThrows(IllegalStateException.class, () -> chunk.sumFloats(1, FLOAT_FIELD));
                                assertThrows(IllegalStateException.class, () -> chunk.addScaledFloats(
                                        0, FLOAT_FIELD, 1, FLOAT_FIELD, 1));
                                assertThrows(IllegalStateException.class, () -> chunk.addScaledFloats(
                                        1, FLOAT_FIELD, 0, FLOAT_FIELD, 1));
                                assertEquals(55.0, chunk.sumFloats(0, FLOAT_FIELD));
                                chunk.addFloats(0, FLOAT_FIELD, 5);
                                chunk.addScaledFloats(0, FLOAT_FIELD, 0, FLOAT_FIELD, -0.5f);
                                chunk.addFloats(0, FLOAT_FIELD, 25);
                                assertEquals(55.0, chunk.sumFloats(0, FLOAT_FIELD));
                            });
                        },
                        B, (tick, current) -> {
                            read(current, handle, 0);
                            denyWrites(current, handle, 0);
                            query.forEachChunk(chunk -> {
                                read(chunk, 0);
                                denyWrites(chunk, 0);
                                assertEquals(55.0, chunk.sumFloats(0, FLOAT_FIELD));
                                assertThrows(IllegalStateException.class, () -> chunk.addFloats(0, FLOAT_FIELD, 1));
                                assertThrows(IllegalStateException.class, () -> chunk.addScaledFloats(
                                        0, FLOAT_FIELD, 0, FLOAT_FIELD, 1));
                            });
                        },
                        C, (tick, current) -> {
                            denyReads(current, handle, 0);
                            denyWrites(current, handle, 0);
                            query.forEachChunk(chunk -> {
                                denyReads(chunk, 0);
                                denyWrites(chunk, 0);
                            });
                        }));
                assertEquals(3, executor.runTick(1));
                read(store, handle, 0);
                read(store, handle, 1);
                query.forEachChunk(chunk -> {
                    read(chunk, 0);
                    read(chunk, 1);
                    chunk.addScaledFloats(0, FLOAT_FIELD, 1, FLOAT_FIELD, 1);
                    assertEquals(110.0, chunk.sumFloats(0, FLOAT_FIELD));
                    chunk.addFloats(0, FLOAT_FIELD, -55);
                });
                var failure = new IllegalArgumentException("Injected failure");
                var failed = new SequentialSystemExecutor(store,
                        SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(
                                new SystemDescriptor(C, denied.access(), Set.of())))),
                        Map.of(C, (tick, current) -> { throw failure; }));
                assertSame(failure, assertThrows(IllegalArgumentException.class, () -> failed.runTick(2)));
                write(store, handle, 0);
                read(store, handle, 0);
                assertEquals(3, executor.runTick(3));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
