package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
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
    private final SimulationJobRuntime jobs;
    private final TreeMap<NamespacedId, Binding> bindings = new TreeMap<>();
    private NamespacedId cursor;
    private long nextTick;
    private boolean running;
    private boolean failed;
    private boolean stopped;

    public SimulationRuntime(PartitionRegistry registry) {
        this.registry = requireNonNull(registry);
        registry.size();
        jobs = new SimulationJobRuntime(registry);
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
        jobs.cancel(ref.name());
        return true;
    }

    private void prune() {
        bindings.values().removeIf(binding -> {
            if (registry.storage(binding.ref()).isSomeAnd(binding.store()::equals)) {
                return false;
            }
            jobs.cancel(binding.ref().name());
            return true;
        });
    }

    /**
     * Submit revision-bound, entity-qualified offers between ticks. Unattempted
     * offers remain caller-owned; the runtime never creates a retry backlog.
     * Each offer must refer to a currently bound attachment without pending work.
     */
    public List<PartitionWorkDistributor.Dispatch> schedule(List<SimulationJobOffer> offers, int attemptBudget) {
        checkIdle();
        prune();
        var copy = List.copyOf(offers);
        for (var offer : copy) {
            var binding = bindings.get(offer.partition().name());
            if (binding == null || !binding.ref().equals(offer.partition())) {
                throw new IllegalArgumentException("Partition is not bound");
            }
        }
        return jobs.schedule(copy, attemptBudget, ref -> bindings.get(ref.name()).store());
    }

    /** Pending result ownership, not the global tracker slot count. */
    public boolean hasPending(PartitionRef ref) {
        registry.size();
        return jobs.hasPending(requireNonNull(ref));
    }

    /** Stop future ticks/admission and discard proposals, even after a tick fault. */
    void stop() {
        registry.size();
        if (running) {
            throw new IllegalStateException("Simulation tick is running");
        }
        stopped = true;
        jobs.cancelAll();
        bindings.clear();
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
        return tick(partitionBudget, partitionBudget);
    }

    /** Result quota bounds terminal dispositions independently of partition execution. */
    public SimulationTickReport tick(int partitionBudget, int resultBudget) {
        checkIdle();
        if (partitionBudget < 0 || resultBudget < 0) {
            throw new IllegalArgumentException("Negative tick budget");
        }
        running = true;
        try {
            long tick = nextTick;
            nextTick = Math.incrementExact(nextTick);
            prune();
            var results = jobs.poll(resultBudget);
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
            return new SimulationTickReport(tick, eligible.size(), reaped, completed, results);
        } catch (RuntimeException | Error failure) {
            failed = true;
            jobs.cancelAll();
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
        if (stopped || failed) {
            throw new IllegalStateException("Simulation runtime is not accepting work");
        }
    }
}
