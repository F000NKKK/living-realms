package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Owner-thread per-tick admission budget, including invalid or replayed requests. */
public final class RealmUiIngress {

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private final Set<UUID> admitted = new HashSet<>();

    public RealmUiIngress(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Invalid UI ingress capacity");
        }
        this.capacity = capacity;
    }

    /** At most one request per player per tick and a bounded global total. */
    public boolean admit(UUID player) {
        checkOwner();
        requireNonNull(player);
        return admitted.size() < capacity && admitted.add(player);
    }

    public void nextTick() {
        checkOwner();
        admitted.clear();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("UI ingress belongs to another thread");
        }
    }
}
