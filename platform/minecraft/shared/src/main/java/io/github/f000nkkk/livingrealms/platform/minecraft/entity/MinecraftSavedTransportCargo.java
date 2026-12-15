package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;

/**
 * Cold resident SavedData persistence observation. The host must authenticate the
 * world data directory, freeze registry access, exclude all native writes/replaces
 * for the full operation, and reserve memory before invoking this helper.
 * Not a save scheduler, and never sufficient to release an order on its own.
 */
public final class MinecraftSavedTransportCargo {
    private static final long FILE_LIMIT = 32L * 1024 * 1024;
    private static final long NBT_LIMIT = 32L * 1024 * 1024;
    private static final Identifier ID = Identifier.fromNamespaceAndPath("livingrealms", "citizen_pockets");

    private MinecraftSavedTransportCargo() {}

    public static final class PhysicalEvidence {
        private final CitizenTransportJournal.Selection selected;
        private final String evidenceIdentity;
        private final Path journal;
        private final int dataVersion;

        private PhysicalEvidence(CitizenTransportJournal.Selection selected, String evidenceIdentity,
                Path journal, int dataVersion) {
            this.selected = selected;
            this.evidenceIdentity = evidenceIdentity;
            this.journal = journal.toAbsolutePath().normalize();
            this.dataVersion = dataVersion;
        }

        public CitizenTransportJournal.Selection selected() { return selected; }
        public String evidenceIdentity() { return evidenceIdentity; }
        public Path journal() { return journal; }
        public int dataVersion() { return dataVersion; }
    }

    /**
     * Force the exact native archive and directory only after a complete deposit
     * after-image matches. Then reread the independently selected sealed journal
     * and archive. No native mutation, data fixing, replay or claim release.
     */
    public static Optional<PhysicalEvidence> forceDeposit(Path dataDirectory, int dataVersion,
            Path journal, CitizenTransportJournal.Selection selected,
            HolderLookup.Provider registries, DirectorySync host) throws IOException {
        if (selected.transfer() != CitizenTransportOrders.Transfer.DEPOSIT) return Optional.empty();
        var file = ID.withSuffix(".dat").resolveAgainst(dataDirectory);
        byte[] before = CitizenTransportJournal.loadForReview(journal, selected);
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, registries);
        var evidence = ResidentTransferEvidence.decode(before, ops, selected).orElse(null);
        if (evidence == null || !matches(file, dataVersion, selected, evidence, registries)) {
            return Optional.empty();
        }
        try (var channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        if (host.force(file.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Resident inventory directory durability is unsupported");
        }
        byte[] after = CitizenTransportJournal.loadForReview(journal, selected);
        if (!Arrays.equals(before, after) || !matches(file, dataVersion, selected, evidence, registries)) {
            return Optional.empty();
        }
        return Optional.of(new PhysicalEvidence(selected, CitizenTransportJournal.evidenceIdentity(before),
                journal, dataVersion));
    }

    /**
     * Distinct post-release persistence proof. Never substitute this for the
     * pre-release cargo proof. Host must keep the original worker and endpoints
     * reserved and validate the durable completion under native write exclusion.
     */
    public static final class ReleasedEvidence {
        private final CitizenTransportJournal.Completion completion;
        private final Path journal;

        private ReleasedEvidence(CitizenTransportJournal.Completion completion, Path journal) {
            this.completion = completion;
            this.journal = journal.toAbsolutePath().normalize();
        }

        public CitizenTransportJournal.Completion completion() { return completion; }
        public Path journal() { return journal; }
    }

    /**
     * Observe only the exact empty, released cells of a previously selected
     * completed deposit. No file deletion or logical order retirement here.
     * Readable completion alone is not authority: the caller supplies the
     * independently retained completion identity and owns its durability barrier.
     */
    public static Optional<ReleasedEvidence> forceReleasedDeposit(Path dataDirectory, int dataVersion,
            Path journal, CitizenTransportJournal.Completion expected,
            HolderLookup.Provider registries, DirectorySync host) throws IOException {
        var selected = expected.selected();
        if (dataVersion != expected.dataVersion() || selected.transfer() != CitizenTransportOrders.Transfer.DEPOSIT) {
            return Optional.empty();
        }
        if (!expected.equals(CitizenTransportJournal.inspectCompletion(journal, selected, dataVersion))) {
            return Optional.empty();
        }
        var file = ID.withSuffix(".dat").resolveAgainst(dataDirectory);
        byte[] before = CitizenTransportJournal.loadForReview(journal, selected);
        if (!expected.evidenceIdentity().equals(CitizenTransportJournal.evidenceIdentity(before))) {
            return Optional.empty();
        }
        var ops = RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE, registries);
        var evidence = ResidentTransferEvidence.decode(before, ops, selected).orElse(null);
        if (evidence == null || !released(file, dataVersion, selected, evidence, registries)) {
            return Optional.empty();
        }
        try (var channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        if (host.force(file.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Resident release directory durability is unsupported");
        }
        if (!expected.equals(CitizenTransportJournal.inspectCompletion(journal, selected, dataVersion))
                || !Arrays.equals(before, CitizenTransportJournal.loadForReview(journal, selected))
                || !released(file, dataVersion, selected, evidence, registries)) {
            return Optional.empty();
        }
        return Optional.of(new ReleasedEvidence(expected, journal));
    }

    /**
     * Live custody gate for a persisted RELEASE_CONFIRMED ticket. Open on the
     * server owner only; an unreadable archive is never treated as empty.
     * The logical transport domain must keep the original worker reserved.
     */
    public static boolean liveUnclaimed(net.minecraft.server.MinecraftServer server, java.util.UUID order) {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Resident inventory belongs to the server owner");
        }
        var inventory = CitizenPocketInventory.open(server);
        return inventory != null && !inventory.hasClaim(order);
    }

    /** Sweep a single cold inventory row after complete journal reconciliation.
     * No disk access beyond opening the authoritative native SavedData; no items move. */
    public static int recoverColdOrphans(net.minecraft.server.MinecraftServer server, CitizenTransportOrders orders) {
        if (!server.isSameThread()) return 0;
        var inventory = CitizenPocketInventory.open(server);
        return inventory == null ? 0 : inventory.recoverColdOrphans(orders::coldOrphanEligible);
    }

    /**
     * Cold no-publication rollback, including an unloaded resident. Never clear
     * a nonempty or foreign claim. The exact quarantined capability must come
     * from the reconciled startup scan, not from an arbitrary empty inventory.
     */
    public static boolean recoverUnstarted(net.minecraft.server.MinecraftServer server,
            CitizenTransportOrders orders, CitizenTransportOrders.Ticket expected) {
        if (!server.isSameThread() || !orders.unstartedRecoveryReady(expected)) return false;
        var inventory = CitizenPocketInventory.open(server);
        if (inventory == null || !inventory.releaseUnpublishedTransport(expected.worker(), expected.order().id())
                || inventory.hasClaim(expected.order().id())) return false;
        return orders.requeueUnstarted(expected);
    }

    /**
     * Independent persistence barrier for restart after some or all journal
     * records have been deleted. A missing, stale or invalid file is not proof
     * of released custody. Native write exclusion is required throughout.
     */
    public static boolean forceUnclaimed(Path dataDirectory, int dataVersion, java.util.UUID order,
            HolderLookup.Provider registries, DirectorySync host) throws IOException {
        var file = ID.withSuffix(".dat").resolveAgainst(dataDirectory);
        if (!unclaimed(file, dataVersion, order, registries)) return false;
        try (var channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
        }
        if (host.force(file.getParent()) != DirectorySync.Outcome.FORCED) {
            throw new IOException("Resident inventory directory durability is unsupported");
        }
        return unclaimed(file, dataVersion, order, registries);
    }

    private static boolean unclaimed(Path file, int version, java.util.UUID order,
            HolderLookup.Provider registries) throws IOException {
        var inventory = readInventory(file, version, registries);
        return inventory != null && !inventory.hasClaim(order);
    }

    private static boolean released(Path file, int version, CitizenTransportJournal.Selection selected,
            ResidentTransferEvidence evidence, HolderLookup.Provider registries) throws IOException {
        var inventory = readInventory(file, version, registries);
        return inventory != null && evidence.depositClaims(inventory, selected)
                == CitizenPocketInventory.DepositClaims.RELEASED;
    }

    private static boolean matches(Path file, int version, CitizenTransportJournal.Selection selected,
            ResidentTransferEvidence evidence, HolderLookup.Provider registries) throws IOException {
        var inventory = readInventory(file, version, registries);
        return inventory != null && evidence.matchesCargoAfter(inventory, selected.worker(), selected.order().id());
    }

    private static CitizenPocketInventory readInventory(Path file, int version,
            HolderLookup.Provider registries) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > FILE_LIMIT) {
            return null;
        }
        try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            var root = NbtIo.readCompressed(input, NbtAccounter.create(NBT_LIMIT));
            if (!(root.get("DataVersion") instanceof IntTag marker) || marker.value() != version) return null;
            var data = root.getCompound("data").orElse(null);
            if (data == null) return null;
            var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
            return CitizenPocketInventory.CODEC.parse(ops, data).result().orElse(null);
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode saved resident inventory", failure);
        }
    }
}
