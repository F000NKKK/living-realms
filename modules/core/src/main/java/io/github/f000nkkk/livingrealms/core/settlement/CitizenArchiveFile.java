package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One bounded partition of stable citizen metadata. Blocking I/O is lifecycle-only. */
public final class CitizenArchiveFile {

    private static final int MAGIC = 0x4c524354; // LRCT
    private static final int VERSION = 9;
    private static final int SKILLS_VERSION = 8;
    private static final int PRE_SKILLS_VERSION = 7;
    private static final int UNPLACED = 0;
    private static final int PLACED = 1;

    public sealed interface RestoreFailure permits MemoryRejected, CitizenRejected, PositionRejected, GenomeRejected, LifeRejected, LineageRejected, SkillRejected, EducationRejected {}

    public record MemoryRejected(MemoryError cause) implements RestoreFailure {}

    public record CitizenRejected(CitizenPopulation.Failure cause) implements RestoreFailure {}

    public record PositionRejected(CitizenPosition.Failure cause) implements RestoreFailure {}

    public record GenomeRejected(CitizenGenomeStorage.Failure cause) implements RestoreFailure {}

    public record LifeRejected(CitizenLifeStorage.Failure cause) implements RestoreFailure {}

    public record LineageRejected(CitizenLineageStorage.Failure cause) implements RestoreFailure {}

    public record SkillRejected(CitizenSkillStorage.Failure cause) implements RestoreFailure {}
    public record EducationRejected(CitizenEducationStorage.Failure cause) implements RestoreFailure {}

    private CitizenArchiveFile() {}

    public record Snapshot(List<CitizenPosition.State> citizens, List<CitizenBirthEvent> births, long day) {
        public Snapshot {
            citizens = List.copyOf(citizens);
            births = List.copyOf(births);
        }
    }

    /** A missing or corrupt file is an explicit I/O failure, never an empty population. */
    public static List<CitizenPosition.State> load(Path path) throws IOException {
        return loadSnapshot(path).citizens();
    }

    public static Snapshot loadSnapshot(Path path) throws IOException {
        try (var input = Files.newInputStream(requireNonNull(path))) {
            return readSnapshot(input);
        }
    }

    /** Read one complete LRCT stream without taking ownership of it. */
    static Snapshot readSnapshot(java.io.InputStream input) throws IOException {
        var checksum = new CRC32C();
        var data = new DataInputStream(new CheckedInputStream(input, checksum));
        if (data.readInt() != MAGIC) {
            throw new IOException("Unknown citizen archive magic");
        }
        int version = data.readInt();
        if (version != VERSION && version != SKILLS_VERSION && version != PRE_SKILLS_VERSION) {
            throw new IOException("Unsupported citizen archive version");
        }
        int count = data.readInt();
        checkCount(count);
        var values = new ArrayList<CitizenPosition.State>(count);
        for (int index = 0; index < count; index++) {
            var identity = new CitizenPopulation.Identity(readUuid(data), readUuid(data));
            var position = readPosition(data);
            var genome = readGenome(data);
            values.add(new CitizenPosition.State(identity, position.map(CitizenPosition.Rest::point), genome,
                    readLife(data), readLineage(data), position.map(CitizenPosition.Rest::offset).unwrapOr(0),
                    version >= SKILLS_VERSION ? readSkills(data) : none(),
                    version == VERSION ? readEducation(data) : none()));
        }
        long day = data.readLong();
        int birthCount = data.readInt();
        checkCount(birthCount);
        var births = new ArrayList<CitizenBirthEvent>(birthCount);
        for (int i = 0; i < birthCount; i++) {
            try {
                births.add(new CitizenBirthEvent(readUuid(data), readUuid(data), readUuid(data),
                        readUuid(data), data.readLong(), data.readLong()));
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                throw new IOException("Invalid birth event", invalid);
            }
        }
        if (new DataInputStream(input).readInt() != (int) checksum.getValue()) {
            throw new IOException("Citizen archive checksum mismatch");
        }
        if (input.read() != -1) {
            throw new IOException("Trailing citizen archive data");
        }
        validate(values);
        var snapshot = new Snapshot(values, births, day);
        validateSnapshot(snapshot);
        return snapshot;
    }

    /** Validate detached metadata before creating a temporary file. */
    public static void save(Path path, List<CitizenPosition.State> states) throws IOException {
        saveSnapshot(path, new Snapshot(states, List.of(), 0));
    }

    public static void saveSnapshot(Path path, Snapshot snapshot) throws IOException {
        requireNonNull(path);
        validateSnapshot(snapshot);
        AtomicFile.replace(path, output -> writeSnapshot(output, snapshot));
    }

    /** Encode one LRCT record to a caller-owned stream. */
    static void writeSnapshot(java.io.OutputStream output, Snapshot snapshot) throws IOException {
        validateSnapshot(snapshot);
        var values = snapshot.citizens();
        var checksum = new CRC32C();
        var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
        data.writeInt(MAGIC);
        data.writeInt(VERSION);
        data.writeInt(values.size());
        for (var state : values) {
            writeUuid(data, state.identity().citizen());
            writeUuid(data, state.identity().settlement());
            writePosition(data, state);
            writeGenome(data, state.genome());
            writeLife(data, state.life());
            writeLineage(data, state.lineage());
            writeSkills(data, state.skills());
            writeEducation(data, state.education());
        }
        data.writeLong(snapshot.day());
        data.writeInt(snapshot.births().size());
        for (var event : snapshot.births()) {
            writeUuid(data, event.id());
            writeUuid(data, event.settlement());
            writeUuid(data, event.mother());
            writeUuid(data, event.father());
            data.writeLong(event.conceivedDay());
            data.writeLong(event.dueDay());
        }
        new DataOutputStream(output).writeInt((int) checksum.getValue());
    }

    /**
     * Stage in a new LRMS-owned ECS store. No partial population escapes; the
     * caller owns the successful store and may attach it only after validation.
     * Trusted lifecycle caller must validate partition/world provenance separately.
     */
    public static Result<EcsStorage, RestoreFailure> restore(List<CitizenPosition.State> states,
            SettlementRegistry settlements, MemoryBudget budget, MemoryBackend backend, int arenaBytes,
            int entityCapacity, ComponentTypeRegistry catalog) {
        requireNonNull(settlements);
        if (requireNonNull(states).size() > CitizenPopulation.MAX_ADMISSION_ROWS) {
            return err(new CitizenRejected(CitizenPopulation.Admission.CAPACITY));
        }
        var values = List.copyOf(states);
        return EcsStorage.open(budget, backend, arenaBytes, entityCapacity, catalog)
                .<RestoreFailure>mapErr(MemoryRejected::new).andThen(store -> {
                    boolean retained = false;
                    try {
                        var population = new CitizenPopulation(store, catalog);
                        var positions = new CitizenPosition(store, catalog);
                        for (var state : values) {
                            var identity = state.identity();
                            var admission = population.admit(settlements, identity.citizen(), identity.settlement());
                            if (admission instanceof Err(var failure)) {
                                return err(new CitizenRejected(failure));
                            }
                            var restored = restoreComponents(store, catalog, positions, settlements,
                                    admission.ok().toOptional().orElseThrow(), state);
                            if (restored instanceof Err(var failure)) return err(failure);
                        }
                        retained = true;
                        return ok(store);
                    } finally {
                        if (!retained) {
                            store.close();
                        }
                    }
                });
    }

    /** Initialize the saved optional components on an admitted citizen. The caller owns rollback. */
    static Result<Boolean, RestoreFailure> restoreComponents(EcsStorage store, ComponentTypeRegistry catalog, CitizenPosition positions,
            SettlementRegistry settlements, io.github.f000nkkk.livingrealms.core.ecs.EntityRef reference,
            CitizenPosition.State state) {
        var identity = state.identity();
        if (state.position() instanceof Some<BlockPoint>(var point)) {
            var home = settlements.find(identity.settlement()).toOptional().orElseThrow();
            var placed = positions.placeRest(settlements, reference,
                    home.dimension(), new CitizenPosition.Rest(point, state.restOffset()));
            if (placed instanceof Err(var failure)) {
                return err(new PositionRejected(failure));
            }
        }
        if (state.genome() instanceof Some<CitizenGenetics.Genome>(var genome)) {
            var initialized = new CitizenGenomeStorage(store, catalog)
                    .initialize(reference, genome);
            if (initialized instanceof Err(var failure)) {
                return err(new GenomeRejected(failure));
            }
        }
        if (state.life() instanceof Some<CitizenLifeProfile>(var life)) {
            var initialized = new CitizenLifeStorage(store, catalog)
                    .initialize(reference, life);
            if (initialized instanceof Err(var failure)) {
                return err(new LifeRejected(failure));
            }
        }
        if (state.lineage() instanceof Some<CitizenLineage>(var lineage)) {
            var initialized = new CitizenLineageStorage(store, catalog)
                    .initialize(reference, lineage);
            if (initialized instanceof Err(var failure)) {
                return err(new LineageRejected(failure));
            }
        }
        if (state.skills() instanceof Some<CitizenSkills>(var skills)) {
            var initialized = new CitizenSkillStorage(store, catalog).initialize(reference, skills);
            if (initialized instanceof Err(var failure)) return err(new SkillRejected(failure));
        }
        if (state.education() instanceof Some<CitizenEducation>(var evidence)) {
            var initialized = new CitizenEducationStorage(store, catalog).initialize(reference, evidence);
            if (initialized instanceof Err(var failure)) return err(new EducationRejected(failure));
        }
        return ok(true);
    }

    private static void validateSnapshot(Snapshot snapshot) throws IOException {
        checkCount(snapshot.citizens().size());
        validate(snapshot.citizens());
        validateBirths(snapshot.births());
        if (snapshot.births().size() > CitizenPopulation.MAX_ADMISSION_ROWS - snapshot.citizens().size()) {
            throw new IOException("Citizen capacity overcommitted by pending births");
        }
        if (snapshot.day() < 0) throw new IOException("Invalid demographic day");
        var byId = new java.util.HashMap<UUID, CitizenPosition.State>();
        for (var state : snapshot.citizens()) byId.put(state.identity().citizen(), state);
        for (var event : snapshot.births()) {
            var mother = byId.get(event.mother());
            var father = byId.get(event.father());
            if (mother == null || father == null || byId.containsKey(event.id())
                    || !event.settlement().equals(mother.identity().settlement())
                    || !event.settlement().equals(father.identity().settlement())
                    || event.conceivedDay() > snapshot.day()) {
                throw new IOException("Inconsistent pending birth");
            }
        }
    }

    private static void validateBirths(List<CitizenBirthEvent> events) throws IOException {
        if (events.size() > CitizenBirthQueue.MAX_PENDING) throw new IOException("Invalid birth event count");
        var ids = new HashSet<UUID>();
        var mothers = new HashSet<UUID>();
        for (var event : events) {
            if (!ids.add(event.id()) || !mothers.add(event.mother())) {
                throw new IOException("Duplicate birth event or mother");
            }
            if (!CitizenBirthEvent.schedule(event.settlement(), event.mother(), event.father(),
                    event.conceivedDay()).equals(event)) throw new IOException("Noncanonical birth identity");
        }
    }

    private static void validate(List<CitizenPosition.State> values) throws IOException {
        var unique = new HashSet<UUID>();
        for (var state : values) {
            var identity = state.identity();
            requireNonNull(identity.citizen());
            requireNonNull(identity.settlement());
            if (!unique.add(identity.citizen())) {
                throw new IOException("Duplicate citizen identity");
            }
        }
    }

    private static void checkCount(int count) throws IOException {
        if (count < 0 || count > CitizenPopulation.MAX_ADMISSION_ROWS) {
            throw new IOException("Invalid citizen archive record count");
        }
    }

    private static Option<CitizenPosition.Rest> readPosition(DataInputStream data) throws IOException {
        return switch (data.readUnsignedByte()) {
            case UNPLACED -> none();
            case PLACED -> {
                var point = new BlockPoint(data.readInt(), data.readInt(), data.readInt());
                int offset = data.readUnsignedShort();
                if (offset >= CitizenPosition.REST_UNITS_PER_BLOCK) throw new IOException("Invalid citizen rest offset");
                yield some(new CitizenPosition.Rest(point, offset));
            }
            default -> throw new IOException("Invalid citizen position flag");
        };
    }

    private static void writePosition(DataOutputStream data, CitizenPosition.State state) throws IOException {
        if (state.position() instanceof Some<BlockPoint>(var point)) {
            data.writeByte(PLACED);
            data.writeInt(point.x());
            data.writeInt(point.y());
            data.writeInt(point.z());
            data.writeShort(state.restOffset());
        } else {
            data.writeByte(UNPLACED);
        }
    }

    private static Option<CitizenGenetics.Genome> readGenome(DataInputStream data) throws IOException {
        return switch (data.readUnsignedByte()) {
            case 0 -> none();
            case 1 -> some(new CitizenGenetics.Genome(data.readLong()));
            default -> throw new IOException("Invalid citizen genome flag");
        };
    }

    private static void writeGenome(DataOutputStream data, Option<CitizenGenetics.Genome> genome) throws IOException {
        if (genome instanceof Some<CitizenGenetics.Genome>(var value)) {
            data.writeByte(1);
            data.writeLong(value.packed());
        } else {
            data.writeByte(0);
        }
    }

    private static Option<CitizenLifeProfile> readLife(DataInputStream data) throws IOException {
        return switch (data.readUnsignedByte()) {
            case 0 -> none();
            case 1 -> some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, data.readLong()));
            case 2 -> some(new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, data.readLong()));
            default -> throw new IOException("Invalid citizen life flag");
        };
    }

    private static void writeLife(DataOutputStream data, Option<CitizenLifeProfile> life) throws IOException {
        if (life instanceof Some<CitizenLifeProfile>(var value)) {
            data.writeByte(value.sex() == CitizenLifeProfile.Sex.FEMALE ? 1 : 2);
            data.writeLong(value.birthDay());
        } else {
            data.writeByte(0);
        }
    }

    private static Option<CitizenLineage> readLineage(DataInputStream data) throws IOException {
        int kind = data.readUnsignedByte();
        if (kind == 0) return none();
        if (kind == 1) return some(new CitizenLineage.Founder());
        if (kind == 2) {
            UUID mother = readUuid(data);
            UUID father = readUuid(data);
            if (mother.equals(father)) throw new IOException("Duplicate parent identity");
            return some(new CitizenLineage.Parents(mother, father));
        }
        throw new IOException("Invalid citizen lineage flag");
    }

    private static void writeLineage(DataOutputStream data, Option<CitizenLineage> lineage) throws IOException {
        if (lineage instanceof Some<CitizenLineage>(var value)) {
            if (value instanceof CitizenLineage.Parents(var mother, var father)) {
                data.writeByte(2);
                writeUuid(data, mother);
                writeUuid(data, father);
            } else {
                data.writeByte(1);
            }
        } else {
            data.writeByte(0);
        }
    }

    private static Option<CitizenEducation> readEducation(DataInputStream data) throws IOException {
        int flag = data.readUnsignedByte();
        if (flag == 0) return none();
        if (flag != 1) throw new IOException("Invalid citizen education flag");
        try {
            return some(new CitizenEducation(data.readLong()));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid citizen education payload", invalid);
        }
    }

    private static void writeEducation(DataOutputStream data, Option<CitizenEducation> evidence) throws IOException {
        if (evidence instanceof Some<CitizenEducation>(var value)) {
            data.writeByte(1);
            data.writeLong(value.packed());
        } else {
            data.writeByte(0);
        }
    }

    private static Option<CitizenSkills> readSkills(DataInputStream data) throws IOException {
        int flag = data.readUnsignedByte();
        if (flag == 0) return none();
        if (flag != 1) throw new IOException("Invalid citizen skills flag");
        try {
            return some(new CitizenSkills(data.readLong()));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid citizen skills payload", invalid);
        }
    }

    private static void writeSkills(DataOutputStream data, Option<CitizenSkills> skills) throws IOException {
        if (skills instanceof Some<CitizenSkills>(var value)) {
            data.writeByte(1);
            data.writeLong(value.packed());
        } else {
            data.writeByte(0);
        }
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writeUuid(DataOutputStream data, UUID value) throws IOException {
        data.writeLong(value.getMostSignificantBits());
        data.writeLong(value.getLeastSignificantBits());
    }
}
