package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static java.util.Objects.requireNonNull;

/** Owner-confined cold chunk metadata; intrusive free lists avoid allocation on occupancy changes. */
final class FreeChunkIndex {

    static final int ABSENT = -1;

    private final Map<ArchetypeSignature, Group> groups = new HashMap<>();
    private final ArrayList<Entry> entries = new ArrayList<>();

    private static final class Group {
        private int head = ABSENT;
    }

    private static final class Entry {
        private final Group group;
        private int previous = ABSENT;
        private int next = ABSENT;
        private boolean available;

        private Entry(Group group) {
            this.group = group;
        }
    }

    int firstAvailable(ArchetypeSignature signature) {
        var group = groups.get(requireNonNull(signature));
        return group == null ? ABSENT : group.head;
    }

    /** Called once for each monotonically assigned chunk ID, before occupancy changes. */
    void register(ArchetypeSignature signature) {
        var group = groups.computeIfAbsent(requireNonNull(signature), ignored -> new Group());
        int id = entries.size();
        entries.add(new Entry(group));
        markAvailable(id);
    }

    void markAvailable(int id) {
        var entry = entries.get(id);
        if (entry.available) {
            return;
        }
        entry.previous = ABSENT;
        entry.next = entry.group.head;
        if (entry.next != ABSENT) {
            entries.get(entry.next).previous = id;
        }
        entry.group.head = id;
        entry.available = true;
    }

    void markFull(int id) {
        var entry = entries.get(id);
        if (!entry.available) {
            return;
        }
        if (entry.previous == ABSENT) {
            entry.group.head = entry.next;
        } else {
            entries.get(entry.previous).next = entry.next;
        }
        if (entry.next != ABSENT) {
            entries.get(entry.next).previous = entry.previous;
        }
        entry.previous = ABSENT;
        entry.next = ABSENT;
        entry.available = false;
    }
}
