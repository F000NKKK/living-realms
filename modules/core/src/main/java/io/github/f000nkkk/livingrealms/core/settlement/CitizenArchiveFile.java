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
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One bounded partition of stable citizen metadata. Blocking I/O is lifecycle-only. */
public final class CitizenArchiveFile {

    private static final int MAGIC = 0x4c524354; // LRCT
    private static final int VERSION = 1;

    public sealed interface RestoreFailure permits MemoryRejected, CitizenRejected {}

    public record MemoryRejected(MemoryError cause) implements RestoreFailure {}

    public record CitizenRejected(CitizenPopulation.Failure cause) implements RestoreFailure {}

    private CitizenArchiveFile() {}

    /** A missing or corrupt file is an explicit I/O failure, never an empty population. */
    public static List<CitizenPopulation.Identity> load(Path path) throws IOException {
        try (var input = Files.newInputStream(requireNonNull(path))) {
            var checksum = new CRC32C();
            var data = new DataInputStream(new CheckedInputStream(input, checksum));
            if (data.readInt() != MAGIC) {
                throw new IOException("Unknown citizen archive magic");
            }
            if (data.readInt() != VERSION) {
                throw new IOException("Unsupported citizen archive version");
            }
            int count = data.readInt();
            checkCount(count);
            var values = new ArrayList<CitizenPopulation.Identity>(count);
            for (int index = 0; index < count; index++) {
                values.add(new CitizenPopulation.Identity(readUuid(data), readUuid(data)));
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
        var values = List.copyOf(identities);
        validate(values);
        AtomicFile.replace(path, output -> {
            var checksum = new CRC32C();
            var data = new DataOutputStream(new CheckedOutputStream(output, checksum));
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            data.writeInt(values.size());
            for (var identity : values) {
                writeUuid(data, identity.citizen());
                writeUuid(data, identity.settlement());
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
        var values = List.copyOf(identities);
        return EcsStorage.open(budget, backend, arenaBytes, entityCapacity, catalog)
                .<RestoreFailure>mapErr(MemoryRejected::new).andThen(store -> {
                    boolean retained = false;
                    try {
                        var population = new CitizenPopulation(store, catalog);
                        for (var identity : values) {
                            var admission = population.admit(settlements, identity.citizen(), identity.settlement());
                            if (admission instanceof Err(var failure)) {
                                return err(new CitizenRejected(failure));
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

    private static void validate(List<CitizenPopulation.Identity> values) throws IOException {
        var unique = new HashSet<UUID>();
        for (var identity : values) {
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

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writeUuid(DataOutputStream data, UUID value) throws IOException {
        data.writeLong(value.getMostSignificantBits());
        data.writeLong(value.getLeastSignificantBits());
    }
}
