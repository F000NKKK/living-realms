package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.LongColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One owner-confined partition. Persistent event payloads occupy LRMS columns. */
public final class CitizenBirthQueue {
    public static final int MAX_PENDING = CitizenPopulation.MAX_ADMISSION_ROWS / 2;
    private static final int ID = 0;
    private static final int SETTLEMENT = 2;
    private static final int MOTHER = 4;
    private static final int FATHER = 6;
    private static final int CONCEIVED = 8;
    private static final int DUE = 9;
    private static final int WIDTH = 10;
    private final LongColumn rows;
    private final int capacity;
    private int size;
    private int cursor;
    private boolean processing;

    private CitizenBirthQueue(LongColumn rows, int capacity) {
        this.rows = rows;
        this.capacity = capacity;
    }

    public static int memoryBytes(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("Birth capacity must be positive");
        return Math.multiplyExact(Math.multiplyExact(capacity, WIDTH), Long.BYTES);
    }

    public static Result<CitizenBirthQueue, ScratchError> allocate(ArenaStorage arena, int capacity) {
        return requireNonNull(arena).allocateLongColumn(memoryBytes(capacity) / Long.BYTES)
                .map(column -> new CitizenBirthQueue(column, capacity));
    }

    public enum Rejection { DUPLICATE_EVENT, MOTHER_BUSY, CAPACITY }
    public enum Outcome { COMPLETED, RETRY, CANCELLED }
    public record Report(int inspected, int completed, int cancelled, int remaining) {}

    public int size() {
        rows.get(0);
        return size;
    }

    /** Reserved identity lookup without allocating detached event records. */
    public boolean containsId(UUID id) {
        requireNonNull(id);
        for (int i = 0; i < size(); i++) {
            if (matches(i * WIDTH, ID, id)) return true;
        }
        return false;
    }

    private boolean matches(int base, int offset, UUID id) {
        return rows.get(base + offset) == id.getMostSignificantBits()
                && rows.get(base + offset + 1) == id.getLeastSignificantBits();
    }

    public Result<CitizenBirthEvent, Rejection> schedule(CitizenBirthEvent event) {
        requireNonNull(event);
        if (processing) throw new IllegalStateException("Reentrant birth queue mutation");
        for (int i = 0; i < size(); i++) {
            int base = i * WIDTH;
            if (matches(base, ID, event.id())) return err(Rejection.DUPLICATE_EVENT);
            if (matches(base, MOTHER, event.mother())) return err(Rejection.MOTHER_BUSY);
        }
        if (size == capacity) return err(Rejection.CAPACITY);
        write(size++, event);
        return ok(event);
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
            var event = read(cursor);
            inspected++;
            var outcome = event.isDue(day) ? requireNonNull(handler.apply(event)) : Outcome.RETRY;
            switch (outcome) {
                case RETRY -> cursor = (cursor + 1) % size;
                case COMPLETED, CANCELLED -> {
                    if (outcome == Outcome.COMPLETED) completed++;
                    else cancelled++;
                    remove(cursor);
                }
            }
        }
        return new Report(inspected, completed, cancelled, size);
    }

    /** Cold detached snapshot in inspection order; restoration preserves fairness. */
    public List<CitizenBirthEvent> snapshot() {
        var result = new ArrayList<CitizenBirthEvent>(size());
        for (int i = 0; i < size; i++) result.add(read((cursor + i) % size));
        return List.copyOf(result);
    }

    private void remove(int index) {
        for (int i = index; i < size - 1; i++) {
            for (int field = 0; field < WIDTH; field++) {
                rows.set(i * WIDTH + field, rows.get((i + 1) * WIDTH + field));
            }
        }
        size--;
        if (cursor >= size) cursor = 0;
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
