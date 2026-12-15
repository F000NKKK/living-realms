package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo;
import net.minecraft.core.HolderLookup;

/**
 * Owner-bound retirement permit and detached cleanup request. Host authenticates
 * native world/data paths, excludes competing writes, and revalidates physical
 * release before admission and again before consuming the receipt.
 * Not a scheduler or automatic runtime integration.
 */
final class MinecraftTransportRetirement {
    private final CitizenTransportOrders domain;
    private final CitizenTransportOrders.Ticket ticket;
    private final Cleanup cleanup;
    private boolean consumed;

    private MinecraftTransportRetirement(CitizenTransportOrders domain, CitizenTransportOrders.Ticket ticket,
            Cleanup cleanup) {
        this.domain = domain;
        this.ticket = ticket;
        this.cleanup = cleanup;
    }

    static Optional<MinecraftTransportRetirement> begin(Path worldRoot, Path dataDirectory, int dataVersion,
            CitizenTransportOrders domain, CitizenTransportOrders.Ticket ticket, HolderLookup.Provider registries) {
        if (ticket == null || ticket.phase() != CitizenTransportOrders.Phase.RELEASE_CONFIRMED
                || domain.current(ticket.order().id()).orElse(null) != ticket) return Optional.empty();
        var released = new CitizenTransportOrders.SavedOrder(ticket.order(), ticket.worker(), ticket.phase());
        return Optional.of(new MinecraftTransportRetirement(domain, ticket,
                new Cleanup(worldRoot.toAbsolutePath().normalize(), dataDirectory.toAbsolutePath().normalize(),
                        dataVersion, released, java.util.Objects.requireNonNull(registries))));
    }

    record Cleanup(Path worldRoot, Path dataDirectory, int dataVersion, CitizenTransportOrders.SavedOrder released,
            HolderLookup.Provider registries) {
        Optional<CitizenTransportJournal.CleanupReceipt> run(DirectorySync host) throws IOException {
            // The exact released checkpoint is independently verified by the archive.
            // Revalidate the persisted absence of ALL order claims before deleting
            // any residual journal, including after a partially completed cleanup.
            if (!MinecraftSavedTransportCargo.forceUnclaimed(dataDirectory, dataVersion,
                    released.order().id(), registries, host)) return Optional.empty();
            return MinecraftTransportArchive.cleanReleasedDelivery(worldRoot, dataDirectory, dataVersion, released, host);
        }
    }

    boolean isCurrent(CitizenTransportOrders expected) {
        return !consumed && domain == expected && domain.current(ticket.order().id()).orElse(null) == ticket;
    }

    Cleanup cleanup() { return cleanup; }

    /** Only consume a matching successful cold result once, on the world owner turn. */
    boolean finish(CitizenTransportOrders expected, CitizenTransportJournal.CleanupReceipt receipt) {
        if (consumed || domain != expected || receipt == null
                || !cleanup.worldRoot().equals(receipt.worldRoot())
                || !cleanup.released().equals(receipt.released())) return false;
        if (!domain.retireReleased(ticket, receipt)) return false;
        consumed = true;
        return true;
    }
}
