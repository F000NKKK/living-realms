package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Observation;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Plan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Site;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageRelocation.Stack;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterStorageTransferJournal.Selection;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Immutable per-step checkpoint. Cold I/O only, under an independently selected world and approval. */
public final class ShelterStorageCheckpoint {
    private static final int MAGIC = 0x4c525343;
    private static final int VERSION = 1;
    private static final int CURSOR_MAGIC = 0x4c525350;
    private static final int CURSOR_BYTES = 6 * Integer.BYTES;
    private static final int MAX_BYTES = 192 * 1024;
    private static final int MAX_ID = 512;
    private static final int DIGEST_LENGTH = 64;
    private static final long SCRATCH_BYTES = 16L * MAX_BYTES;

    /** Supplied by the authenticated owner, never discovered by scanning a directory. */
    public record Key(UUID world, UUID order, Revision approval, NamespacedId dimension, int ordinal,
            Cuboid work, Cuboid territory) {
        public Scope scope() {
            return new Scope(world, order, approval, dimension, work, territory);
        }

        public Path file(Path directory) {
            return directory.resolve(order + "-" + ordinal + ".lrsc");
        }
    }

    /** The world owner selects the order, never a step number from directory contents. */
    public record Scope(UUID world, UUID order, Revision approval, NamespacedId dimension,
            Cuboid work, Cuboid territory) {
        public Key key(int ordinal) {
            return new Key(world, order, approval, dimension, ordinal, work, territory);
        }

        Path cursor(Path directory) {
            return directory.resolve(order + ".lrsp");
        }
    }

    /** Physical save evidence is separate from the owner-side inventory and cleanup gates. */
    public record Current(Key key, Pending pending, boolean physicallySaved) {}

    public record Pending(Plan plan, Selection selection, String identity) {}

    private ShelterStorageCheckpoint() {}

    /** Serialize competing writers without waiting for another process or the owner thread. */
    private static void exclusive(Path directory, Scope scope, Operation operation) throws IOException {
        var path = directory.resolve(scope.order() + ".lrsp.lock");
        try (var channel = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            try (var lock = acquire(channel).toOptional().orElseThrow(() -> new IOException("Relocation cursor busy"))) {
                operation.run();
            }
        }
    }

    private static Option<FileLock> acquire(FileChannel channel) throws IOException {
        try {
            return fromNullable(channel.tryLock());
        } catch (OverlappingFileLockException busy) {
            // Same-JVM contention has the same retry semantics as another process holding the lock.
            return none();
        }
    }

    @FunctionalInterface
    private interface Operation {
        void run() throws IOException;
    }

    /** Create the first cursor or advance exactly once from a physically saved predecessor. */
    public static void start(Path directory, Key key, Pending pending, MemoryBudget memory,
            DirectorySync sync) throws IOException {
        var scope = key.scope();
        exclusive(directory, scope, () -> {
            if (key.ordinal() == 0) {
                if (!Files.notExists(scope.cursor(directory), LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Relocation already started");
                }
            } else {
                var previous = current(directory, scope, memory);
                if (!previous.physicallySaved() || previous.key().ordinal() + 1 != key.ordinal()
                        || !previous.pending().plan().equals(pending.plan())) {
                    throw new IOException("Relocation predecessor mismatch");
                }
            }
            publish(directory, key, pending, memory, sync);
            writeCursor(directory, new Current(key, pending, false), memory, sync);
        });
    }

    /** Called only by the detached verifier after both endpoints were forced and reread. */
    public static void recordSave(Path directory, Key key, Selection selected, String identity,
            MemoryBudget memory, DirectorySync sync) throws IOException {
        exclusive(directory, key.scope(), () -> {
            var head = current(directory, key.scope(), memory);
            if (!key.equals(head.key()) || !selected.equals(head.pending().selection())
                    || !identity.equals(head.pending().identity())) throw new IOException("Stale relocation proof");
            // Repeat the force even when a previous replacement succeeded but its sync was uncertain.
            writeCursor(directory, new Current(key, head.pending(), true), memory, sync);
        });
    }

    private static byte[] cursorBytes(Current head) throws IOException {
        var bytes = ByteBuffer.allocate(CURSOR_BYTES);
        var checkpoint = encode(head.key(), head.pending());
        bytes.putInt(CURSOR_MAGIC).putInt(VERSION).putInt(head.key().ordinal());
        bytes.putInt(head.physicallySaved() ? 1 : 0);
        bytes.putInt(ByteBuffer.wrap(checkpoint).getInt(checkpoint.length - Integer.BYTES));
        bytes.putInt(checksum(bytes.array(), bytes.position()));
        return bytes.array();
    }

    private static void writeCursor(Path directory, Current head, MemoryBudget memory, DirectorySync sync)
            throws IOException {
        var lease = reserve(memory);
        try {
            var path = head.key().scope().cursor(directory);
            var bytes = cursorBytes(head);
            if (AtomicFile.replaceAndSync(path, out -> out.write(bytes), sync) != DirectorySync.Outcome.FORCED) {
                throw new IOException("Unconfirmed relocation cursor");
            }
            if (!Arrays.equals(bytes, read(path))) throw new IOException("Relocation cursor changed");
        } finally {
            lease.close();
        }
    }

    /** Cold authenticated lookup. Missing, damaged or stale state grants no permission to replay. */
    public static Current current(Path directory, Scope scope, MemoryBudget memory) throws IOException {
        var lease = reserve(memory);
        try {
            var bytes = read(scope.cursor(directory));
            if (bytes.length != CURSOR_BYTES) throw new IOException("Invalid relocation cursor length");
            var data = ByteBuffer.wrap(bytes);
            int payload = bytes.length - Integer.BYTES;
            if (data.getInt(payload) != checksum(bytes, payload)) throw new IOException("Damaged relocation cursor");
            var key = scope.key(data.getInt(2 * Integer.BYTES));
            var pending = decode(key, read(key.file(directory)), memory);
            var head = new Current(key, pending, data.getInt(3 * Integer.BYTES) == 1);
            if (!Arrays.equals(bytes, cursorBytes(head))) throw new IOException("Mismatched relocation cursor");
            return head;
        } finally {
            lease.close();
        }
    }

    public static void publish(Path directory, Key key, Pending pending, MemoryBudget memory,
            DirectorySync sync) throws IOException {
        var lease = reserve(memory);
        try {
            var bytes = encode(key, pending);
            if (!pending.equals(decode(key, bytes, memory))) throw new IOException("Noncanonical relocation plan");
            var path = key.file(directory);
            try (var file = FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                var data = ByteBuffer.wrap(bytes);
                while (data.hasRemaining()) file.write(data);
                file.force(true);
            }
            if (sync.force(directory) != DirectorySync.Outcome.FORCED) throw new IOException("Unconfirmed directory");
            if (!Arrays.equals(bytes, read(path))) throw new IOException("Checkpoint changed during publication");
        } finally {
            lease.close();
        }
    }

    public static Pending load(Path directory, Key key, MemoryBudget memory) throws IOException {
        var lease = reserve(memory);
        try {
            return decode(key, read(key.file(directory)), memory);
        } finally {
            lease.close();
        }
    }

    private static MemoryReservation reserve(MemoryBudget memory)
            throws IOException {
        return memory.reserve(SCRATCH_BYTES).ok().toOptional()
                .orElseThrow(() -> new IOException("Relocation checkpoint memory refused"));
    }

    private static byte[] read(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing checkpoint");
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("Oversized checkpoint");
            return bytes;
        }
    }

    private static byte[] encode(Key key, Pending pending) throws IOException {
        var plan = pending.plan();
        if (plan.buffers().size() > ShelterStorageRelocation.MAX_BUFFERS) throw new IOException("Too many buffers");
        var output = new ByteArrayOutputStream();
        var out = new DataOutputStream(output);
        header(out, key);
        if (pending.identity().length() != DIGEST_LENGTH) throw new IOException("Invalid identity length");
        out.writeUTF(pending.identity());
        site(out, plan.original().site());
        site(out, plan.restored());
        out.writeInt(plan.buffers().size());
        for (var buffer : plan.buffers()) site(out, buffer);
        for (var slot : plan.original().slots()) {
            out.writeBoolean(slot.isSome());
            if (slot.isNone()) continue;
            var stack = slot.toOptional().orElseThrow();
            id(out, stack.item());
            out.writeInt(stack.count());
            out.writeUTF(stack.componentsDigest());
        }
        out.writeInt(checksum(output.toByteArray(), output.size()));
        return output.toByteArray();
    }

    private static Pending decode(Key key, byte[] bytes, MemoryBudget memory) throws IOException {
        int length = bytes.length - Integer.BYTES;
        if (length < 0 || ByteBuffer.wrap(bytes).getInt(length) != checksum(bytes, length)) {
            throw new IOException("Damaged relocation checkpoint");
        }
        var expected = new ByteArrayOutputStream();
        header(new DataOutputStream(expected), key);
        var in = new DataInputStream(new ByteArrayInputStream(bytes, 0, length));
        if (!Arrays.equals(expected.toByteArray(), in.readNBytes(expected.size()))) {
            throw new IOException("Unsupported checkpoint or different approval");
        }
        try {
            String identity = in.readUTF();
            if (!identity.matches("[0-9a-f]{" + DIGEST_LENGTH + "}")) throw new IOException("Invalid journal identity");
            var source = site(in);
            var restored = site(in);
            int count = in.readInt();
            if (count < 0 || count > ShelterStorageRelocation.MAX_BUFFERS) throw new IOException("Invalid buffers");
            var buffers = new ArrayList<Site>(count);
            for (int i = 0; i < count; i++) buffers.add(site(in));
            var slots = new ArrayList<Option<Stack>>(source.slots());
            for (int i = 0; i < source.slots(); i++) {
                slots.add(in.readBoolean() ? some(new Stack(id(in), in.readInt(), in.readUTF())) : none());
            }
            if (in.available() != 0) throw new IOException("Trailing checkpoint bytes");
            var plan = ShelterStorageRelocation.plan(new Observation(source, slots), key.work(), key.territory(),
                    restored, buffers, memory).ok().toOptional().orElseThrow(() -> new IOException("Invalid plan"));
            if (!plan.buffers().equals(buffers)) throw new IOException("Noncanonical buffers");
            var move = plan.checkpointMove(key.ordinal()).toOptional()
                    .orElseThrow(() -> new IOException("Missing checkpoint step"));
            return new Pending(plan, new Selection(key.order(), key.approval(), key.dimension(), key.ordinal(), move),
                    identity);
        } catch (IllegalArgumentException malformed) {
            throw new IOException("Invalid relocation checkpoint", malformed);
        }
    }

    private static int checksum(byte[] bytes, int length) {
        var crc = new CRC32C();
        crc.update(bytes, 0, length);
        return (int) crc.getValue();
    }

    private static void header(DataOutputStream out, Key key) throws IOException {
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeUTF(key.world().toString());
        out.writeUTF(key.order().toString());
        out.writeLong(key.approval().value());
        id(out, key.dimension());
        out.writeInt(key.ordinal());
        box(out, key.work());
        box(out, key.territory());
    }

    private static void site(DataOutputStream out, Site site) throws IOException {
        id(out, site.kind());
        box(out, site.footprint());
        out.writeInt(site.slots());
    }

    private static Site site(DataInputStream in) throws IOException {
        return new Site(id(in), new Cuboid(point(in), point(in)), in.readInt());
    }

    private static void box(DataOutputStream out, Cuboid box) throws IOException {
        for (var point : java.util.List.of(box.min(), box.max())) {
            out.writeInt(point.x());
            out.writeInt(point.y());
            out.writeInt(point.z());
        }
    }

    private static BlockPoint point(DataInputStream in) throws IOException {
        return new BlockPoint(in.readInt(), in.readInt(), in.readInt());
    }

    private static void id(DataOutputStream out, NamespacedId id) throws IOException {
        if (id.toString().length() > MAX_ID) throw new IOException("Oversized checkpoint identifier");
        out.writeUTF(id.toString());
    }

    private static NamespacedId id(DataInputStream in) throws IOException {
        String value = in.readUTF();
        if (value.length() > MAX_ID) throw new IOException("Oversized checkpoint identifier");
        return NamespacedId.parse(value).ok().toOptional().orElseThrow(() -> new IOException("Invalid identifier"));
    }
}
