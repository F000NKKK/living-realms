package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DynamicPartitionDistributionTest {

    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "reduce");
    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final NamespacedId D = new NamespacedId("livingrealms", "d");
    private static final int CAPACITY = 4;
    private static final int DIRECTORY_BYTES = 256;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int TIMEOUT_SECONDS = 10;
    private static final long SEED = 20261206L;

    private static PartitionRef open(PartitionRegistry registry, NamespacedId name,
            MemoryBudget memory, MemoryBackend backend, ComponentTypeRegistry catalog, SystemWorkerPool pool) {
        var ref = registry.register(name).unwrapOrElse(error -> { throw new AssertionError(error); });
        registry.openStorage(ref, memory, backend, STORE_BYTES, 1, catalog, STORE_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        registry.openBackground(ref, memory, backend, 1, pool, 2);
        return ref;
    }

    private static void remove(PartitionRegistry registry, PartitionRef ref) {
        assertTrue(registry.beginDrain(ref));
        assertTrue(registry.pollDrain(ref));
        assertTrue(registry.closeStorage(ref));
        assertTrue(registry.unregister(ref));
    }

    private static PartitionWorkDistributor.Offer offer(PartitionRef ref, long tick) {
        return new PartitionWorkDistributor.Offer(ref, new ParallelIntTask(
                new ParallelTaskKey(tick, SYSTEM, 0), Revision.INITIAL, (length, read) -> 0));
    }

    private static void awaitExit(ParallelSnapshotJob job) throws Exception {
        assertTrue(job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isNone());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        assertTrue(job.isQuiescent());
    }

    private static void round(PartitionRegistry registry, Random random, long tick,
            List<PartitionRef> expectedOrder, PartitionRef winner, PartitionRef stale) throws Exception {
        var offers = new ArrayList<>(expectedOrder.stream().map(ref -> offer(ref, tick)).toList());
        Collections.shuffle(offers, random);
        var results = registry.dispatchBackground(offers, CAPACITY);
        assertEquals(expectedOrder, results.stream().map(result -> result.offer().partition()).toList());
        assertEquals(1, registry.backgroundActiveCount());
        ParallelSnapshotJob accepted = null;
        for (var result : results) {
            var ref = result.offer().partition();
            if (ref.equals(winner)) {
                accepted = result.outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
            } else {
                assertEquals(err(ref.equals(stale) ? ParallelJobRejection.PARTITION_UNAVAILABLE
                        : ParallelJobRejection.GLOBAL_FULL), result.outcome());
            }
        }
        assertTrue(accepted != null);
        awaitExit(accepted);
        // Keep the completed job registered until the next dispatch reaps it.
        assertEquals(1, registry.backgroundActiveCount());
    }

    @Test
    void fullOfferSweepsRotateSuccessfulAdmissionAcrossChurnAndStaleReferences() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var random = new Random(SEED);
            var memory = new MemoryBudget(DIRECTORY_BYTES + CAPACITY * STORE_LIMIT);
            var pool = new SystemWorkerPool(1, CAPACITY);
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, CAPACITY, 1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                try {
                    var a = open(registry, A, memory, backend, catalog, pool);
                    var b = open(registry, B, memory, backend, catalog, pool);
                    var c = open(registry, C, memory, backend, catalog, pool);
                    round(registry, random, 0, List.of(a, b, c), a, null);
                    round(registry, random, 1, List.of(b, c, a), b, null);
                    assertEquals(1, registry.reapBackgroundJobs());
                    remove(registry, b);
                    var d = open(registry, D, memory, backend, catalog, pool);
                    // The removed cursor name B still defines the next lexical position.
                    round(registry, random, 2, List.of(c, d, a, b), c, b);
                    assertEquals(1, registry.reapBackgroundJobs());
                    var replacement = open(registry, B, memory, backend, catalog, pool);
                    assertNotEquals(b, replacement);
                    round(registry, random, 3, List.of(d, a, replacement, c), d, null);
                    round(registry, random, 4, List.of(a, replacement, c, d), a, null);
                    round(registry, random, 5, List.of(replacement, c, d, a), replacement, null);
                    round(registry, random, 6, List.of(c, d, a, replacement), c, null);
                    round(registry, random, 7, List.of(d, a, replacement, c), d, null);
                    // Invalid and empty batches do not consume the saved cursor.
                    assertEquals(List.of(), registry.dispatchBackground(List.of(), CAPACITY));
                    assertEquals(List.of(), registry.dispatchBackground(List.of(offer(c, 8)), 0));
                    round(registry, random, 8, List.of(a, replacement, c, d), a, null);
                    assertEquals(1, registry.reapBackgroundJobs());
                    remove(registry, a);
                    remove(registry, replacement);
                    remove(registry, c);
                    remove(registry, d);
                } finally {
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    for (var ref : registry.snapshot()) {
                        remove(registry, ref);
                    }
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES, memory.reservedBytes());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
