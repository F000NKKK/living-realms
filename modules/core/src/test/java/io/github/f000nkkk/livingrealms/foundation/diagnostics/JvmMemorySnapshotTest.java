package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class JvmMemorySnapshotTest {

    @Test
    void capturesJvmMemoryAndCollectorNamesWithoutAssumingExactGcTiming() {
        var sample = JvmMemorySnapshot.capture();
        assertTrue(sample.heap().getUsed() >= 0);
        assertTrue(sample.nonHeap().getUsed() >= 0);
        assertTrue(sample.heap().getCommitted() >= sample.heap().getUsed());
        assertTrue(sample.nonHeap().getCommitted() >= sample.nonHeap().getUsed());
        assertEquals(ManagementFactory.getGarbageCollectorMXBeans().stream().map(bean -> bean.getName()).toList(),
                sample.collectors().stream().map(JvmMemorySnapshot.Collector::name).toList());
        for (var collector : sample.collectors()) {
            assertTrue(collector.collectionCount() >= -1);
            assertTrue(collector.collectionTimeMillis() >= -1);
        }
        var entries = new ArrayList<>(List.of(new JvmMemorySnapshot.Collector("test", -1, -1)));
        var copy = new JvmMemorySnapshot(sample.heap(), sample.nonHeap(), entries);
        entries.clear();
        assertEquals(List.of(new JvmMemorySnapshot.Collector("test", -1, -1)), copy.collectors());
        assertThrows(UnsupportedOperationException.class, () -> copy.collectors().clear());
    }
}
