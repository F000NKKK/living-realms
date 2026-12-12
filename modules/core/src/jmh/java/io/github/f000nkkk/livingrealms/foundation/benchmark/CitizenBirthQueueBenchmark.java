package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.UUID;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthEvent;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenBirthQueue;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.openjdk.jmh.annotations.*;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class CitizenBirthQueueBenchmark {
    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"10000", "100000"})
    public int events;

    private MemoryBudget budget;
    private MemoryScope scope;
    private CitizenBirthQueue queue;
    private UUID[] queries;
    private int cursor;

    @Setup
    public void setup() {
        int bytes = CitizenBirthQueue.memoryBytes(events);
        budget = new MemoryBudget(bytes);
        scope = new MemoryScope(budget, backend);
        queue = CitizenBirthQueue.allocate(scope.allocateArena(bytes).ok().toOptional().orElseThrow(),
                events).ok().toOptional().orElseThrow();
        var ids = new UUID[events];
        for (int i = 0; i < events; i++) {
            var event = CitizenBirthEvent.schedule(new UUID(1, 2), new UUID(10, i), new UUID(11, i), 0);
            queue.schedule(event).ok().toOptional().orElseThrow();
            ids[i] = event.id();
        }
        queries = new UUID[4096];
        var random = new Random(918273L);
        for (int i = 0; i < queries.length; i++) {
            queries[i] = (i & 1) == 0 ? ids[random.nextInt(events)] : new UUID(12, i);
            if (queue.containsId(queries[i]) != ((i & 1) == 0)) throw new IllegalStateException("Invalid fixture");
        }
    }

    @Benchmark
    public boolean mixedReservationLookup() {
        var id = queries[cursor];
        cursor = (cursor + 1) & (queries.length - 1);
        return queue.containsId(id);
    }

    @Benchmark
    public CitizenBirthQueue.Report retryOneDueEvent() {
        return queue.process(280, 1, event -> CitizenBirthQueue.Outcome.RETRY);
    }

    @TearDown
    public void close() {
        if (queue.process(280, events, event -> CitizenBirthQueue.Outcome.COMPLETED).completed() != events) {
            throw new IllegalStateException("Queue lost events");
        }
        scope.close();
        if (budget.reservedBytes() != 0) throw new IllegalStateException("Queue leaked memory");
    }
}
