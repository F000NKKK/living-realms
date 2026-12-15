package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;

import static java.util.Objects.requireNonNull;

/** Owner-thread transient lesson reservations. No native world access or persistent queue.
 * Every live lesson is checked on every poll; admission bounds the validation work.
 */
public final class CitizenLessonSchedule<T> {
    /** Conservative accounting for retained payload, participant and settlement indexes. */
    public static final long RETAINED_BYTES = 1024;
    public record Lesson<T>(UUID settlement, UUID mentor, UUID learner, long finishes, T payload) {
        public Lesson {
            requireNonNull(settlement);
            requireNonNull(mentor);
            requireNonNull(learner);
            requireNonNull(payload);
            if (mentor.equals(learner) || finishes < 0) throw new IllegalArgumentException("Invalid lesson");
        }
    }

    private record Entry<T>(Lesson<T> lesson, MemoryReservation reservation) {}

    private final MemoryBudget budget;
    private final int capacity;
    private final int perSettlement;
    private final LinkedHashMap<UUID, Entry<T>> entries = new LinkedHashMap<>();
    private final HashMap<UUID, Integer> participants = new HashMap<>();
    private final HashMap<UUID, Integer> settlements = new HashMap<>();

    public CitizenLessonSchedule(MemoryBudget budget, int capacity, int perSettlement) {
        this.budget = requireNonNull(budget);
        if (capacity <= 0 || perSettlement <= 0 || perSettlement > capacity) {
            throw new IllegalArgumentException("Invalid lesson capacity");
        }
        this.capacity = capacity;
        this.perSettlement = perSettlement;
    }

    public int remaining() {
        return capacity - entries.size();
    }

    public boolean busy(UUID citizen) {
        return participants.containsKey(requireNonNull(citizen));
    }

    /** Capacity without memory availability, for a caller transferring an existing reservation. */
    public boolean hasCapacity(UUID settlement) {
        requireNonNull(settlement);
        return remaining() > 0 && settlements.getOrDefault(settlement, 0) < perSettlement;
    }

    public boolean hasRoom(UUID settlement) {
        return hasCapacity(settlement) && budget.availableBytes() >= RETAINED_BYTES;
    }

    /** Bounded detached snapshot in admission order, safe for cancellation while iterating. */
    public List<T> snapshot() {
        var result = new ArrayList<T>(entries.size());
        for (var entry : entries.values()) result.add(entry.lesson().payload());
        return List.copyOf(result);
    }

    /** Cancel exactly the expected payload for this learner, not a replacement reservation. */
    public boolean cancel(UUID learner, T expected) {
        requireNonNull(learner);
        requireNonNull(expected);
        var entry = entries.get(learner);
        if (entry == null || entry.lesson().payload() != expected) return false;
        entries.remove(learner);
        release(entry);
        return true;
    }

    /** Refusal leaves both participants free and allocates no retained entry. */
    public boolean admit(Lesson<T> lesson) {
        requireNonNull(lesson);
        if (busy(lesson.mentor()) || busy(lesson.learner())) return false;
        return retain(lesson);
    }

    /** Explicit shared mentor admission anchored to an already admitted class.
     * The host must additionally ensure the same subject, location and start tick.
     * Ordinary admission (including travel reservations) stays exclusive.
     */
    public boolean admitGroupMember(Lesson<T> lesson, UUID anchorLearner, T expectedAnchor, int maxLearners) {
        requireNonNull(lesson);
        requireNonNull(anchorLearner);
        requireNonNull(expectedAnchor);
        if (maxLearners < 2) throw new IllegalArgumentException("Invalid group capacity");
        var anchor = entries.get(anchorLearner);
        if (anchor == null || anchor.lesson().payload() != expectedAnchor || busy(lesson.learner())
                || !anchor.lesson().mentor().equals(lesson.mentor())
                || !anchor.lesson().settlement().equals(lesson.settlement())
                || anchor.lesson().finishes() != lesson.finishes()
                || participants.getOrDefault(lesson.mentor(), 0) >= maxLearners) return false;
        return retain(lesson);
    }

    private boolean retain(Lesson<T> lesson) {
        // Capacity and the actual atomic reservation are authoritative; hasRoom is a hint.
        if (!hasCapacity(lesson.settlement())) return false;
        var reserved = budget.reserve(RETAINED_BYTES);
        if (reserved.isErr()) return false;
        var memory = reserved.ok().toOptional().orElseThrow();
        entries.put(lesson.learner(), new Entry<>(lesson, memory));
        participants.merge(lesson.mentor(), 1, Integer::sum);
        participants.merge(lesson.learner(), 1, Integer::sum);
        settlements.merge(lesson.settlement(), 1, Integer::sum);
        return true;
    }

    /** The validity callback is read-only and must not re-enter this schedule.
     * Invalid entries never complete, even on the deadline. Completed payloads
     * are detached and their reservations released before callers award XP.
     */
    public List<T> poll(long now, Predicate<T> valid) {
        requireNonNull(valid);
        if (now < 0) throw new IllegalArgumentException("Negative lesson clock");
        var completed = new ArrayList<T>();
        var iterator = entries.values().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var lesson = entry.lesson();
            boolean current = valid.test(lesson.payload());
            if (current && now < lesson.finishes()) continue;
            iterator.remove();
            release(entry);
            if (current) completed.add(lesson.payload());
        }
        return List.copyOf(completed);
    }

    private void release(Entry<T> entry) {
        var lesson = entry.lesson();
        participants.compute(lesson.mentor(), (id, count) -> count == 1 ? null : count - 1);
        // A learner is exclusive in both ordinary and group admission.
        participants.remove(lesson.learner());
        settlements.compute(lesson.settlement(), (id, count) -> count == 1 ? null : count - 1);
        entry.reservation().close();
    }

    /** Drop all unfinished lessons, including during partial startup or shutdown. */
    public void clear() {
        for (var entry : entries.values()) release(entry);
        entries.clear();
    }
}
