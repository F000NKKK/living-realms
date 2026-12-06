package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/**
 * Owner-local coordinator for a borrowed partition registry. Each call advances
 * one logical tick, reaps finished jobs and runs a bounded number of active
 * partition plans. No catch-up queue, future wait or wall-clock guarantee.
 */
public final class SimulationRuntime {

    private record Binding(PartitionRef ref, EcsStorage store,
            SequentialSystemExecutor executor, StructuralCommandBuffer commands) {}

    private final PartitionRegistry registry;
    private final TreeMap<NamespacedId, Binding> bindings = new TreeMap<>();
    private NamespacedId cursor;
    private long nextTick;
    private boolean running;
    private boolean failed;

    public SimulationRuntime(PartitionRegistry registry) {
        this.registry = requireNonNull(registry);
        registry.size();
    }

    /**
     * Binds an active attachment, not just its name or partition generation.
     * Command storage and registry remain caller-owned; neither is closed here.
     */
    public void bind(PartitionRef ref, SystemExecutionPlan plan,
            Map<NamespacedId, EcsSystem> systems, StructuralCommandBuffer commands) {
        checkIdle();
        prune();
        var store = registry.storage(ref).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Partition has no storage");
        });
        if (registry.state(ref).isSomeAnd(state -> state == PartitionState.DRAINING)) {
            throw new IllegalStateException("Cannot bind a draining partition");
        }
        if (bindings.containsKey(ref.name())) {
            throw new IllegalStateException("Partition already bound");
        }
        requireNonNull(commands).validateEmptyFor(store);
        var executor = new SequentialSystemExecutor(store, plan, systems);
        bindings.put(ref.name(), new Binding(ref, store, executor, commands));
    }

    /** Removes only the exact bound identity; stale names cannot remove replacements. */
    public boolean unbind(PartitionRef ref) {
        checkIdle();
        var binding = bindings.get(requireNonNull(ref).name());
        if (binding == null || !binding.ref().equals(ref)) {
            return false;
        }
        bindings.remove(ref.name());
        return true;
    }

    private void prune() {
        bindings.values().removeIf(binding ->
                !registry.storage(binding.ref()).isSomeAnd(binding.store()::equals));
    }

    public boolean isFailed() {
        registry.size();
        return failed;
    }

    /**
     * Skipped partitions do not accumulate pending ticks. Each selected plan
     * completes its systems and bounded command playback before the next plan.
     * A fault consumes the logical tick and permanently fails this coordinator;
     * committed writes and commands are not rolled back.
     *
     * Trusted callbacks must not mutate the registry/attachments during a tick.
     */
    public SimulationTickReport tick(int partitionBudget) {
        checkIdle();
        if (partitionBudget < 0) {
            throw new IllegalArgumentException("Negative partition budget");
        }
        running = true;
        try {
            long tick = nextTick;
            nextTick = Math.incrementExact(nextTick);
            prune();
            int reaped = registry.reapBackgroundJobs();
            var eligible = new ArrayList<Binding>(bindings.size());
            int start = 0;
            for (var binding : bindings.values()) {
                if (registry.state(binding.ref()).isSomeAnd(state -> state == PartitionState.ACTIVE)) {
                    eligible.add(binding);
                    if (cursor != null && binding.ref().name().compareTo(cursor) <= 0) {
                        start++;
                    }
                }
            }
            int count = Math.min(partitionBudget, eligible.size());
            var completed = new ArrayList<SimulationTickReport.PartitionTick>(count);
            for (int i = 0; i < count; i++) {
                var binding = eligible.get((int) (((long) start + i) % eligible.size()));
                var report = binding.executor().runTickWithCommands(tick, binding.commands());
                completed.add(new SimulationTickReport.PartitionTick(binding.ref(), report));
                cursor = binding.ref().name();
            }
            return new SimulationTickReport(tick, eligible.size(), reaped, completed);
        } catch (RuntimeException | Error failure) {
            failed = true;
            throw failure;
        } finally {
            running = false;
        }
    }

    private void checkIdle() {
        registry.size();
        if (running) {
            throw new IllegalStateException("Simulation tick is running");
        }
        if (failed) {
            throw new IllegalStateException("Simulation runtime has failed");
        }
    }
}
