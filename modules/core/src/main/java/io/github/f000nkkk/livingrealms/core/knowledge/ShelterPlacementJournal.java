package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;

import static java.util.Objects.requireNonNull;

/** Blocking checkpoint codec, never an ordinary tick operation.
 * One exclusively owned path per transaction domain. */
public final class ShelterPlacementJournal {
    private static final int MAGIC = 0x4c52504a; // LRPJ
    private static final int VERSION = 1;
    public static final int MAX_BYTES = 4096;

    private ShelterPlacementJournal() {}

    /** Caller exclusively owns the path; unresolved intent must never be replaced. */
    public static void save(Path path, ShelterPlacementIntent intent) throws IOException {
        requireNonNull(path);
        requireNonNull(intent);
        // Unknown existence and dangling symbolic links are not an empty journal.
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved or inaccessible placement journal");
        }
        var buffer = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(buffer)) {
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            writeUuid(data, intent.order());
            writeUuid(data, intent.settlement());
            writeUuid(data, intent.worker());
            data.writeLong(intent.approval().value());
            data.writeInt(intent.cellIndex());
            data.writeUTF(intent.dimension().toString());
            writePoint(data, intent.target());
            data.writeUTF(intent.beforeBlock().toString());
            data.writeUTF(intent.desiredBlock().toString());
            writePoint(data, intent.source());
            data.writeInt(intent.slot());
            data.writeUTF(intent.item().toString());
            data.writeInt(intent.beforeCount());
            data.writeInt(intent.cost());
        }
        byte[] payload = buffer.toByteArray();
        AtomicFile.replace(path, output -> {
            output.write(payload);
            new DataOutputStream(output).writeInt(checksum(payload, payload.length));
        });
    }

    public static ShelterPlacementIntent load(Path path) throws IOException {
        requireNonNull(path);
        byte[] bytes;
        try (var input = Files.newInputStream(path)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES || bytes.length < 3 * Integer.BYTES) {
            throw new IOException("Invalid placement journal size");
        }
        int length = bytes.length - Integer.BYTES;
        try (var checksumInput = new DataInputStream(new ByteArrayInputStream(bytes, length, Integer.BYTES))) {
            if (checksumInput.readInt() != checksum(bytes, length)) throw new IOException("Placement journal checksum mismatch");
        }
        try (var data = new DataInputStream(new ByteArrayInputStream(bytes, 0, length))) {
            if (data.readInt() != MAGIC) throw new IOException("Invalid placement journal magic");
            if (data.readInt() != VERSION) throw new IOException("Unsupported placement journal version");
            var result = new ShelterPlacementIntent(readUuid(data), readUuid(data), readUuid(data),
                    new Revision(data.readLong()), data.readInt(), readId(data), readPoint(data),
                    readId(data), readId(data), readPoint(data), data.readInt(), readId(data),
                    data.readInt(), data.readInt());
            if (data.read() != -1) throw new IOException("Trailing placement journal bytes");
            return result;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid placement journal intent", invalid);
        }
    }

    /**
     * Remove only the expected, intact record after the host has established
     * that no effects occurred or that their checkpoint is durable.
     * Requires exclusive path ownership across read and deletion. This does
     * not synchronize the parent directory or prove crash-durable removal.
     * A missing, corrupt or different record is an error, never a successful
     * acknowledgement. Do not retry a failed deletion without reconciliation.
     */
    public static void remove(Path path, ShelterPlacementIntent expected) throws IOException {
        requireNonNull(path);
        requireNonNull(expected);
        if (!load(path).equals(expected)) {
            throw new IOException("Placement journal differs from acknowledged intent");
        }
        Files.delete(path);
    }

    private static int checksum(byte[] bytes, int length) {
        var crc = new CRC32C();
        crc.update(bytes, 0, length);
        return (int) crc.getValue();
    }

    private static void writeUuid(DataOutputStream data, UUID id) throws IOException {
        data.writeLong(id.getMostSignificantBits());
        data.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writePoint(DataOutputStream data, BlockPoint point) throws IOException {
        data.writeInt(point.x());
        data.writeInt(point.y());
        data.writeInt(point.z());
    }

    private static BlockPoint readPoint(DataInputStream data) throws IOException {
        return new BlockPoint(data.readInt(), data.readInt(), data.readInt());
    }

    private static NamespacedId readId(DataInputStream data) throws IOException {
        var id = NamespacedId.parse(data.readUTF());
        if (id.isErr()) throw new IOException("Invalid placement journal identity");
        return id.ok().toOptional().orElseThrow();
    }
}
