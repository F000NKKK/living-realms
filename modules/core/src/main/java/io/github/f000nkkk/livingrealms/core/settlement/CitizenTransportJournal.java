package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.ByteArrayOutputStream;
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
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/** Cold I/O boundary for one exact, independently selected physical transfer intent. */
public final class CitizenTransportJournal {
    // Technical serialized-record bound, not a population or cargo quantity quota.
    public static final int MAX_EVIDENCE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_HEADER_BYTES = 4096;
    private static final int DIGEST_BYTES = 32;
    private static final String RECEIPT_SUFFIX = ".receipt";
    private static final int MAGIC = 0x4c52544a; // LRTJ
    private static final int VERSION = 1;

    public record Selection(CitizenTransportOrders.Order order, UUID worker,
            CitizenTransportOrders.Transfer transfer) {
        public Selection {
            requireNonNull(order);
            requireNonNull(worker);
            requireNonNull(transfer);
        }
    }

    private CitizenTransportJournal() {}

    /**
     * Never overwrite even a failed attempt. The caller must provide a trusted path
     * and retain the selection separately. No permission to mutate on any failure.
     */
    public static void seal(Path path, Selection selection, byte[] evidence, DirectorySync host) throws IOException {
        requireNonNull(host);
        if (evidence.length == 0 || evidence.length > MAX_EVIDENCE_BYTES)
            throw new IOException("Transport evidence exceeds record profile");
        byte[] prefix = header(selection, evidence.length);
        byte[] payload = evidence.clone();
        var digest = digest();
        digest.update(prefix);
        digest.update(payload);
        var target = path.toAbsolutePath();
        try (var file = FileChannel.open(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            write(file, ByteBuffer.wrap(prefix));
            write(file, ByteBuffer.wrap(payload));
            write(file, ByteBuffer.wrap(digest.digest()));
            file.force(true);
        }
        if (host.force(target.getParent()) != DirectorySync.Outcome.FORCED)
            throw new IOException("Transport journal directory durability unavailable");
        if (!Arrays.equals(payload, load(target, selection)))
            throw new IOException("Transport journal readback differs");
    }

    /**
     * Seal both the intent and its separately retained, selection-bound payload digest
     * before permitting publication. Neither record may be overwritten on retry.
     * Failure leaves any created records in place for conservative reconciliation.
     */
    static void sealForPublication(Path path, Selection selection, byte[] evidence, DirectorySync host)
            throws IOException {
        // The queue owns this detached payload; no native state is read here.
        seal(path, selection, evidence, host);
        seal(receiptPath(path), selection, digest().digest(evidence), host);
        if (!Arrays.equals(evidence, loadForReview(path, selection))) {
            throw new IOException("Transport publication evidence differs");
        }
    }

    /**
     * Read-only evidence requires both records and the independently supplied selection.
     * A valid pair cannot establish that a native effect actually happened.
     */
    static byte[] loadForReview(Path path, Selection selection) throws IOException {
        byte[] receipt = load(receiptPath(path), selection);
        if (receipt.length != DIGEST_BYTES) {
            throw new IOException("Invalid transport publication receipt");
        }
        byte[] evidence = load(path, selection);
        if (!MessageDigest.isEqual(receipt, digest().digest(evidence))) {
            throw new IOException("Transport publication receipt differs");
        }
        return evidence;
    }

    static Path receiptPath(Path path) {
        return path.resolveSibling(path.getFileName() + RECEIPT_SUFFIX);
    }

    /** Integrity and selection checks, not authorization inferred from disk. */
    public static byte[] load(Path path, Selection selection) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Missing transport journal");
        int maximum = MAX_HEADER_BYTES + MAX_EVIDENCE_BYTES + DIGEST_BYTES;
        byte[] bytes;
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(maximum + 1);
        }
        byte[] emptyHeader = header(selection, 0);
        int prefixSize = emptyHeader.length;
        if (bytes.length > maximum || bytes.length <= prefixSize + DIGEST_BYTES)
            throw new IOException("Invalid transport journal length");
        int length = ByteBuffer.wrap(bytes, prefixSize - Integer.BYTES, Integer.BYTES).getInt();
        if (length < 1 || length > MAX_EVIDENCE_BYTES || bytes.length != prefixSize + length + DIGEST_BYTES
                || !Arrays.equals(header(selection, length), Arrays.copyOf(bytes, prefixSize)))
            throw new IOException("Transport journal differs from selected operation");
        var digest = digest();
        digest.update(bytes, 0, prefixSize + length);
        if (!MessageDigest.isEqual(digest.digest(), Arrays.copyOfRange(bytes, prefixSize + length, bytes.length)))
            throw new IOException("Transport journal checksum mismatch");
        return Arrays.copyOfRange(bytes, prefixSize, prefixSize + length);
    }

    private static byte[] header(Selection selected, int length) throws IOException {
        var order = selected.order();
        var output = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(output)) {
            data.writeInt(MAGIC);
            data.writeInt(VERSION);
            uuid(data, order.id());
            uuid(data, order.kingdom());
            uuid(data, order.settlement());
            uuid(data, selected.worker());
            text(data, order.dimension().toString());
            point(data, order.source());
            point(data, order.destination());
            text(data, order.resource().toString());
            data.writeInt(order.units());
            text(data, order.priority().name());
            text(data, selected.transfer().name());
            data.writeInt(length);
        }
        if (output.size() > MAX_HEADER_BYTES) throw new IOException("Transport journal header too large");
        return output.toByteArray();
    }

    private static void uuid(DataOutputStream data, UUID id) throws IOException {
        data.writeLong(id.getMostSignificantBits());
        data.writeLong(id.getLeastSignificantBits());
    }

    private static void point(DataOutputStream data, BlockPoint p) throws IOException {
        data.writeInt(p.x());
        data.writeInt(p.y());
        data.writeInt(p.z());
    }

    private static void text(DataOutputStream data, String text) throws IOException {
        if (text.length() > 512) throw new IOException("Transport journal identifier too long");
        data.writeUTF(text);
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
