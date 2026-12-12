package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumns;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnRequest;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Owner-confined indexed birth queue. Payloads, ring links and both UUID indexes occupy LRMS. */
public final class CitizenBirthQueue {
    public static final int MAX_PENDING = CitizenPopulation.MAX_ADMISSION_ROWS / 2;
    private static final int ID = 0;
    private static final int SETTLEMENT = 2;
    private static final int MOTHER = 4;
    private static final int FATHER = 6;
    private static final int CONCEIVED = 8;
    private static final int DUE = 9;
    private static final int NEXT = 10;
    private static final int WIDTH = 11;
    private static final int ABSENT = -1;
    private final LongColumn rows;
    private final CitizenIdentityIndex children;
    private final CitizenIdentityIndex mothers;
    private final int capacity;
    private int size;
    private int head = ABSENT;
    private int tail = ABSENT;
    private int cursor = ABSENT;
    private int previousCursor = ABSENT;
    private int free = ABSENT;
    private int nextUnused;
    private boolean processing;

    private CitizenBirthQueue(ArenaColumns columns, int capacity) {
        rows = columns.longs(0);
        children = new CitizenIdentityIndex(columns, 1);
        mothers = new CitizenIdentityIndex(columns, 4);
        this.capacity = capacity;
    }

    private static int indexSlots(int capacity) {
        int needed = Math.multiplyExact(capacity, 2);
        // Power of two, with the same <= 50% occupancy invariant as resident indices.
        return needed == 2 ? 2 : Math.multiplyExact(Integer.highestOneBit(needed - 1), 2);
    }

    public static int memoryBytes(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("Birth capacity must be positive");
        int payload = Math.multiplyExact(Math.multiplyExact(capacity, WIDTH), Long.BYTES);
        return Math.addExact(payload, Math.multiplyExact(2, CitizenIdentityIndex.memoryBytes(indexSlots(capacity))));
    }

    /** All seven columns are committed together, or none are allocated. */
    public static Result<CitizenBirthQueue, ScratchError> allocate(ArenaStorage arena, int capacity) {
        memoryBytes(capacity);
        int slots = indexSlots(capacity);
        var requests = new ArrayList<ArenaColumnRequest>(7);
        requests.add(new ArenaColumnRequest(ArenaColumnType.LONG, capacity * WIDTH));
        for (int i = 0; i < 6; i++) requests.add(new ArenaColumnRequest(ArenaColumnType.LONG, slots));
        return requireNonNull(arena).allocateBatch(requests).map(columns -> new CitizenBirthQueue(columns, capacity));
    }

    public enum Rejection { DUPLICATE_EVENT, MOTHER_BUSY, CAPACITY }
    public enum Outcome { COMPLETED, RETRY, CANCELLED }
    public record Report(int inspected, int completed, int cancelled, int remaining) {}

    public int size() {
        rows.get(0);
        return size;
    }

    /** Expected constant-time reserved identity lookup without detached event records. */
    public boolean containsId(UUID id) {
        return children.handle(requireNonNull(id)) != GenerationalSlots.NO_HANDLE;
    }

    public Result<CitizenBirthEvent, Rejection> schedule(CitizenBirthEvent event) {
        requireNonNull(event);
        if (processing) throw new IllegalStateException("Reentrant birth queue mutation");
        if (containsId(event.id())) return err(Rejection.DUPLICATE_EVENT);
        if (mothers.handle(event.mother()) != GenerationalSlots.NO_HANDLE) return err(Rejection.MOTHER_BUSY);
        if (size == capacity) return err(Rejection.CAPACITY);
        int slot;
        if (free == ABSENT) {
            slot = nextUnused++;
        } else {
            slot = free;
            free = next(slot);
        }
        write(slot, event);
        children.publish(event.id(), slot);
        mothers.publish(event.mother(), slot);
        if (size == 0) {
            head = tail = cursor = previousCursor = slot;
            link(slot, slot);
        } else {
            link(tail, slot);
            link(slot, head);
            tail = slot;
            if (cursor == head) previousCursor = slot;
        }
        size++;
        return ok(event);
    }

    /** Read only the next bounded inspection range; no event decoding or cursor mutation. */
    public boolean hasDueWithin(long day, int budget) {
        if (day < 0 || budget < 0) throw new IllegalArgumentException("Invalid simulation budget or day");
        int limit = Math.min(size(), budget);
        int slot = cursor;
        for (int i = 0; i < limit; i++) {
            if (rows.get(slot * WIDTH + DUE) <= day) return true;
            slot = next(slot);
        }
        return false;
    }

    /** At most budget inspections, including future events. Retry advances the cursor. */
    public Report process(long day, int budget, Function<CitizenBirthEvent, Outcome> handler) {
        requireNonNull(handler);
        if (day < 0 || budget < 0) throw new IllegalArgumentException("Invalid simulation budget or day");
        if (processing) throw new IllegalStateException("Reentrant birth queue processing");
        processing = true;
        try {
            return processOwned(day, budget, handler);
        } finally {
            processing = false;
        }
    }

    private Report processOwned(long day, int budget, Function<CitizenBirthEvent, Outcome> handler) {
        int inspected = 0;
        int completed = 0;
        int cancelled = 0;
        int limit = Math.min(size(), budget);
        while (inspected < limit) {
            inspected++;
            if (rows.get(cursor * WIDTH + DUE) > day) {
                previousCursor = cursor;
                cursor = next(cursor);
                continue;
            }
            var event = read(cursor);
            var outcome = requireNonNull(handler.apply(event));
            if (outcome == Outcome.RETRY) {
                previousCursor = cursor;
                cursor = next(cursor);
            } else {
                if (outcome == Outcome.COMPLETED) completed++;
                else cancelled++;
                removeCurrent(event);
            }
        }
        return new Report(inspected, completed, cancelled, size);
    }

    /** Count a single settlement directly in the LRMS ring without decoding events. */
    public int countFor(UUID settlement) {
        requireNonNull(settlement);
        int limit = size();
        int slot = cursor;
        int count = 0;
        for (int i = 0; i < limit; i++) {
            int base = slot * WIDTH + SETTLEMENT;
            if (rows.get(base) == settlement.getMostSignificantBits()
                    && rows.get(base + 1) == settlement.getLeastSignificantBits()) count++;
            slot = next(slot);
        }
        return count;
    }

    /** Aggregate only settlement UUIDs, not the four UUIDs and dates of each event. */
    public java.util.Map<UUID, Integer> countBySettlement() {
        var counts = new java.util.HashMap<UUID, Integer>();
        int limit = size();
        int slot = cursor;
        for (int i = 0; i < limit; i++) {
            counts.merge(uuid(slot * WIDTH, SETTLEMENT), 1, Integer::sum);
            slot = next(slot);
        }
        return java.util.Map.copyOf(counts);
    }

    /** Cold detached snapshot in inspection order; restoration preserves fairness. */
    public List<CitizenBirthEvent> snapshot() {
        var result = new ArrayList<CitizenBirthEvent>(size());
        int slot = cursor;
        for (int i = 0; i < size; i++) {
            result.add(read(slot));
            slot = next(slot);
        }
        return List.copyOf(result);
    }

    @FunctionalInterface
    interface EventVisitor {
        void accept(CitizenBirthEvent event) throws java.io.IOException;
    }

    /** Owner-confined read-only traversal in the same order as snapshot. */
    void visit(EventVisitor visitor) throws java.io.IOException {
        requireNonNull(visitor);
        int limit = size();
        if (processing) throw new IllegalStateException("Reentrant birth queue traversal");
        processing = true;
        try {
            int slot = cursor;
            for (int i = 0; i < limit; i++) {
                visitor.accept(read(slot));
                slot = next(slot);
            }
        } finally {
            processing = false;
        }
    }

    private int next(int slot) {
        return (int) rows.get(slot * WIDTH + NEXT);
    }

    private void link(int slot, int successor) {
        rows.set(slot * WIDTH + NEXT, successor);
    }

    /** Unlink only the inspected row; recycle its stable slot without shifting payloads. */
    private void removeCurrent(CitizenBirthEvent event) {
        int removed = cursor;
        if (!children.remove(event.id(), removed) || !mothers.remove(event.mother(), removed)) {
            throw new IllegalStateException("Birth queue index invariant violated");
        }
        if (size == 1) {
            head = tail = cursor = previousCursor = ABSENT;
        } else {
            int successor = next(removed);
            link(previousCursor, successor);
            if (removed == head) head = successor;
            if (removed == tail) tail = previousCursor;
            cursor = successor;
        }
        link(removed, free);
        free = removed;
        size--;
    }

    private UUID uuid(int base, int offset) {
        return new UUID(rows.get(base + offset), rows.get(base + offset + 1));
    }

    private void uuid(int base, int offset, UUID value) {
        rows.set(base + offset, value.getMostSignificantBits());
        rows.set(base + offset + 1, value.getLeastSignificantBits());
    }

    private CitizenBirthEvent read(int index) {
        int base = index * WIDTH;
        return new CitizenBirthEvent(uuid(base, ID), uuid(base, SETTLEMENT), uuid(base, MOTHER),
                uuid(base, FATHER), rows.get(base + CONCEIVED), rows.get(base + DUE));
    }

    private void write(int index, CitizenBirthEvent event) {
        int base = index * WIDTH;
        uuid(base, ID, event.id());
        uuid(base, SETTLEMENT, event.settlement());
        uuid(base, MOTHER, event.mother());
        uuid(base, FATHER, event.father());
        rows.set(base + CONCEIVED, event.conceivedDay());
        rows.set(base + DUE, event.dueDay());
    }
}
