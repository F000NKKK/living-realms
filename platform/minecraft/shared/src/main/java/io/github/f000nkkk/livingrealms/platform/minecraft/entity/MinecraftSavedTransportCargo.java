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

    private static boolean matches(Path file, int version, CitizenTransportJournal.Selection selected,
            ResidentTransferEvidence evidence, HolderLookup.Provider registries) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > FILE_LIMIT) {
            return false;
        }
        try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            var root = NbtIo.readCompressed(input, NbtAccounter.create(NBT_LIMIT));
            if (!(root.get("DataVersion") instanceof IntTag marker) || marker.value() != version) return false;
            var data = root.getCompound("data").orElse(null);
            if (data == null) return false;
            var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
            var inventory = CitizenPocketInventory.CODEC.parse(ops, data).result().orElse(null);
            return inventory != null && evidence.matchesCargoAfter(inventory, selected.worker(), selected.order().id());
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode saved resident inventory", failure);
        }
    }
}
