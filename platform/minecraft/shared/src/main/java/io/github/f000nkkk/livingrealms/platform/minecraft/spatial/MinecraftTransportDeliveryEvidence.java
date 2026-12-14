package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.nio.file.Path;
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

    private MinecraftTransportDeliveryEvidence(CitizenTransportOrders domain,
            CitizenTransportOrders.Ticket ticket, CitizenTransportJournal.Selection selected, String evidenceIdentity) {
        this.domain = domain;
        this.ticket = ticket;
        this.selected = selected;
        this.evidenceIdentity = evidenceIdentity;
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
                || !stock.evidenceIdentity().equals(cargo.evidenceIdentity())
                || !stock.evidenceIdentity().equals(checkpoint.evidenceIdentity())
                || !journal.equals(stock.journal()) || !journal.equals(cargo.journal())
                || !journal.equals(checkpoint.journal())
                || dataVersion != stock.dataVersion() || dataVersion != cargo.dataVersion()
                || dataVersion != checkpoint.dataVersion()) {
            return Optional.empty();
        }
        return Optional.of(new MinecraftTransportDeliveryEvidence(domain, ticket, selected, stock.evidenceIdentity()));
    }

    boolean isCurrent(CitizenTransportOrders expected) {
        return domain == expected && domain.current(ticket.order().id()).orElse(null) == ticket;
    }

    CitizenTransportJournal.Selection selected() { return selected; }
    String evidenceIdentity() { return evidenceIdentity; }
}
