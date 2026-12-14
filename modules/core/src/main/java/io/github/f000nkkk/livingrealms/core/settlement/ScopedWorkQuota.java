package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static java.util.Objects.requireNonNull;

/** One instance per world and workload. Only admission bookkeeping executes under its monitor. */
public final class ScopedWorkQuota {
    public record Limits(int world, int kingdom, int settlement, int resident) {
        public Limits {
            if (world < 1 || kingdom < 1 || settlement < 1 || resident < 1)
                throw new IllegalArgumentException("Positive limits required");
        }
    }

    /** Caller authenticates current polity membership. */
    public record Scope(UUID kingdom, UUID settlement) {
        public Scope {
            requireNonNull(kingdom);
            requireNonNull(settlement);
        }
    }

    private final Limits limits;
    private int world;
    private final Map<UUID, Integer> kingdoms = new HashMap<>();
    private final Map<UUID, Integer> settlements = new HashMap<>();
    private final Map<UUID, Integer> residents = new HashMap<>();

    public ScopedWorkQuota(Limits limits) { this.limits = requireNonNull(limits); }

    public synchronized Optional<Lease> acquire(Scope scope) {
        requireNonNull(scope);
        if (world >= limits.world() || count(kingdoms, scope.kingdom()) >= limits.kingdom()
                || count(settlements, scope.settlement()) >= limits.settlement()) return Optional.empty();
        world++;
        increment(kingdoms, scope.kingdom());
        increment(settlements, scope.settlement());
        return Optional.of(new Lease(scope));
    }

    public synchronized int worldUsed() { return world; }
    public synchronized int kingdomUsed(UUID id) { return count(kingdoms, id); }
    public synchronized int settlementUsed(UUID id) { return count(settlements, id); }
    public synchronized int residentUsed(UUID id) { return count(residents, id); }

    private static int count(Map<UUID, Integer> values, UUID key) { return values.getOrDefault(key, 0); }
    private static void increment(Map<UUID, Integer> values, UUID key) { values.put(key, count(values, key) + 1); }
    private static void decrement(Map<UUID, Integer> values, UUID key) {
        int remaining = count(values, key) - 1;
        if (remaining == 0) values.remove(key);
        else values.put(key, remaining);
    }

    public final class Lease implements AutoCloseable {
        private final Scope scope;
        private UUID resident;
        private boolean closed;
        private Lease(Scope scope) { this.scope = scope; }

        public boolean bindResident(UUID candidate) {
            requireNonNull(candidate);
            synchronized (ScopedWorkQuota.this) {
                if (closed || resident != null || count(residents, candidate) >= limits.resident()) return false;
                resident = candidate;
                increment(residents, candidate);
                return true;
            }
        }

        public boolean unbindResident() {
            synchronized (ScopedWorkQuota.this) {
                if (resident == null) return false;
                decrement(residents, resident);
                resident = null;
                return true;
            }
        }

        @Override public void close() {
            synchronized (ScopedWorkQuota.this) {
                if (closed) return;
                unbindResident();
                decrement(settlements, scope.settlement());
                decrement(kingdoms, scope.kingdom());
                world--;
                closed = true;
            }
        }
    }
}
