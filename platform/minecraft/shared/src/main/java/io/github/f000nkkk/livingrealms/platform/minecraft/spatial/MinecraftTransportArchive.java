package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRecovery;
import io.github.f000nkkk.livingrealms.core.settlement.ScopedWorkQuota;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

/** Explicit world checkpoint of transport metadata, not a native inventory transaction journal. */
final class MinecraftTransportArchive extends SavedData {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "transport_orders");
    private static final int VERSION = 1;
    private static final long FILE_LIMIT = 32L * 1024 * 1024;
    private static final long NBT_LIMIT = 32L * 1024 * 1024;

    private static final Codec<NamespacedId> NAME = Identifier.CODEC.xmap(
            id -> new NamespacedId(id.getNamespace(), id.getPath()),
            id -> Identifier.parse(id.toString()));
    private static final Codec<BlockPoint> POINT = BlockPos.CODEC.xmap(
            p -> new BlockPoint(p.getX(), p.getY(), p.getZ()),
            p -> new BlockPos(p.x(), p.y(), p.z()));

    private static final Codec<ScopedWorkQuota.Limits> LIMITS = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("world").forGetter(ScopedWorkQuota.Limits::world),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("kingdom").forGetter(ScopedWorkQuota.Limits::kingdom),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("settlement").forGetter(ScopedWorkQuota.Limits::settlement),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("resident").forGetter(ScopedWorkQuota.Limits::resident)
    ).apply(instance, ScopedWorkQuota.Limits::new));

    private record OrderRow(UUID id, UUID kingdom, UUID settlement, NamespacedId dimension, BlockPoint source,
            BlockPoint destination, NamespacedId resource, int units, String priority) {
        static OrderRow from(CitizenTransportOrders.Order o) {
            return new OrderRow(o.id(), o.kingdom(), o.settlement(), o.dimension(), o.source(),
                    o.destination(), o.resource(), o.units(), o.priority().name());
        }
        CitizenTransportOrders.Order order() {
            return new CitizenTransportOrders.Order(id, kingdom, settlement, dimension, source, destination,
                    resource, units, CitizenTransportOrders.Priority.valueOf(priority));
        }
    }

    private static final Codec<OrderRow> ORDER = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(OrderRow::id),
            UUIDUtil.CODEC.fieldOf("kingdom").forGetter(OrderRow::kingdom),
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(OrderRow::settlement),
            NAME.fieldOf("dimension").forGetter(OrderRow::dimension),
            POINT.fieldOf("source").forGetter(OrderRow::source),
            POINT.fieldOf("destination").forGetter(OrderRow::destination),
            NAME.fieldOf("resource").forGetter(OrderRow::resource),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("units").forGetter(OrderRow::units),
            Codec.STRING.fieldOf("priority").forGetter(OrderRow::priority)
    ).apply(instance, OrderRow::new));

    /** Exact order encoding shared with the independent owner-consent registry. */
    static final Codec<CitizenTransportOrders.Order> ORDER_CODEC = ORDER.comapFlatMap(row -> {
        try {
            return DataResult.success(row.order());
        } catch (IllegalArgumentException invalid) {
            return DataResult.error(() -> "Invalid transport order");
        }
    }, OrderRow::from);

    private record Row(OrderRow order, Optional<UUID> worker, String phase, Optional<String> uncertainTransfer) {
        static Row from(CitizenTransportOrders.SavedOrder saved) {
            return new Row(OrderRow.from(saved.order()), Optional.ofNullable(saved.worker()), saved.phase().name(),
                    saved.uncertainTransfer().map(Enum::name));
        }
        CitizenTransportOrders.SavedOrder saved() {
            return new CitizenTransportOrders.SavedOrder(order.order(), worker.orElse(null),
                    CitizenTransportOrders.Phase.valueOf(phase), uncertainTransfer.map(CitizenTransportOrders.Transfer::valueOf));
        }
    }

    private static final Codec<Row> ROW = RecordCodecBuilder.create(instance -> instance.group(
            ORDER.fieldOf("order").forGetter(Row::order),
            UUIDUtil.CODEC.optionalFieldOf("worker").forGetter(Row::worker),
            Codec.STRING.fieldOf("phase").forGetter(Row::phase),
            Codec.STRING.optionalFieldOf("uncertain_transfer").forGetter(Row::uncertainTransfer)
    ).apply(instance, Row::new));

    private record Archive(int version, ScopedWorkQuota.Limits limits, List<Row> rows) {}
    private static final Codec<Archive> ARCHIVE = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("version").forGetter(Archive::version),
            LIMITS.fieldOf("limits").forGetter(Archive::limits),
            ROW.listOf().fieldOf("orders").forGetter(Archive::rows)
    ).apply(instance, Archive::new));
    static final Codec<MinecraftTransportArchive> CODEC = ARCHIVE.comapFlatMap(MinecraftTransportArchive::decode,
            archive -> new Archive(VERSION, archive.limits, archive.rows.stream().map(Row::from).toList()));
    private static final SavedDataType<MinecraftTransportArchive> TYPE = new SavedDataType<>(
            ID, MinecraftTransportArchive::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private ScopedWorkQuota.Limits limits = CitizenTransportOrders.DEFAULT_LIMITS;
    private List<CitizenTransportOrders.SavedOrder> rows = List.of();
    private Path recoveryRoot;
    private CitizenTransportOrders capturedDomain;
    private long capturedRevision = -1;

    private static DataResult<MinecraftTransportArchive> decode(Archive archive) {
        if (archive.version() != VERSION) return DataResult.error(() -> "Unsupported transport archive");
        try {
            var rows = archive.rows().stream().map(Row::saved).toList();
            if (CitizenTransportOrders.restore(archive.limits(), rows).isEmpty())
                return DataResult.error(() -> "Conflicting transport archive");
            var result = new MinecraftTransportArchive();
            result.limits = archive.limits();
            result.rows = rows;
            return DataResult.success(result);
        } catch (IllegalArgumentException error) {
            return DataResult.error(() -> "Invalid transport archive");
        }
    }

    static Optional<MinecraftTransportArchive> open(MinecraftServer server) {
        var storage = server.getDataStorage();
        var existing = storage.get(TYPE);
        if (existing == null) {
            var path = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
            if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("Unreadable transport archive; refusing worker dispatch");
            }
            existing = storage.computeIfAbsent(TYPE);
        }
        existing.recoveryRoot = server.getWorldPath(LevelResource.ROOT);
        return Optional.of(existing);
    }

    /** Checkpoint-only persistence proof, not a grant to release custody. */
    static final class PhysicalEvidence {
        private final CitizenTransportJournal.Selection selected;
        private final String evidenceIdentity;
        private final Path journal;
        private final int dataVersion;
        private final CitizenTransportOrders.Phase phase;

        private PhysicalEvidence(CitizenTransportJournal.Selection selected, String evidenceIdentity,
                Path journal, int dataVersion, CitizenTransportOrders.Phase phase) {
            this.selected = selected;
            this.evidenceIdentity = evidenceIdentity;
            this.journal = journal.toAbsolutePath().normalize();
            this.dataVersion = dataVersion;
            this.phase = phase;
        }

        CitizenTransportJournal.Selection selected() { return selected; }
        String evidenceIdentity() { return evidenceIdentity; }
        Path journal() { return journal; }
        int dataVersion() { return dataVersion; }
        CitizenTransportOrders.Phase phase() { return phase; }
    }

    /**
     * Cold observation in an authenticated, quiescent native SavedData write lane.
     * The caller reserves memory and excludes all native writes/replaces until
     * completion. Check the original saved phase before restore transforms it.
     */
    static Optional<PhysicalEvidence> forceConfirmedDelivery(Path dataDirectory, int dataVersion,
            Path journal, CitizenTransportJournal.Selection selected, DirectorySync host) throws IOException {
        return forceDeliveryPhase(dataDirectory, dataVersion, journal, selected,
                CitizenTransportOrders.Phase.DELIVERY_CONFIRMED, host);
    }

    /** Distinct post-release checkpoint proof; not interchangeable with pre-release proof. */
    static Optional<PhysicalEvidence> forceReleasedDelivery(Path dataDirectory, int dataVersion,
            Path journal, CitizenTransportJournal.Completion expected, DirectorySync host) throws IOException {
        var selected = expected.selected();
        if (dataVersion != expected.dataVersion()
                || !expected.equals(CitizenTransportJournal.inspectCompletion(journal, selected, dataVersion))) {
            return Optional.empty();
        }
        var proof = forceDeliveryPhase(dataDirectory, dataVersion, journal, selected,
                CitizenTransportOrders.Phase.RELEASE_CONFIRMED, host);
        if (!expected.equals(CitizenTransportJournal.inspectCompletion(journal, selected, dataVersion))) {
            return Optional.empty();
        }
        return proof.filter(p -> expected.evidenceIdentity().equals(p.evidenceIdentity()));
    }

    private static Optional<PhysicalEvidence> forceDeliveryPhase(Path dataDirectory, int dataVersion,
            Path journal, CitizenTransportJournal.Selection selected, CitizenTransportOrders.Phase phase,
            DirectorySync host) throws IOException {
        if (selected.transfer() != CitizenTransportOrders.Transfer.DEPOSIT) return Optional.empty();
        var file = ID.withSuffix(".dat").resolveAgainst(dataDirectory);
        byte[] before = CitizenTransportJournal.loadForReview(journal, selected);
        if (!matchesDeliveryPhase(file, dataVersion, selected, phase)) return Optional.empty();
        try (var channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        if (host.force(file.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Transport checkpoint directory durability is unsupported");
        }
        byte[] after = CitizenTransportJournal.loadForReview(journal, selected);
        if (!Arrays.equals(before, after) || !matchesDeliveryPhase(file, dataVersion, selected, phase)) {
            return Optional.empty();
        }
        return Optional.of(new PhysicalEvidence(selected, CitizenTransportJournal.evidenceIdentity(before),
                journal, dataVersion, phase));
    }

    /**
     * Re-force an exact persisted release row independently of the journal:
     * after a crash some or all of its records may already be durably deleted.
     * Host must authenticate the archive and world, exclude native writes and
     * independently revalidate released custody before scheduling this work.
     */
    static Optional<CitizenTransportJournal.CleanupReceipt> cleanReleasedDelivery(Path worldRoot,
            Path dataDirectory, int dataVersion, CitizenTransportOrders.SavedOrder released,
            DirectorySync host) throws IOException {
        if (released.phase() != CitizenTransportOrders.Phase.RELEASE_CONFIRMED) return Optional.empty();
        var selected = new CitizenTransportJournal.Selection(released.order(), released.worker(),
                CitizenTransportOrders.Transfer.DEPOSIT);
        var file = ID.withSuffix(".dat").resolveAgainst(dataDirectory);
        if (!matchesDeliveryPhase(file, dataVersion, selected, released.phase())) return Optional.empty();
        try (var channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        if (host.force(file.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Released checkpoint directory durability unavailable");
        }
        if (!matchesDeliveryPhase(file, dataVersion, selected, released.phase())) return Optional.empty();
        var result = CitizenTransportJournal.cleanReleased(worldRoot, released, host);
        return matchesDeliveryPhase(file, dataVersion, selected, released.phase())
                ? Optional.of(result) : Optional.empty();
    }

    private static boolean matchesDeliveryPhase(Path file, int version,
            CitizenTransportJournal.Selection selected, CitizenTransportOrders.Phase phase) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > FILE_LIMIT) {
            return false;
        }
        try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            var root = NbtIo.readCompressed(input, NbtAccounter.create(NBT_LIMIT));
            if (!(root.get("DataVersion") instanceof IntTag marker) || marker.value() != version) return false;
            var data = root.getCompound("data").orElse(null);
            if (data == null) return false;
            var archive = CODEC.parse(NbtOps.INSTANCE, data).result().orElse(null);
            var expected = new CitizenTransportOrders.SavedOrder(selected.order(), selected.worker(),
                    phase);
            return archive != null && archive.rows.contains(expected);
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode saved transport checkpoint", failure);
        }
    }

    /** Owner tick/save hook; clean queues do not allocate snapshots or dirty SavedData. */
    boolean capture(CitizenTransportOrders domain) {
        var checkpoint = domain.checkpointAfter(capturedDomain == domain ? capturedRevision : -1);
        if (checkpoint.isEmpty()) return false;
        var current = checkpoint.orElseThrow();
        limits = domain.limits();
        rows = current.rows();
        capturedDomain = domain;
        capturedRevision = current.revision();
        setDirty();
        return true;
    }

    /** Authenticate all restored rows before exposing any live domain to the host. */
    Optional<CitizenTransportOrders> restore(java.util.function.Predicate<CitizenTransportOrders.SavedOrder> authorized) {
        if (recoveryRoot == null) {
            return rows.stream().allMatch(authorized) ? restore(limits) : Optional.empty();
        }
        // Real startup must fail closed: dropping the entire domain would release workers
        // to other jobs while a durable admission may still own their cargo.
        try {
            var reconciled = CitizenTransportRecovery.reconcile(recoveryRoot, limits, rows);
            if (!reconciled.stream().allMatch(authorized)) {
                throw new IllegalStateException("Transport recovery membership validation failed");
            }
            var restored = CitizenTransportOrders.restoreReconciled(limits, reconciled)
                    .orElseThrow(() -> new IllegalStateException("Transport recovery quota or claim conflict"));
            recoveryRoot = null;
            return Optional.of(restored);
        } catch (IOException failure) {
            throw new UncheckedIOException("Transport recovery refused; records retained", failure);
        }
    }

    /** Host must authenticate polity and resident membership and reconcile actual cargo before dispatch. */
    Optional<CitizenTransportOrders> restore(ScopedWorkQuota.Limits configured) {
        return CitizenTransportOrders.restore(configured, rows);
    }
}
