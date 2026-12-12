package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** One zero-overwrite pending record, checked before any items may leave their source. Cold I/O only. */
public final class ShelterStorageTransferJournal {
    public static final int MAX_STACK_BYTES = 64 * 1024;
    private static final int MAX_ID_LENGTH = 512;
    private static final int MAX_RECORD_BYTES = MAX_STACK_BYTES + 4096;
    private static final int MAGIC = 0x4c525354; // LRST
    private static final int VERSION = 1;

    /** Chosen independently by the job owner, not inferred from a journal file or a directory scan. */
    public record Selection(UUID order, Revision approval, NamespacedId dimension, int ordinal,
            ShelterStorageRelocation.SlotMove move) {
        public Selection {
            requireNonNull(order);
            requireNonNull(approval);
            requireNonNull(dimension);
            requireNonNull(move);
            if (ordinal < 0 || ordinal >= 2 * StorageStockSnapshot.MAX_SLOTS) {
                throw new IllegalArgumentException("Invalid trusted storage step");
            }
        }
    }

    private ShelterStorageTransferJournal() {}

    /**
     * Seal exact item bytes and both slots without replacing an earlier intent.
     * Failure after opening may leave an incomplete or unconfirmed file.
     * Leave it intact for reconciliation; never grant permission to move on failure.
     */
    public static String publish(Path path, Selection selected, byte[] encodedStack, DirectorySync host) throws IOException {
        requireNonNull(host);
        if (encodedStack.length == 0 || encodedStack.length > MAX_STACK_BYTES) {
            throw new IOException("Storage stack exceeds journal profile");
        }
        byte[] header = header(selected);
        var target = path.toAbsolutePath();
        try (var file = FileChannel.open(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            write(file, ByteBuffer.wrap(header));
            write(file, ByteBuffer.allocate(Integer.BYTES).putInt(encodedStack.length).flip());
            write(file, ByteBuffer.wrap(encodedStack));
            file.force(true);
        }
        if (host.force(target.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Storage journal directory durability unavailable");
        }
        var digest = digest();
        digest.update(header);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(encodedStack.length).flip());
        digest.update(encodedStack);
        String identity = HexFormat.of().formatHex(digest.digest());
        load(target, selected, identity);
        return identity;
    }

    /** Read intact bytes for independently selected recovery; never retry or touch the world here. */
    public static byte[] load(Path path, Selection selected, String identity) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing storage transfer intent");
        byte[] bytes;
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(MAX_RECORD_BYTES + 1);
        }
        if (bytes.length > MAX_RECORD_BYTES || !HexFormat.of().formatHex(digest().digest(bytes)).equals(identity)) {
            throw new IOException("Storage transfer intent digest mismatch");
        }
        var expected = header(selected);
        try (var data = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (!Arrays.equals(expected, data.readNBytes(expected.length))) {
                throw new IOException("Storage transfer intent differs from the selected slots");
            }
            int size = data.readInt();
            if (size < 1 || size > MAX_STACK_BYTES || size != data.available()) {
                throw new IOException("Invalid storage transfer stack length");
            }
            return data.readNBytes(size);
        }
    }

    private static byte[] header(Selection selected) throws IOException {
        var move = selected.move();
        var output = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(output)) {
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            data.writeLong(selected.order().getMostSignificantBits());
            data.writeLong(selected.order().getLeastSignificantBits());
            data.writeLong(selected.approval().value());
            id(data, selected.dimension().toString());
            data.writeInt(selected.ordinal());
            site(data, move.source());
            data.writeInt(move.sourceSlot());
            site(data, move.target());
            data.writeInt(move.targetSlot());
            id(data, move.expected().item().toString());
            data.writeInt(move.expected().count());
            data.writeUTF(move.expected().componentsDigest());
        }
        return output.toByteArray();
    }

    private static void site(DataOutputStream data, ShelterStorageRelocation.Site site) throws IOException {
        id(data, site.kind().toString());
        point(data, site.footprint().min());
        point(data, site.footprint().max());
        data.writeInt(site.slots());
    }

    private static void point(DataOutputStream data, BlockPoint point) throws IOException {
        data.writeInt(point.x());
        data.writeInt(point.y());
        data.writeInt(point.z());
    }

    private static void id(DataOutputStream data, String id) throws IOException {
        if (id.length() > MAX_ID_LENGTH) throw new IOException("Storage transfer identifier too long");
        data.writeUTF(id);
    }

    private static void write(FileChannel file, ByteBuffer bytes) throws IOException {
        while (bytes.hasRemaining()) file.write(bytes);
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
