package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Owner-confined sequential baseline; system registration is bound once, outside the tick loop. */
public final class SequentialSystemExecutor {

    private final EcsStorage storage;
    private final List<BoundSystem> systems;

    private record BoundSystem(SystemAccess access, EcsSystem body) {}

    public SequentialSystemExecutor(EcsStorage storage, SystemExecutionPlan plan,
            Map<NamespacedId, EcsSystem> bindings) {
        this.storage = requireNonNull(storage);
        storage.validateSystemCatalog(requireNonNull(plan).catalog());
        var remaining = new HashMap<>(Map.copyOf(bindings));
        var ordered = new ArrayList<BoundSystem>();
        for (var wave : plan.waves()) {
            for (var descriptor : wave) {
                var system = remaining.remove(descriptor.id());
                if (system == null) {
                    throw new IllegalArgumentException("Missing system binding: " + descriptor.id());
                }
                ordered.add(new BoundSystem(descriptor.access(), system));
            }
        }
        if (!remaining.isEmpty()) {
            throw new IllegalArgumentException("Unexpected system bindings");
        }
        systems = List.copyOf(ordered);
    }

    /**
     * Executes a tick with an empty caller-owned command buffer. The buffer must
     * belong to this storage; its fixed capacity bounds the end-of-tick playback.
     * System bodies may capture the buffer to record commands. A failed system
     * discards recorded commands, but does not roll back component values.
     */
    public SystemTickReport runTickWithCommands(long tick, StructuralCommandBuffer commands) {
        storage.checkCommandFlush();
        requireNonNull(commands).validateEmptyFor(storage);
        int completed;
        try {
            completed = runTick(tick);
        } catch (RuntimeException | Error failure) {
            EcsStorage.rollbackCleanup(failure, commands::clear);
            throw failure;
        }
        // Playback is outside the frozen execution phase. If it unexpectedly
        // fails, the command buffer retains its unattempted suffix.
        return new SystemTickReport(completed, commands.flush(commands.capacity()));
    }

    /**
     * Executes one caller-numbered logical tick in wave/member order.
     * Failure propagates unchanged, stops the suffix and releases the phase barrier.
     * Prior writes are not rolled back; the caller decides how to recover.
     */
    public int runTick(long tick) {
        if (tick < 0) {
            throw new IllegalArgumentException("Negative simulation tick");
        }
        storage.beginSystemExecution();
        try {
            for (var system : systems) {
                storage.selectSystemAccess(system.access());
                system.body().run(tick, storage);
            }
            return systems.size();
        } finally {
            storage.endSystemExecution();
        }
    }
}
