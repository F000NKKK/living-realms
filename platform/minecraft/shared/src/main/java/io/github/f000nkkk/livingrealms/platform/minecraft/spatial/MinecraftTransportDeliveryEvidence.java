package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo;

/**
 * Join independent physical observations for one exact confirmed delivery.
 * The host must authenticate every native lane as belonging to this world,
 * exclude intervening changes, and validate current membership and custody.
 * This is not a durable retirement receipt or authority to release claims.
 */
final class MinecraftTransportDeliveryEvidence {
    private final CitizenTransportOrders domain;
    private final CitizenTransportOrders.Ticket ticket;
    private final CitizenTransportJournal.Selection selected;
    private final String evidenceIdentity;
    private final Path journal;
    private final int dataVersion;

    private MinecraftTransportDeliveryEvidence(CitizenTransportOrders domain,
            CitizenTransportOrders.Ticket ticket, CitizenTransportJournal.Selection selected, String evidenceIdentity,
            Path journal, int dataVersion) {
        this.domain = domain;
        this.ticket = ticket;
        this.selected = selected;
        this.evidenceIdentity = evidenceIdentity;
        this.journal = journal;
        this.dataVersion = dataVersion;
    }

    static Optional<MinecraftTransportDeliveryEvidence> join(Path worldRoot, int dataVersion,
            CitizenTransportOrders domain, CitizenTransportOrders.Ticket ticket,
            MinecraftSavedShelterObservation.TransportStockPhysicalEvidence stock,
            MinecraftSavedTransportCargo.PhysicalEvidence cargo, MinecraftTransportArchive.PhysicalEvidence checkpoint) {
        if (ticket == null || stock == null || cargo == null || checkpoint == null
                || ticket.phase() != CitizenTransportOrders.Phase.DELIVERY_CONFIRMED
                || domain.current(ticket.order().id()).orElse(null) != ticket) return Optional.empty();
        var selected = new CitizenTransportJournal.Selection(ticket.order(), ticket.worker(),
                CitizenTransportOrders.Transfer.DEPOSIT);
        var journal = CitizenTransportSealing.intentPath(worldRoot, selected).toAbsolutePath().normalize();
        if (!selected.equals(stock.selected()) || !selected.equals(cargo.selected())
                || !selected.equals(checkpoint.selected())
                || checkpoint.phase() != CitizenTransportOrders.Phase.DELIVERY_CONFIRMED
                || !stock.evidenceIdentity().equals(cargo.evidenceIdentity())
                || !stock.evidenceIdentity().equals(checkpoint.evidenceIdentity())
                || !journal.equals(stock.journal()) || !journal.equals(cargo.journal())
                || !journal.equals(checkpoint.journal())
                || dataVersion != stock.dataVersion() || dataVersion != cargo.dataVersion()
                || dataVersion != checkpoint.dataVersion()) {
            return Optional.empty();
        }
        return Optional.of(new MinecraftTransportDeliveryEvidence(domain, ticket, selected, stock.evidenceIdentity(),
                journal, dataVersion));
    }

    boolean isCurrent(CitizenTransportOrders expected) {
        return domain == expected && domain.current(ticket.order().id()).orElse(null) == ticket;
    }

    /**
     * Detach only immutable selection and journal identity for the cold worker.
     * Host must hold native write exclusion and revalidate live custody before
     * admission. No domain, ticket or native references enter the I/O callback.
     */
    CompletionWrite completionWrite() {
        return new CompletionWrite(journal, selected, dataVersion, evidenceIdentity);
    }

    static final class CompletionWrite {
        private final Path journal;
        private final CitizenTransportJournal.Selection selected;
        private final int dataVersion;
        private final String evidenceIdentity;

        private CompletionWrite(Path journal, CitizenTransportJournal.Selection selected, int dataVersion,
                String evidenceIdentity) {
            this.journal = journal;
            this.selected = selected;
            this.dataVersion = dataVersion;
            this.evidenceIdentity = evidenceIdentity;
        }

        CitizenTransportJournal.Completion seal(DirectorySync host) throws IOException {
            return CitizenTransportJournal.sealCompletion(journal, selected, dataVersion, evidenceIdentity, host);
        }
    }

    /**
     * Owner-side transition after the native release was durably saved. A
     * completion receipt from another journal, ticket or world cannot advance
     * the order. The caller still owns live custody revalidation and write exclusion.
     */
    Optional<CitizenTransportOrders.Ticket> confirmReleased(CitizenTransportOrders expected,
            CitizenTransportJournal.Completion completion, MinecraftSavedTransportCargo.ReleasedEvidence released) {
        if (!isCurrent(expected) || released == null || completion == null
                || !completion.equals(released.completion())
                || !selected.equals(completion.selected()) || dataVersion != completion.dataVersion()
                || !evidenceIdentity.equals(completion.evidenceIdentity())
                || !journal.equals(released.journal())) return Optional.empty();
        return expected.confirmReleasedDeposit(ticket, selected);
    }

    CitizenTransportJournal.Selection selected() { return selected; }
    String evidenceIdentity() { return evidenceIdentity; }
}
