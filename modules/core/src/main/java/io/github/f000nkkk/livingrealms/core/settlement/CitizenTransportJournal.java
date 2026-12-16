package io.github.f000nkkk.livingrealms.core.settlement;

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
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/** Cold I/O boundary for one exact, independently selected physical transfer intent. */
public final class CitizenTransportJournal {
    // Technical serialized-record bound, not a population or cargo quantity quota.
    public static final int MAX_EVIDENCE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_HEADER_BYTES = 4096;
    private static final int DIGEST_BYTES = 32;
    static final String RECEIPT_SUFFIX = ".receipt";
    static final String ADMISSION_SUFFIX = ".admission";
    static final String COMPLETION_SUFFIX = ".completion";
    private static final int COMPLETION_VERSION = 1;
    private static final int COMPLETION_BYTES = 2 * Integer.BYTES + DIGEST_BYTES;
    private static final byte ADMISSION_MARKER = 1;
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
        if (!Arrays.equals(payload, load(target, selection, payload.length)))
            throw new IOException("Transport journal readback differs");
    }

    /**
     * Seal the admission, intent and separately retained selection-bound payload digest
     * before permitting publication. No record may be overwritten on retry.
     * Failure leaves any created records in place for conservative reconciliation.
     */
    static void sealForPublication(Path path, Selection selection, byte[] evidence, DirectorySync host)
            throws IOException {
        // The queue owns this detached payload; no native state is read here.
        if (evidence.length == 0 || evidence.length > MAX_EVIDENCE_BYTES) {
            throw new IOException("Transport evidence exceeds record profile");
        }
        // The host owns the complete record family exclusively. Do not manufacture
        // a new admission for an orphaned intent, receipt or completion: cold
        // recovery could otherwise associate old custody with the new worker.
        if (present(admissionPath(path)) || present(path) || present(receiptPath(path))
                || present(completionPath(path))) {
            throw new IOException("Transport publication record family already exists");
        }
        // Persist the selected order independently before creating any physical intent.
        seal(admissionPath(path), selection, new byte[]{ADMISSION_MARKER}, host);
        seal(path, selection, evidence, host);
        seal(receiptPath(path), selection, digest().digest(evidence), host);
        if (!Arrays.equals(evidence, loadForReview(path, selection, evidence.length))) {
            throw new IOException("Transport publication evidence differs");
        }
    }

    /**
     * Read-only evidence requires all three records and the independently supplied selection.
     * Valid records cannot establish that a native effect actually happened.
     */
    public static byte[] loadForReview(Path path, Selection selection) throws IOException {
        return loadForReview(path, selection, MAX_EVIDENCE_BYTES);
    }

    private static byte[] loadForReview(Path path, Selection selection, int maximumEvidence) throws IOException {
        byte[] admission = load(admissionPath(path), selection, 1);
        if (admission[0] != ADMISSION_MARKER) {
            throw new IOException("Invalid transport admission");
        }
        byte[] receipt = load(receiptPath(path), selection, DIGEST_BYTES);
        if (receipt.length != DIGEST_BYTES) {
            throw new IOException("Invalid transport publication receipt");
        }
        byte[] evidence = load(path, selection, maximumEvidence);
        if (!MessageDigest.isEqual(receipt, digest().digest(evidence))) {
            throw new IOException("Transport publication receipt differs");
        }
        return evidence;
    }

    /**
     * A cold completion candidate, not retirement authority. Only the trusted host
     * may seal it after authenticating the three physical persistence observations
     * under native write exclusion. No record can be overwritten or removed here.
     */
    public record Completion(Selection selected, int dataVersion, String evidenceIdentity) {}

    public static Completion sealCompletion(Path intent, Selection selected, int dataVersion,
            String expectedIdentity, DirectorySync host) throws IOException {
        requireNonNull(host);
        byte[] expected = completionPayload(intent, selected, dataVersion, expectedIdentity);
        var target = completionPath(intent).toAbsolutePath();
        try {
            seal(target, selected, expected, host);
        } catch (java.nio.file.FileAlreadyExistsException exists) {
            // An earlier attempt may have completed its write but failed its directory force.
            // Retry only the durability barrier, and only for the exact existing record.
            if (!Arrays.equals(expected, load(target, selected, COMPLETION_BYTES))) {
                throw new IOException("Conflicting transport completion", exists);
            }
            try (var file = FileChannel.open(target, StandardOpenOption.READ, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS)) {
                file.force(true);
            }
            if (host.force(target.getParent()) != DirectorySync.Outcome.FORCED) {
                throw new IOException("Transport completion directory durability unavailable");
            }
        }
        var result = inspectCompletion(intent, selected, dataVersion);
        if (!expectedIdentity.equals(result.evidenceIdentity())) {
            throw new IOException("Transport completion identity changed");
        }
        return result;
    }

    /** Read-only validation against the complete original deposit journal and expected native version. */
    public static Completion inspectCompletion(Path intent, Selection selected, int dataVersion) throws IOException {
        byte[] payload = load(completionPath(intent), selected, COMPLETION_BYTES);
        String identity = evidenceIdentity(loadForReview(intent, selected));
        if (!Arrays.equals(payload, completionPayload(selected, dataVersion, identity))) {
            throw new IOException("Transport completion differs from selected deposit");
        }
        return new Completion(selected, dataVersion, identity);
    }

    private static byte[] completionPayload(Path intent, Selection selected, int dataVersion,
            String identity) throws IOException {
        if (!evidenceIdentity(loadForReview(intent, selected)).equals(identity)) {
            throw new IOException("Transport completion journal identity differs");
        }
        return completionPayload(selected, dataVersion, identity);
    }

    private static byte[] completionPayload(Selection selected, int dataVersion, String identity) throws IOException {
        if (selected.transfer() != CitizenTransportOrders.Transfer.DEPOSIT || dataVersion <= 0) {
            throw new IOException("Invalid transport completion selection");
        }
        return ByteBuffer.allocate(COMPLETION_BYTES).putInt(COMPLETION_VERSION).putInt(dataVersion)
                .put(java.util.HexFormat.of().parseHex(identity)).array();
    }

    /** Successful cold cleanup, not constructible by a caller. */
    public static final class CleanupReceipt {
        private final Path worldRoot;
        private final CitizenTransportOrders.SavedOrder released;

        private CleanupReceipt(Path worldRoot, CitizenTransportOrders.SavedOrder released) {
            this.worldRoot = worldRoot;
            this.released = released;
        }

        public Path worldRoot() { return worldRoot; }
        public CitizenTransportOrders.SavedOrder released() { return released; }
    }

    /**
     * Trusted host boundary: the exact RELEASE_CONFIRMED row must already be
     * durably saved, live custody revalidated and competing native writes excluded.
     * Keep the row until this cleanup returns successfully. Validate every
     * remaining record before deletion; never remove a foreign or damaged file.
     * Delete admissions last, with directory barriers before and between deletions,
     * so a cold scan can always reconstruct any remaining direction.
     */
    public static CleanupReceipt cleanReleased(Path worldRoot, CitizenTransportOrders.SavedOrder released,
            DirectorySync host) throws IOException {
        requireNonNull(host);
        if (released.phase() != CitizenTransportOrders.Phase.RELEASE_CONFIRMED) {
            throw new IOException("Transport cleanup requires persisted release confirmation");
        }
        var root = worldRoot.toAbsolutePath().normalize();
        var paths = new java.util.ArrayList<Path>(7);
        for (var transfer : CitizenTransportOrders.Transfer.values()) {
            var selected = new Selection(released.order(), released.worker(), transfer);
            var intent = CitizenTransportSealing.intentPath(root, selected);
            var admission = admissionPath(intent);
            var receipt = receiptPath(intent);
            var completion = completionPath(intent);
            boolean hasAdmission = present(admission);
            boolean hasIntent = present(intent);
            boolean hasReceipt = present(receipt);
            boolean hasCompletion = present(completion);
            if ((hasIntent || hasReceipt || hasCompletion) && !hasAdmission
                    || hasCompletion && transfer != CitizenTransportOrders.Transfer.DEPOSIT) {
                throw new IOException("Invalid residual transport records");
            }
            if (hasAdmission) {
                if (!inspectAdmission(intent, released.order().id(), transfer).equals(selected)) {
                    throw new IOException("Foreign transport cleanup admission");
                }
            }
            byte[] evidence = hasIntent ? load(intent, selected) : null;
            byte[] receiptBytes = hasReceipt ? load(receipt, selected, DIGEST_BYTES) : null;
            if (hasReceipt && (evidence == null || receiptBytes.length != DIGEST_BYTES
                    || !MessageDigest.isEqual(receiptBytes, digest().digest(evidence)))) {
                throw new IOException("Invalid residual transport receipt");
            }
            if (hasCompletion) {
                if (!hasReceipt) throw new IOException("Incomplete residual transport completion");
                byte[] payload = load(completion, selected, COMPLETION_BYTES);
                if (payload.length != COMPLETION_BYTES) throw new IOException("Invalid completion length");
                int dataVersion = ByteBuffer.wrap(payload).getInt(Integer.BYTES);
                inspectCompletion(intent, selected, dataVersion);
                paths.add(completion);
            }
            if (hasReceipt) paths.add(receipt);
            if (hasIntent) paths.add(intent);
            if (hasAdmission) paths.add(admission);
        }
        // Also makes a previous interrupted deletion durable before retrying.
        forceCleanupDirectory(root, host);
        for (var path : paths) {
            Files.delete(path);
            forceCleanupDirectory(root, host);
        }
        return new CleanupReceipt(root, released);
    }

    private static boolean present(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return false;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid residual transport record");
        }
        return true;
    }

    private static void forceCleanupDirectory(Path root, DirectorySync host) throws IOException {
        if (host.force(root) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Transport cleanup directory durability unavailable");
        }
    }

    static Path completionPath(Path path) {
        return path.resolveSibling(path.getFileName() + COMPLETION_SUFFIX);
    }

    static Path receiptPath(Path path) {
        return path.resolveSibling(path.getFileName() + RECEIPT_SUFFIX);
    }

    static Path admissionPath(Path path) {
        return path.resolveSibling(path.getFileName() + ADMISSION_SUFFIX);
    }

    /**
     * Cold, read-only reconstruction of a candidate selection for a known order ID
     * and direction. The caller must independently authenticate the order, worker,
     * scope and custody. Neither this record nor its checksum grants native authority.
     */
    public static Selection inspectAdmission(Path intent, UUID orderId, CitizenTransportOrders.Transfer transfer)
            throws IOException {
        requireNonNull(orderId);
        requireNonNull(transfer);
        byte[] bytes = readBounded(admissionPath(intent), 1);
        try (var data = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (data.readInt() != MAGIC || data.readInt() != VERSION) {
                throw new IOException("Unsupported transport admission");
            }
            var id = readUuid(data);
            var kingdom = readUuid(data);
            var settlement = readUuid(data);
            var worker = readUuid(data);
            var dimension = readName(data);
            var source = readPoint(data);
            var destination = readPoint(data);
            var resource = readName(data);
            int units = data.readInt();
            var priority = CitizenTransportOrders.Priority.valueOf(data.readUTF());
            var selectedTransfer = CitizenTransportOrders.Transfer.valueOf(data.readUTF());
            if (!orderId.equals(id) || selectedTransfer != transfer) {
                throw new IOException("Foreign transport admission");
            }
            var selected = new Selection(new CitizenTransportOrders.Order(id, kingdom, settlement,
                    dimension, source, destination, resource, units, priority), worker, selectedTransfer);
            byte[] marker = verify(bytes, selected, 1);
            if (marker[0] != ADMISSION_MARKER) {
                throw new IOException("Invalid transport admission");
            }
            return selected;
        } catch (IllegalArgumentException error) {
            throw new IOException("Invalid transport admission", error);
        }
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static BlockPoint readPoint(DataInputStream data) throws IOException {
        return new BlockPoint(data.readInt(), data.readInt(), data.readInt());
    }

    private static NamespacedId readName(DataInputStream data) throws IOException {
        return NamespacedId.parse(data.readUTF()).ok().toOptional()
                .orElseThrow(() -> new IOException("Invalid transport identifier"));
    }

    /** Integrity and selection checks, not authorization inferred from disk. */
    public static byte[] load(Path path, Selection selection) throws IOException {
        return load(path, selection, MAX_EVIDENCE_BYTES);
    }

    private static byte[] load(Path path, Selection selection, int maximumEvidence) throws IOException {
        return verify(readBounded(path, maximumEvidence), selection, maximumEvidence);
    }

    private static byte[] readBounded(Path path, int maximumEvidence) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing transport journal");
        }
        int maximum = MAX_HEADER_BYTES + maximumEvidence + DIGEST_BYTES;
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(maximum + 1);
            if (bytes.length > maximum) {
                throw new IOException("Transport journal exceeds record profile");
            }
            return bytes;
        }
    }

    private static byte[] verify(byte[] bytes, Selection selection, int maximumEvidence) throws IOException {
        byte[] emptyHeader = header(selection, 0);
        int prefixSize = emptyHeader.length;
        if (bytes.length <= prefixSize + DIGEST_BYTES)
            throw new IOException("Invalid transport journal length");
        int length = ByteBuffer.wrap(bytes, prefixSize - Integer.BYTES, Integer.BYTES).getInt();
        if (length < 1 || length > maximumEvidence || bytes.length != prefixSize + length + DIGEST_BYTES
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

    /** Content identity for joining independently verified persistence observations. */
    public static String evidenceIdentity(byte[] verifiedEvidence) {
        return java.util.HexFormat.of().formatHex(digest().digest(requireNonNull(verifiedEvidence)));
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
