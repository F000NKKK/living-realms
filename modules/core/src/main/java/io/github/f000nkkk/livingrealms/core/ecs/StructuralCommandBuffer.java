package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumns;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.ByteColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Owner-confined bounded FIFO; its primitive columns live in a caller-owned LRMS arena. */
public final class StructuralCommandBuffer {

    private static final byte DESTROY = 0;
    private static final byte ADD = 1;
    private static final byte REMOVE = 2;

    private final EcsStorage storage;
    private final LongColumn handles;
    private final IntColumn components;
    private final IntColumn chunkCapacities;
    private final ByteColumn operations;
    private int head;
    private int tail;
    private int size;

    private StructuralCommandBuffer(EcsStorage storage, ArenaColumns columns) {
        this.storage = storage;
        handles = columns.longs(0);
        components = columns.ints(1);
        chunkCapacities = columns.ints(2);
        operations = columns.bytes(3);
    }

    static Result<StructuralCommandBuffer, ScratchError> allocate(
            EcsStorage storage, ArenaStorage arena, int capacity) {
        return requireNonNull(arena).allocateBatch(List.of(
                new ArenaColumnRequest(ArenaColumnType.LONG, capacity),
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.INT, capacity),
                new ArenaColumnRequest(ArenaColumnType.BYTE, capacity)))
                .map(columns -> new StructuralCommandBuffer(storage, columns));
    }

    void validateEmptyFor(EcsStorage expected) {
        if (storage != expected) {
            throw new IllegalArgumentException("Foreign structural command buffer");
        }
        if (size() != 0) {
            throw new IllegalStateException("Tick requires an empty structural command buffer");
        }
    }

    public int capacity() {
        return handles.length();
    }

    public int size() {
        checkAccessible();
        return size;
    }

    /** Stale handles are accepted here and classified at playback. */
    public boolean tryDestroy(long handle) {
        return offer(DESTROY, handle, 0, 0);
    }

    public boolean tryAdd(long handle, int component, int chunkCapacity) {
        return offerComponent(ADD, handle, component, chunkCapacity);
    }

    public boolean tryRemove(long handle, int component, int chunkCapacity) {
        return offerComponent(REMOVE, handle, component, chunkCapacity);
    }

    private boolean offerComponent(byte operation, long handle, int component, int chunkCapacity) {
        checkAccessible();
        storage.validateCommandComponent(component);
        if (chunkCapacity <= 0) {
            throw new IllegalArgumentException("Chunk capacity must be positive");
        }
        return offer(operation, handle, component, chunkCapacity);
    }

    private boolean offer(byte operation, long handle, int component, int chunkCapacity) {
        checkAccessible();
        if (size == capacity()) {
            return false;
        }
        handles.set(tail, handle);
        components.set(tail, component);
        chunkCapacities.set(tail, chunkCapacity);
        operations.set(tail, operation);
        tail = advance(tail);
        size++;
        return true;
    }

    /**
     * Applies at most limit queued commands in enqueue order. Expected rejections
     * are consumed and counted. On an unexpected exception the attempted command
     * is consumed, the unattempted suffix remains queued, and the exception propagates.
     * Previously applied changes are not rolled back.
     */
    public StructuralCommandReport flush(int limit) {
        checkAccessible();
        storage.checkCommandFlush();
        if (limit < 0) {
            throw new IllegalArgumentException("Negative command limit");
        }
        int count = Math.min(limit, size);
        int changed = 0;
        int unchanged = 0;
        int stale = 0;
        int rejected = 0;
        for (int i = 0; i < count; i++) {
            int row = head;
            byte operation = operations.get(row);
            long handle = handles.get(row);
            int component = components.get(row);
            int chunkCapacity = chunkCapacities.get(row);
            head = advance(head);
            size--;
            if (operation == DESTROY) {
                if (storage.destroyLocal(handle)) {
                    changed++;
                } else {
                    stale++;
                }
                continue;
            }
            var result = operation == ADD
                    ? storage.addComponent(handle, component, chunkCapacity)
                    : storage.removeComponent(handle, component, chunkCapacity);
            // Both typed admission errors and a full destination are playback rejections.
            var status = result.unwrapOr(RelocationStatus.TARGET_FULL);
            if (status == RelocationStatus.MOVED) {
                changed++;
            } else if (status == RelocationStatus.UNCHANGED) {
                unchanged++;
            } else if (status == RelocationStatus.ENTITY_NOT_FOUND) {
                stale++;
            } else {
                rejected++;
            }
        }
        return new StructuralCommandReport(changed, unchanged, stale, rejected);
    }

    /** Discards queued work without touching any entity or releasing the arena. */
    public void clear() {
        checkAccessible();
        head = 0;
        tail = 0;
        size = 0;
    }

    private int advance(int index) {
        int next = index + 1;
        return next == capacity() ? 0 : next;
    }

    private void checkAccessible() {
        handles.get(0);
        storage.size();
    }
}
