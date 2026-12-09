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
    private static final int IDENTITY_VERSION = 1;
    private static final int STATE_VERSION = 2;
    private static final int UNPLACED = 0;
    private static final int PLACED = 1;

    public sealed interface RestoreFailure permits MemoryRejected, CitizenRejected, PositionRejected {}

    public record MemoryRejected(MemoryError cause) implements RestoreFailure {}

    public record CitizenRejected(CitizenPopulation.Failure cause) implements RestoreFailure {}

    public record PositionRejected(CitizenPosition.Failure cause) implements RestoreFailure {}

    private CitizenArchiveFile() {}

    /** A missing or corrupt file is an explicit I/O failure, never an empty population. */
    public static List<CitizenPopulation.Identity> load(Path path) throws IOException {
        return read(path, false).stream().map(CitizenPosition.State::identity).toList();
    }

    /** New reader accepts v1 as explicitly unplaced; legacy reader refuses v2. */
    public static List<CitizenPosition.State> loadStates(Path path) throws IOException {
        return read(path, true);
    }

    private static List<CitizenPosition.State> read(Path path, boolean acceptStates) throws IOException {
        try (var input = Files.newInputStream(requireNonNull(path))) {
            var checksum = new CRC32C();
            var data = new DataInputStream(new CheckedInputStream(input, checksum));
            if (data.readInt() != MAGIC) {
                throw new IOException("Unknown citizen archive magic");
            }
            int version = data.readInt();
            if (version != IDENTITY_VERSION && (!acceptStates || version != STATE_VERSION)) {
                throw new IOException("Unsupported citizen archive version");
            }
            int count = data.readInt();
            checkCount(count);
            var values = new ArrayList<CitizenPosition.State>(count);
            for (int index = 0; index < count; index++) {
                var identity = new CitizenPopulation.Identity(readUuid(data), readUuid(data));
                values.add(new CitizenPosition.State(identity,
                        version == STATE_VERSION ? readPosition(data) : none()));
            }
            if (new DataInputStream(input).readInt() != (int) checksum.getValue()) {
                throw new IOException("Citizen archive checksum mismatch");
            }
            if (input.read() != -1) {
                throw new IOException("Trailing citizen archive data");
            }
            validate(values);
            return List.copyOf(values);
        }
    }

    /** Validate detached metadata before creating a temporary file. */
    public static void save(Path path, List<CitizenPopulation.Identity> identities) throws IOException {
        requireNonNull(path);
        checkCount(requireNonNull(identities).size());
        write(path, identities.stream().map(identity -> new CitizenPosition.State(identity, none())).toList(),
                IDENTITY_VERSION);
    }

    /** Version 2 persists optional block coordinates without changing UUID identity. */
    public static void saveStates(Path path, List<CitizenPosition.State> states) throws IOException {
        requireNonNull(path);
        checkCount(requireNonNull(states).size());
        write(path, List.copyOf(states), STATE_VERSION);
    }

    private static void write(Path path, List<CitizenPosition.State> values, int version) throws IOException {
        validate(values);
        AtomicFile.replace(path, output -> {
            var checksum = new CRC32C();
            var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
            data.writeInt(MAGIC);
            data.writeInt(version);
            data.writeInt(values.size());
            for (var state : values) {
                writeUuid(data, state.identity().citizen());
                writeUuid(data, state.identity().settlement());
                if (version == STATE_VERSION) {
                    writePosition(data, state.position());
                }
            }
            new DataOutputStream(output).writeInt((int) checksum.getValue());
        });
    }

    /**
     * Stage in a new LRMS-owned ECS store. No partial population escapes; the
     * caller owns the successful store and may attach it only after validation.
     * Trusted lifecycle caller must validate partition/world provenance separately.
     */
    public static Result<EcsStorage, RestoreFailure> restore(List<CitizenPopulation.Identity> identities,
            SettlementRegistry settlements, MemoryBudget budget, MemoryBackend backend, int arenaBytes,
            int entityCapacity, ComponentTypeRegistry catalog) {
        requireNonNull(settlements);
        if (requireNonNull(identities).size() > CitizenPopulation.MAX_ADMISSION_ROWS) {
            return err(new CitizenRejected(CitizenPopulation.Admission.CAPACITY));
        }
        return restoreRecords(identities.stream().map(identity -> new CitizenPosition.State(identity, none())).toList(),
                settlements, budget, backend, arenaBytes, entityCapacity, catalog, false);
    }

    /** Restore v1/v2 metadata into a fresh store with the position schema registered. */
    public static Result<EcsStorage, RestoreFailure> restoreStates(List<CitizenPosition.State> states,
            SettlementRegistry settlements, MemoryBudget budget, MemoryBackend backend, int arenaBytes,
            int entityCapacity, ComponentTypeRegistry catalog) {
        requireNonNull(settlements);
        if (requireNonNull(states).size() > CitizenPopulation.MAX_ADMISSION_ROWS) {
            return err(new CitizenRejected(CitizenPopulation.Admission.CAPACITY));
        }
        return restoreRecords(List.copyOf(states), settlements, budget, backend, arenaBytes, entityCapacity, catalog, true);
    }

    private static Result<EcsStorage, RestoreFailure> restoreRecords(List<CitizenPosition.State> values,
            SettlementRegistry settlements, MemoryBudget budget, MemoryBackend backend, int arenaBytes,
            int entityCapacity, ComponentTypeRegistry catalog, boolean withPositions) {
        return EcsStorage.open(budget, backend, arenaBytes, entityCapacity, catalog)
                .<RestoreFailure>mapErr(MemoryRejected::new).andThen(store -> {
                    boolean retained = false;
                    try {
                        var population = new CitizenPopulation(store, catalog);
                        var positions = withPositions ? new CitizenPosition(store, catalog) : null;
                        for (var state : values) {
                            var identity = state.identity();
                            var admission = population.admit(settlements, identity.citizen(), identity.settlement());
                            if (admission instanceof Err(var failure)) {
                                return err(new CitizenRejected(failure));
                            }
                            if (state.position() instanceof Some<BlockPoint>(var point)) {
                                var home = settlements.find(identity.settlement()).toOptional().orElseThrow();
                                var placed = positions.place(settlements, admission.ok().toOptional().orElseThrow(),
                                        home.dimension(), point);
                                if (placed instanceof Err(var failure)) {
                                    return err(new PositionRejected(failure));
                                }
                            }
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

    private static Option<BlockPoint> readPosition(DataInputStream data) throws IOException {
        return switch (data.readUnsignedByte()) {
            case UNPLACED -> none();
            case PLACED -> some(new BlockPoint(data.readInt(), data.readInt(), data.readInt()));
            default -> throw new IOException("Invalid citizen position flag");
        };
    }

    private static void writePosition(DataOutputStream data, Option<BlockPoint> position) throws IOException {
        if (position instanceof Some<BlockPoint>(var point)) {
            data.writeByte(PLACED);
            data.writeInt(point.x());
            data.writeInt(point.y());
            data.writeInt(point.z());
        } else {
            data.writeByte(UNPLACED);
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
