package io.github.f000nkkk.livingrealms.core.ecs;

/** Owner-local count of admitted but not yet reaped jobs, shared across trackers. */
final class ParallelJobBudget {

    private final Thread owner = Thread.currentThread();
    private final int capacity;
    private int active;

    ParallelJobBudget(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Background capacity must be positive");
        }
        this.capacity = capacity;
    }

    int capacity() {
        checkOwner();
        return capacity;
    }

    int activeCount() {
        checkOwner();
        return active;
    }

    boolean tryAcquire() {
        checkOwner();
        if (active == capacity) {
            return false;
        }
        active++;
        return true;
    }

    void release(int count) {
        checkOwner();
        if (count < 0 || count > active) {
            throw new IllegalArgumentException("Invalid background release count");
        }
        active -= count;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }
}
