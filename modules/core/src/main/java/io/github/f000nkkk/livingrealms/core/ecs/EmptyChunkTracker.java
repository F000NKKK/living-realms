package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded empty-chunk metadata; round-robin inspection avoids reserved-group head blocking. */
final class EmptyChunkTracker {

    record Candidate(int id, ArchetypeSignature signature, long sinceTick) {}

    private final Map<Integer, Candidate> candidates = new LinkedHashMap<>();
    private final Map<ArchetypeSignature, Integer> counts = new HashMap<>();

    void add(int id, ArchetypeSignature signature, long tick) {
        candidates.put(id, new Candidate(id, signature, tick));
        counts.merge(signature, 1, Integer::sum);
    }

    void remove(int id) {
        var candidate = candidates.remove(id);
        if (candidate == null) {
            return;
        }
        var signature = candidate.signature();
        int remaining = counts.get(signature) - 1;
        if (remaining == 0) {
            counts.remove(signature);
        } else {
            counts.put(signature, remaining);
        }
    }

    int size() {
        return candidates.size();
    }

    /** Caller inspects at most the initial size, so no candidate is revisited in a pass. */
    Candidate rotateFirst() {
        var iterator = candidates.entrySet().iterator();
        var candidate = iterator.next().getValue();
        iterator.remove();
        candidates.put(candidate.id(), candidate);
        return candidate;
    }

    int count(ArchetypeSignature signature) {
        return counts.getOrDefault(signature, 0);
    }

    void clear() {
        candidates.clear();
        counts.clear();
    }
}
