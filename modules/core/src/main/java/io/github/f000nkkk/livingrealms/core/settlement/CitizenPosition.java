package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Comparator;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentField;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.ecs.EntityRef;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-local logical block position; absence means a citizen has not been placed yet. */
public final class CitizenPosition {

    private static final int CHUNK_ROWS = 32;
    private static final int X = 0;
    private static final int Y = 1;
    private static final int Z = 2;
    private static final int REST_OFFSET = 3;
    public static final int REST_UNITS_PER_BLOCK = 1024;

    public static final ComponentSchema SCHEMA = new ComponentSchema(
            new NamespacedId("livingrealms", "citizen_position"), 2, List.of(
                    new ComponentField(new NamespacedId("livingrealms", "position_x"), ArenaColumnType.INT),
                    new ComponentField(new NamespacedId("livingrealms", "position_y"), ArenaColumnType.INT),
                    new ComponentField(new NamespacedId("livingrealms", "position_z"), ArenaColumnType.INT),
                    new ComponentField(new NamespacedId("livingrealms", "rest_offset"), ArenaColumnType.INT)));

    public record State(CitizenPopulation.Identity identity, Option<BlockPoint> position,
            Option<CitizenGenetics.Genome> genome, Option<CitizenLifeProfile> life,
            Option<CitizenLineage> lineage, int restOffset, Option<CitizenSkills> skills, Option<CitizenEducation> education) {
        public State(CitizenPopulation.Identity identity, Option<BlockPoint> position,
                Option<CitizenGenetics.Genome> genome, Option<CitizenLifeProfile> life,
                Option<CitizenLineage> lineage, int restOffset, Option<CitizenSkills> skills) {
            this(identity, position, genome, life, lineage, restOffset, skills, none());
        }
        public State(CitizenPopulation.Identity identity, Option<BlockPoint> position,
                Option<CitizenGenetics.Genome> genome, Option<CitizenLifeProfile> life,
                Option<CitizenLineage> lineage, int restOffset) {
            this(identity, position, genome, life, lineage, restOffset, none());
        }
        public State(CitizenPopulation.Identity identity, Option<BlockPoint> position,
                Option<CitizenGenetics.Genome> genome, Option<CitizenLifeProfile> life, Option<CitizenLineage> lineage) {
            this(identity, position, genome, life, lineage, 0);
        }
        public State(CitizenPopulation.Identity identity, Option<BlockPoint> position, Option<CitizenGenetics.Genome> genome, Option<CitizenLifeProfile> life) {
            this(identity, position, genome, life, none());
        }
        public State(CitizenPopulation.Identity identity, Option<BlockPoint> position, Option<CitizenGenetics.Genome> genome) {
            this(identity, position, genome, none());
        }
        public State(CitizenPopulation.Identity identity, Option<BlockPoint> position) {
            this(identity, position, none());
        }

        public State {
            requireNonNull(identity);
            requireNonNull(position);
            requireNonNull(genome);
            requireNonNull(life);
            requireNonNull(lineage);
            requireNonNull(skills);
            requireNonNull(education);
            checkRestOffset(restOffset);
            if (restOffset != 0 && position.isNone()) {
                throw new IllegalArgumentException("Unplaced citizen cannot have a rest offset");
            }
        }
        public Option<Rest> rest() {
            return position.map(point -> new Rest(point, restOffset));
        }
    }

    private static void checkRestOffset(int units) {
        if (units < 0 || units >= REST_UNITS_PER_BLOCK) {
            throw new IllegalArgumentException("Invalid citizen rest offset");
        }
    }

    public record Rest(BlockPoint point, int offset) {
        public Rest {
            requireNonNull(point);
            checkRestOffset(offset);
        }

        public CitizenFootSupport.Feet feet() {
            return new CitizenFootSupport.Feet(point.x() + 0.5,
                    point.y() + (double) offset / REST_UNITS_PER_BLOCK, point.z() + 0.5);
        }
    }

    public sealed interface Failure permits Admission, AllocationRejected {}

    public enum Admission implements Failure { NOT_CITIZEN, UNKNOWN_SETTLEMENT, WRONG_DIMENSION, OUTSIDE_TERRITORY }

    public record AllocationRejected(ScratchError cause) implements Failure {}

    private final EcsStorage storage;
    private final CitizenPopulation population;
    private final int component;
    private final Option<Integer> genomeComponent;
    private final Option<Integer> lifeComponent;
    private final Option<Integer> lineageComponent;
    private final Option<Integer> skillComponent;
    private final Option<Integer> educationComponent;

    public CitizenPosition(EcsStorage storage, ComponentTypeRegistry catalog) {
        this.storage = requireNonNull(storage);
        var type = requireNonNull(catalog).find(SCHEMA.id()).unwrapOrElse(() -> {
            throw new IllegalArgumentException("Citizen position schema is not registered");
        });
        if (!SCHEMA.equals(type.schema())) {
            throw new IllegalArgumentException("Incompatible citizen position schema");
        }
        component = type.ordinal();
        population = new CitizenPopulation(storage, catalog);
        genomeComponent = optionalComponent(catalog, CitizenGenomeStorage.SCHEMA);
        lifeComponent = optionalComponent(catalog, CitizenLifeStorage.SCHEMA);
        lineageComponent = optionalComponent(catalog, CitizenLineageStorage.SCHEMA);
        skillComponent = optionalComponent(catalog, CitizenSkillStorage.SCHEMA);
        educationComponent = optionalComponent(catalog, CitizenEducationStorage.SCHEMA);
    }

    private static Option<Integer> optionalComponent(ComponentTypeRegistry catalog, ComponentSchema schema) {
        return catalog.find(schema.id()).map(type -> {
            if (!schema.equals(type.schema())) {
                throw new IllegalArgumentException("Incompatible optional citizen schema: " + schema.id());
            }
            return type.ordinal();
        });
    }

    /**
     * Cold owner action: assign or update a logical block position in the citizen's
     * current settlement. Dimension is implicit in this first-slice component.
     * The caller must independently verify loaded terrain and physical safety
     * before spawning or moving a Minecraft entity.
     */
    public Result<BlockPoint, Failure> place(SettlementRegistry settlements, EntityRef reference,
            NamespacedId dimension, BlockPoint point) {
        return placeRest(settlements, reference, dimension, new Rest(point, 0)).map(Rest::point);
    }

    public Result<Rest, Failure> placeRest(SettlementRegistry settlements, EntityRef reference,
            NamespacedId dimension, Rest rest) {
        requireNonNull(settlements);
        requireNonNull(dimension);
        var point = requireNonNull(rest).point();
        if (!(population.identity(reference) instanceof Some<CitizenPopulation.Identity>(var identity))) {
            return err(Admission.NOT_CITIZEN);
        }
        if (!(settlements.find(identity.settlement()) instanceof Some<SettlementRegistry.Settlement>(var settlement))) {
            return err(Admission.UNKNOWN_SETTLEMENT);
        }
        if (!settlement.dimension().equals(dimension)) {
            return err(Admission.WRONG_DIMENSION);
        }
        if (!settlement.territory().contains(point)) {
            return err(Admission.OUTSIDE_TERRITORY);
        }
        long handle = reference.handle();
        // Live qualified handle checked above; owner-confined addComponent has no
        // intervening callbacks and selects an available target. Only MOVED or
        // UNCHANGED are possible on success; allocation refusal leaves the row intact.
        return storage.addComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new)
                .map(status -> {
                    storage.setInt(handle, component, X, point.x());
                    storage.setInt(handle, component, Y, point.y());
                    storage.setInt(handle, component, Z, point.z());
                    storage.setInt(handle, component, REST_OFFSET, rest.offset());
                    return rest;
                });
    }

    /** Remove only the position component; persistent identity and settlement membership survive. */
    public Result<Boolean, Failure> unplace(EntityRef reference) {
        if (population.identity(reference).isNone()) {
            return err(Admission.NOT_CITIZEN);
        }
        long handle = reference.handle();
        if (!storage.hasComponent(handle, component)) {
            return ok(false);
        }
        return storage.removeComponent(handle, component, CHUNK_ROWS)
                .<Failure>mapErr(AllocationRejected::new)
                .map(status -> true);
    }

    /**
     * Authoritative cell collision check, independent of partition locality.
     * Reads only primitive identity and position columns; no profile capture,
     * sorting, or population-sized temporary snapshot.
     */
    public boolean occupiedByOther(UUID settlement, BlockPoint point, UUID citizen) {
        requireNonNull(point);
        return population.anyOtherRow(settlement, citizen, (chunk, row) ->
                chunk.signature().contains(component)
                        && chunk.getInt(row, component, X) == point.x()
                        && chunk.getInt(row, component, Y) == point.y()
                        && chunk.getInt(row, component, Z) == point.z());
    }

    /** Minimal detached position payload, including residents without a physical rest. */
    public record Location(CitizenPopulation.Identity identity, Option<BlockPoint> position) {}

    /** Cold bounded location view; no genome, age, or lineage data is read. */
    public Result<List<Location>, CitizenPopulation.Admission> locations() {
        return population.snapshotRows(this::captureLocation,
                Comparator.comparing(location -> location.identity().citizen()));
    }

    /** Settlement-local placement view, including waiting residents; foreign rows are not detached. */
    public Result<List<Location>, CitizenPopulation.Admission> locations(UUID settlement) {
        return population.snapshotSettlementRows(settlement, (chunk, row) -> true,
                this::captureLocation, Comparator.comparing(location -> location.identity().citizen()));
    }

    private Location captureLocation(CitizenPopulation.Identity identity,
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        return new Location(identity, chunk.signature().contains(component)
                ? some(new BlockPoint(chunk.getInt(row, component, X),
                        chunk.getInt(row, component, Y), chunk.getInt(row, component, Z)))
                : none());
    }

    /** Detached logical placement totals, not the physical entity load state. */
    public record PlacementCounts(int placed, int waiting) {
        private PlacementCounts plus(PlacementCounts other) {
            return new PlacementCounts(placed + other.placed, waiting + other.waiting);
        }
    }

    /** Archetype membership determines placement; coordinates are not read. */
    public Result<Map<UUID, PlacementCounts>, CitizenPopulation.Admission> placementCounts() {
        return population.aggregateBySettlement(chunk -> chunk.signature().contains(component)
                ? new PlacementCounts(1, 0) : new PlacementCounts(0, 1), PlacementCounts::plus);
    }

    /** Detached demographic facts; the genome value and physical rest are not required for pairing. */
    public record DemographicRow(CitizenPopulation.Identity identity, boolean hasGenome,
            Option<CitizenLifeProfile> life, Option<CitizenLineage> lineage) {}

    /** Includes incomplete and unplaced residents for capacity and household accounting. */
    public Result<List<DemographicRow>, CitizenPopulation.Admission> demographicSnapshot() {
        return population.snapshotRows((identity, chunk, row) -> new DemographicRow(identity,
                genomeComponent.isSomeAnd(chunk.signature()::contains),
                snapshotLife(chunk, row), snapshotLineage(chunk, row)),
                Comparator.comparing(row -> row.identity().citizen()));
    }

    /** Single bounded query captures identities and optional positions together, sorted by UUID. */
    public Result<List<State>, CitizenPopulation.Admission> snapshot() {
        return population.snapshotRows(this::captureState, Comparator.comparing(state -> state.identity().citizen()));
    }

    /** Settlement-local positioned profiles; foreign and waiting rows never allocate payloads. */
    public Result<List<State>, CitizenPopulation.Admission> positionedSnapshot(UUID settlement) {
        return population.snapshotSettlementRows(settlement, (chunk, row) -> chunk.signature().contains(component),
                this::captureState, Comparator.comparing(state -> state.identity().citizen()));
    }

    /** Only identity and lineage are needed for a family view, including waiting residents. */
    public Result<List<State>, CitizenPopulation.Admission> familySnapshot(UUID settlement) {
        return population.snapshotSettlementRows(settlement, (chunk, row) -> true,
                (identity, chunk, row) -> new State(identity, none(), none(), none(), snapshotLineage(chunk, row)),
                Comparator.comparing(state -> state.identity().citizen()));
    }

    private State captureState(CitizenPopulation.Identity identity,
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        boolean placed = chunk.signature().contains(component);
        return new State(identity, placed
                ? some(new BlockPoint(chunk.getInt(row, component, X),
                        chunk.getInt(row, component, Y), chunk.getInt(row, component, Z)))
                : none(), snapshotGenome(chunk, row), snapshotLife(chunk, row), snapshotLineage(chunk, row),
                placed ? chunk.getInt(row, component, REST_OFFSET) : 0, snapshotSkills(chunk, row), snapshotEducation(chunk, row));
    }

    private Option<CitizenGenetics.Genome> snapshotGenome(
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        if (genomeComponent instanceof Some<Integer>(var ordinal) && chunk.signature().contains(ordinal)) {
            return some(new CitizenGenetics.Genome(chunk.getLong(row, ordinal, 0)));
        }
        return none();
    }

    private Option<CitizenLifeProfile> snapshotLife(
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        if (lifeComponent instanceof Some<Integer>(var ordinal) && chunk.signature().contains(ordinal)) {
            return some(new CitizenLifeProfile(CitizenLifeProfile.Sex.values()[chunk.getInt(row, ordinal, 0)],
                    chunk.getLong(row, ordinal, 1)));
        }
        return none();
    }

    private Option<CitizenLineage> snapshotLineage(
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        if (lineageComponent instanceof Some<Integer>(var ordinal) && chunk.signature().contains(ordinal)) {
            return some(CitizenLineageStorage.capture(chunk, row, ordinal));
        }
        return none();
    }

    private Option<CitizenEducation> snapshotEducation(
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        if (educationComponent instanceof Some<Integer>(var ordinal) && chunk.signature().contains(ordinal)) {
            return some(new CitizenEducation(chunk.getLong(row, ordinal, 0)));
        }
        return none();
    }

    private Option<CitizenSkills> snapshotSkills(
            io.github.f000nkkk.livingrealms.core.ecs.QueryChunk chunk, int row) {
        if (skillComponent instanceof Some<Integer>(var ordinal) && chunk.signature().contains(ordinal)) {
            return some(new CitizenSkills(chunk.getLong(row, ordinal, 0)));
        }
        return none();
    }

    /** Detached block position; never return zero-filled coordinates for an absent component. */
    public Option<BlockPoint> position(EntityRef reference) {
        return rest(reference).map(Rest::point);
    }

    public Option<Rest> rest(EntityRef reference) {
        if (population.identity(reference).isNone() || !storage.hasComponent(reference.handle(), component)) {
            return none();
        }
        long handle = reference.handle();
        return some(new Rest(new BlockPoint(storage.getInt(handle, component, X),
                storage.getInt(handle, component, Y), storage.getInt(handle, component, Z)),
                storage.getInt(handle, component, REST_OFFSET)));
    }
}
