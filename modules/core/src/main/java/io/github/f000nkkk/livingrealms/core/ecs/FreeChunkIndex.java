package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.Map;

import static java.util.Objects.requireNonNull;

/** Owner-confined cold chunk metadata; intrusive free lists avoid allocation on occupancy changes. */
final class FreeChunkIndex {

    static final int ABSENT = -1;

    private final Map<ArchetypeSignature, Group> groups = new HashMap<>();
    private final Map<Integer, Entry> entries = new HashMap<>();
    private long nextId;

    private static final class Group {
        private int head = ABSENT;
        private int members;
    }

    private static final class Entry {
        private final Group group;
        private final ArchetypeSignature signature;
        private int previous = ABSENT;
        private int next = ABSENT;
        private boolean available;

        private Entry(Group group, ArchetypeSignature signature) {
            this.group = group;
            this.signature = signature;
        }
    }

    int firstAvailable(ArchetypeSignature signature) {
        var group = groups.get(requireNonNull(signature));
        return group == null ? ABSENT : group.head;
    }

    /** Called once for each monotonically assigned chunk ID, before occupancy changes. */
    void register(ArchetypeSignature signature) {
        var group = groups.computeIfAbsent(requireNonNull(signature), ignored -> new Group());
        int id = Math.toIntExact(nextId);
        entries.put(id, new Entry(group, signature));
        nextId++;
        group.members++;
        markAvailable(id);
    }

    void remove(int id) {
        var entry = entries.get(id);
        markFull(id);
        entries.remove(id);
        if (--entry.group.members == 0) {
            groups.remove(entry.signature);
        }
    }

    void clear() {
        entries.clear();
        groups.clear();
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
