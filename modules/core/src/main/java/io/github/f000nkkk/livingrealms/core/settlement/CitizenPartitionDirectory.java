package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionMigrationError;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionState;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Trusted owner-local population coordinator over attached ECS partitions.
 * Every citizen admission and cross-store move must pass through this directory.
 * The caller owns index arenas and keeps them alive through detachment. Direct
 * mutation of citizen identity or membership through borrowed stores is forbidden.
 * No global per-citizen Java map. The optional caller-owned LRMS route index
 * resolves UUIDs to generation-qualified partition handles without scanning stores.
 * Migration changes storage placement only, not settlement membership or position.
 */
public final class CitizenPartitionDirectory {
    public sealed interface Failure permits Admission, PopulationRejected, AllocationRejected, MigrationRejected {}
    public enum Admission implements Failure {
        PARTITION_NOT_ATTACHED, ALREADY_ATTACHED, DUPLICATE, CAPACITY, GLOBAL_CAPACITY, GLOBAL_INDEX_DISABLED, UNKNOWN_CITIZEN, DRAINING, NOT_DRAINING
    }
    public record PopulationRejected(CitizenPopulation.Failure cause) implements Failure {}
    public record AllocationRejected(ScratchError cause) implements Failure {}
    public record MigrationRejected(PartitionMigrationError cause) implements Failure {}

    private record Binding(PartitionRef partition, EcsStorage store, CitizenPopulation population, CitizenIdentityIndex index) {}

    private final PartitionRegistry registry;
    private final Map<PartitionRef, Binding> bindings = new HashMap<>();
    private final Map<Long, PartitionRef> partitionsByHandle = new HashMap<>();
    private Option<CitizenIdentityIndex> routes;

    public CitizenPartitionDirectory(PartitionRegistry registry) {
        this(registry, none());
    }

    /** The supplied index is empty, exclusively owned by this directory and caller-budgeted. */
    public CitizenPartitionDirectory(PartitionRegistry registry, CitizenIdentityIndex routes) {
        this(registry, some(requireNonNull(routes)));
    }

    CitizenPartitionDirectory(PartitionRegistry registry, Option<CitizenIdentityIndex> routes) {
        this.registry = requireNonNull(registry);
        this.routes = requireNonNull(routes);
        if (routes.isSomeAnd(index -> index.size() != 0)) {
            throw new IllegalArgumentException("Global citizen route index must be empty");
        }
    }

    boolean routeCapacity(int count) {
        return !routes.isSomeAnd(index -> count > index.capacity() - index.size());
    }

    /**
     * Cold owner-local growth of an enabled global index. The caller supplies
     * an independently owned destination arena and keeps the previous arena
     * alive until success. Refusal leaves the active table and all routes intact.
     * Neither arena is closed here; the old table is retired after publication.
     */
    public Result<CitizenIdentityIndex, Failure> growGlobalRoutes(ArenaStorage arena, int slots) {
        registry.size();
        requireNonNull(arena);
        CitizenIdentityIndex.memoryBytes(slots);
        if (routes.isNone()) return err(Admission.GLOBAL_INDEX_DISABLED);
        var previous = routes.toOptional().orElseThrow();
        if (slots / 2 <= previous.capacity()) {
            throw new IllegalArgumentException("Global route growth requires greater capacity");
        }
        return previous.copyTo(arena, slots).<Failure>mapErr(AllocationRejected::new).map(expanded -> {
            routes = some(expanded);
            return expanded;
        });
    }

    private void publishRoute(UUID citizen, PartitionRef partition) {
        if (routes.isSome()) routes.toOptional().orElseThrow().publish(citizen, partition.handle());
    }

    /** Capture existing citizens before allocating or publishing an index. */
    public Result<Integer, Failure> attach(PartitionRef partition, ComponentTypeRegistry catalog,
            ArenaStorage arena, int slots) {
        requireNonNull(arena);
        CitizenIdentityIndex.memoryBytes(slots);
        var store = registry.storage(partition);
        if (store.isNone()) return err(Admission.PARTITION_NOT_ATTACHED);
        if (bindings.containsKey(partition)) return err(Admission.ALREADY_ATTACHED);
        var population = new CitizenPopulation(store.toOptional().orElseThrow(), catalog);
        return population.referenceIndex().<Failure>mapErr(PopulationRejected::new).andThen(rows -> {
            if (rows.size() > slots / 2) return err(Admission.CAPACITY);
            for (var id : rows.keySet()) {
                if (referenceFor(id).isSome()) return err(Admission.DUPLICATE);
            }
            if (!routeCapacity(rows.size())) return err(Admission.GLOBAL_CAPACITY);
            return CitizenIdentityIndex.allocate(arena, slots).<Failure>mapErr(AllocationRejected::new)
                    .map(index -> {
                        rows.forEach((id, ref) -> {
                            index.publish(id, ref.handle());
                            publishRoute(id, partition);
                        });
                        bindings.put(partition, new Binding(partition, store.toOptional().orElseThrow(), population, index));
                        partitionsByHandle.put(partition.handle(), partition);
                        return rows.size();
                    });
        });
    }

    private Binding binding(PartitionRef partition) {
        var current = registry.storage(partition);
        var binding = bindings.get(partition);
        if (binding == null || !current.isSomeAnd(store -> store == binding.store())) return null;
        return binding;
    }

    /** Explicitly detach only an empty citizen index before closing its arena or store. */
    public boolean detach(PartitionRef partition) {
        var binding = binding(partition);
        if (binding == null || binding.index().size() != 0) return false;
        bindings.remove(partition);
        partitionsByHandle.remove(partition.handle());
        return true;
    }

    public Option<EntityRef> referenceFor(UUID citizen) {
        requireNonNull(citizen);
        registry.size();
        if (routes.isSome()) {
            long partitionHandle = routes.toOptional().orElseThrow().handle(citizen);
            if (partitionHandle == GenerationalSlots.NO_HANDLE) return none();
            var partition = partitionsByHandle.get(partitionHandle);
            if (partition == null) throw new IllegalStateException("Stale global citizen partition route");
            var binding = binding(partition);
            if (binding == null) throw new IllegalStateException("Citizen partition detached outside directory");
            long handle = binding.index().handle(citizen);
            if (handle == GenerationalSlots.NO_HANDLE) throw new IllegalStateException("Missing local citizen route");
            return some(liveReference(binding, handle));
        }
        for (var entry : bindings.entrySet()) {
            var binding = binding(entry.getKey());
            if (binding == null) throw new IllegalStateException("Citizen partition detached outside directory");
            long handle = binding.index().handle(citizen);
            if (handle != GenerationalSlots.NO_HANDLE) {
                return some(liveReference(binding, handle));
            }
        }
        return none();
    }

    private static EntityRef liveReference(Binding binding, long handle) {
        return binding.store().referenceLocal(handle)
                .unwrapOrElse(() -> { throw new IllegalStateException("Stale citizen index binding"); });
    }

    public Result<EntityRef, Failure> admit(PartitionRef partition, SettlementRegistry settlements,
            UUID citizen, UUID settlement) {
        requireNonNull(settlements);
        requireNonNull(citizen);
        requireNonNull(settlement);
        var binding = binding(partition);
        if (binding == null) return err(Admission.PARTITION_NOT_ATTACHED);
        if (registry.state(partition).isSomeAnd(PartitionState.DRAINING::equals)) return err(Admission.DRAINING);
        if (binding.index().size() == binding.index().capacity()) return err(Admission.CAPACITY);
        if (referenceFor(citizen).isSome()) return err(Admission.DUPLICATE);
        if (!routeCapacity(1)) return err(Admission.GLOBAL_CAPACITY);
        return admitLocal(binding, settlements, citizen, settlement);
    }

    private Result<EntityRef, Failure> admitLocal(Binding binding, SettlementRegistry settlements,
            UUID citizen, UUID settlement) {
        return binding.population().admit(settlements, citizen, settlement)
                .<Failure>mapErr(PopulationRejected::new).map(ref -> {
                    binding.index().publish(citizen, ref.handle());
                    publishRoute(citizen, binding.partition());
                    return ref;
                });
    }

    /**
     * Deterministic owner-local admission. Prefer the least populated active
     * attached partition (registry name order breaks ties). Retry only resource
     * refusal, never an identity or settlement rejection. Each candidate is
     * attempted at most once; no new partition or unbounded retry is implicit.
     */
    public Result<EntityRef, Failure> admitBalanced(SettlementRegistry settlements,
            UUID citizen, UUID settlement) {
        requireNonNull(settlements);
        requireNonNull(citizen);
        requireNonNull(settlement);
        if (settlements.find(settlement).isNone()) {
            return err(new PopulationRejected(CitizenPopulation.Admission.UNKNOWN_SETTLEMENT));
        }
        if (referenceFor(citizen).isSome()) return err(Admission.DUPLICATE);
        if (!routeCapacity(1)) return err(Admission.GLOBAL_CAPACITY);
        var candidates = new ArrayList<PartitionRef>();
        for (var partition : registry.snapshot()) {
            var binding = binding(partition);
            if (binding == null) continue;
            if (!registry.state(partition).isSomeAnd(PartitionState.ACTIVE::equals)) continue;
            if (binding.index().size() == binding.index().capacity()) continue;
            candidates.add(partition);
        }
        // List.sort is stable: the registry snapshot already has name order.
        candidates.sort(Comparator.comparingInt(partition -> bindings.get(partition).index().size()));
        Result<EntityRef, Failure> last = err(Admission.CAPACITY);
        for (var partition : candidates) {
            var result = admitLocal(bindings.get(partition), settlements, citizen, settlement);
            if (!result.isErrAnd(CitizenPartitionDirectory::retryableAdmission)) return result;
            last = result;
        }
        return last;
    }

    static boolean resourceRefusal(Failure failure) {
        return failure == Admission.CAPACITY || retryableAdmission(failure);
    }

    private static boolean retryableAdmission(Failure failure) {
        if (failure instanceof PopulationRejected(var cause)) {
            return cause == CitizenPopulation.Admission.CAPACITY
                    || cause instanceof CitizenPopulation.AllocationRejected;
        }
        return false;
    }

    /** Exact-reference storage removal; no implicit gameplay death or lineage policy. */
    public boolean remove(UUID citizen, EntityRef expected) {
        requireNonNull(expected);
        var reference = referenceFor(citizen);
        if (!reference.isSomeAnd(expected::equals)) return false;
        var partition = registry.route(expected).toOptional().orElseThrow();
        var binding = bindings.get(partition);
        if (!binding.store().destroyLocal(expected.handle())) {
            throw new IllegalStateException("Indexed citizen disappeared before removal");
        }
        if (!binding.index().remove(citizen, expected.handle())) {
            throw new IllegalStateException("Citizen index removal invariant violated");
        }
        if (routes.isSomeAnd(index -> !index.remove(citizen, partition.handle()))) {
            throw new IllegalStateException("Global citizen route removal invariant violated");
        }
        return true;
    }

    /** Both qualified references are reported so callers can invalidate transient projections. */
    public record Move(UUID citizen, EntityRef previous, EntityRef current) {}
    public record BalanceReport(List<Move> moves, Option<Failure> refusal) {
        public BalanceReport {
            moves = List.copyOf(moves);
            requireNonNull(refusal);
        }
    }

    /**
     * Cold owner-local balancing of active stores by citizen count. A successful
     * move reduces the largest selected imbalance; never move when it is below
     * two. Stable partition names and UUID order break ties. Stop at the first
     * refusal so an exhausted destination cannot consume an unbounded retry loop.
     * Draining stores require a separate evacuation policy.
     */
    public BalanceReport rebalance(int limit, int chunkCapacity) {
        if (limit < 0 || chunkCapacity <= 0) throw new IllegalArgumentException("Invalid balance budget");
        registry.size();
        var moves = new ArrayList<Move>();
        while (moves.size() < limit) {
            PartitionRef source = null;
            PartitionRef target = null;
            int most = 0;
            int least = Integer.MAX_VALUE;
            for (var partition : registry.snapshot()) {
                var binding = binding(partition);
                if (binding == null || !registry.state(partition).isSomeAnd(PartitionState.ACTIVE::equals)) continue;
                int count = binding.index().size();
                if (count > most) {
                    source = partition;
                    most = count;
                }
                if (count < least && count < binding.index().capacity()
                        && count < CitizenPopulation.MAX_ADMISSION_ROWS) {
                    target = partition;
                    least = count;
                }
            }
            if (source == null || target == null || most - least < 2) break;
            var rows = bindings.get(source).population().snapshot();
            if (rows.isErr()) return new BalanceReport(moves, some(new PopulationRejected(
                    rows.err().toOptional().orElseThrow())));
            var citizen = rows.ok().toOptional().orElseThrow().getFirst().citizen();
            var old = referenceFor(citizen).toOptional().orElseThrow();
            var result = migrate(citizen, target, chunkCapacity);
            if (result.isErr()) return new BalanceReport(moves, result.err());
            moves.add(new Move(citizen, old, result.ok().toOptional().orElseThrow()));
        }
        return new BalanceReport(moves, none());
    }

    public record EvacuationReport(List<Move> moves, int remaining, Option<Failure> refusal) {
        public EvacuationReport {
            moves = List.copyOf(moves);
            requireNonNull(refusal);
        }
    }

    /**
     * Evacuate one explicitly draining partition without provisioning new stores.
     * Each citizen is considered in stable UUID order. At most limit citizens
     * are considered and each active target is attempted at most once per citizen.
     * Resource refusal tries another target; exhaustion stops the batch without
     * losing the source row. An incomplete report can be retried on a later tick.
     */
    public Result<EvacuationReport, Failure> evacuate(PartitionRef partition, int limit, int chunkCapacity) {
        if (limit < 0 || chunkCapacity <= 0) throw new IllegalArgumentException("Invalid evacuation budget");
        var source = binding(partition);
        if (source == null) return err(Admission.PARTITION_NOT_ATTACHED);
        if (!registry.state(partition).isSomeAnd(PartitionState.DRAINING::equals)) {
            return err(Admission.NOT_DRAINING);
        }
        var moves = new ArrayList<Move>();
        if (limit == 0 || source.index().size() == 0) {
            return ok(new EvacuationReport(moves, source.index().size(), none()));
        }
        var captured = source.population().snapshot();
        if (captured.isErr()) return err(new PopulationRejected(captured.err().toOptional().orElseThrow()));
        var rows = captured.ok().toOptional().orElseThrow();
        for (int i = 0; i < Math.min(limit, rows.size()); i++) {
            UUID citizen = rows.get(i).citizen();
            var old = referenceFor(citizen).toOptional().orElseThrow();
            var targets = new ArrayList<PartitionRef>();
            for (var candidate : registry.snapshot()) {
                var target = binding(candidate);
                if (target == null || !registry.state(candidate).isSomeAnd(PartitionState.ACTIVE::equals)) continue;
                if (target.index().size() >= Math.min(target.index().capacity(), CitizenPopulation.MAX_ADMISSION_ROWS)) continue;
                targets.add(candidate);
            }
            targets.sort(Comparator.comparingInt(candidate -> bindings.get(candidate).index().size()));
            Result<EntityRef, Failure> result = err(Admission.CAPACITY);
            for (var target : targets) {
                result = migrate(citizen, target, chunkCapacity);
                if (!result.isErrAnd(CitizenPartitionDirectory::retryableMigration)) break;
            }
            if (result.isErr()) {
                return ok(new EvacuationReport(moves, source.index().size(), result.err()));
            }
            moves.add(new Move(citizen, old, result.ok().toOptional().orElseThrow()));
        }
        return ok(new EvacuationReport(moves, source.index().size(), none()));
    }

    static boolean retryableMigration(Failure failure) {
        return failure == Admission.CAPACITY
                || failure instanceof MigrationRejected(var cause)
                && (cause == PartitionMigrationError.DESTINATION_FULL
                || cause == PartitionMigrationError.DESTINATION_ALLOCATION_REJECTED);
    }

    /** Owner-confined preflight, ECS transfer, then nonallocating index commit. */
    public Result<EntityRef, Failure> migrate(UUID citizen, PartitionRef destination, int chunkCapacity) {
        requireNonNull(citizen);
        if (chunkCapacity <= 0) throw new IllegalArgumentException("Chunk capacity must be positive");
        var target = binding(destination);
        if (target == null) return err(Admission.PARTITION_NOT_ATTACHED);
        var reference = referenceFor(citizen);
        if (reference.isNone()) return err(Admission.UNKNOWN_CITIZEN);
        var old = reference.toOptional().orElseThrow();
        var sourcePartition = registry.route(old).toOptional().orElseThrow();
        if (sourcePartition.equals(destination)) return err(new MigrationRejected(PartitionMigrationError.SAME_PARTITION));
        var source = bindings.get(sourcePartition);
        if (target.index().size() == target.index().capacity()
                || target.index().size() >= CitizenPopulation.MAX_ADMISSION_ROWS) return err(Admission.CAPACITY);
        return registry.migrate(old, destination, chunkCapacity).<Failure>mapErr(MigrationRejected::new)
                .map(moved -> {
                    target.index().publish(citizen, moved.handle());
                    if (!source.index().remove(citizen, old.handle())) {
                        throw new IllegalStateException("Citizen migration index invariant violated");
                    }
                    if (routes.isSomeAnd(index -> !index.replace(citizen, sourcePartition.handle(), destination.handle()))) {
                        throw new IllegalStateException("Global citizen route migration invariant violated");
                    }
                    return moved;
                });
    }
}
