package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Event.*;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Failure.BUSY;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Failure.INVALID_PHASE;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Failure.STALE_TICKET;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Failure.WRONG_THREAD;
import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementProtocol.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

final class ShelterPlacementProtocolTest {
    private static final ShelterPlacementIntent INTENT = new ShelterPlacementIntent(
            new UUID(0, 1), new UUID(0, 2), new UUID(0, 3), new Revision(1), 0,
            new NamespacedId("minecraft", "overworld"), new BlockPoint(1, 64, 0),
            new NamespacedId("minecraft", "air"), new NamespacedId("minecraft", "stone"),
            new BlockPoint(0, 64, 0), 0, new NamespacedId("minecraft", "stone"), 3, 1);

    @Test
    void appliedMutationRequiresDurableIntentCheckpointAndRemovalInOrder() {
        var protocol = new ShelterPlacementProtocol();
        var ticket = protocol.begin(INTENT).ok().toOptional().orElseThrow();
        assertSame(INTENT, ticket.intent());
        assertEquals(JOURNAL_PENDING, protocol.phase(ticket).ok().toOptional().orElseThrow());
        assertTrue(protocol.begin(INTENT).isErrAnd(BUSY::equals));
        assertTrue(protocol.acknowledge(ticket, START_MUTATION).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, ABORT_BEFORE_WRITE).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, NATIVE_NO_EFFECT).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, NATIVE_APPLIED).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, CHECKPOINT_SAVED).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, JOURNAL_REMOVED).isErrAnd(INVALID_PHASE::equals));
        assertEquals(READY, protocol.acknowledge(ticket, JOURNAL_SAVED).ok().toOptional().orElseThrow());
        assertTrue(protocol.acknowledge(ticket, JOURNAL_SAVED).isErrAnd(INVALID_PHASE::equals));
        assertEquals(MUTATING, protocol.acknowledge(ticket, START_MUTATION).ok().toOptional().orElseThrow());
        assertTrue(protocol.acknowledge(ticket, START_MUTATION).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, ABORT_BEFORE_WRITE).isErrAnd(INVALID_PHASE::equals));
        assertEquals(CHECKPOINT_PENDING,
                protocol.acknowledge(ticket, NATIVE_APPLIED).ok().toOptional().orElseThrow());
        assertTrue(protocol.acknowledge(ticket, JOURNAL_REMOVED).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.acknowledge(ticket, NATIVE_NO_EFFECT).isErrAnd(INVALID_PHASE::equals));
        assertTrue(protocol.begin(INTENT).isErrAnd(BUSY::equals));
        assertEquals(CLEAR_PENDING,
                protocol.acknowledge(ticket, CHECKPOINT_SAVED).ok().toOptional().orElseThrow());
        assertTrue(protocol.begin(INTENT).isErrAnd(BUSY::equals));
        assertEquals(RELEASED, protocol.acknowledge(ticket, JOURNAL_REMOVED).ok().toOptional().orElseThrow());
        assertTrue(protocol.acknowledge(ticket, JOURNAL_REMOVED).isErrAnd(STALE_TICKET::equals));
        var replacement = protocol.begin(INTENT).ok().toOptional().orElseThrow();
        assertNotSame(ticket, replacement);
        assertTrue(protocol.phase(ticket).isErrAnd(STALE_TICKET::equals));
        assertEquals(JOURNAL_PENDING, protocol.phase(replacement).ok().toOptional().orElseThrow());
        assertTrue(protocol.acknowledge(ticket, JOURNAL_SAVED).isErrAnd(STALE_TICKET::equals));
        assertEquals(READY, protocol.acknowledge(replacement, JOURNAL_SAVED).ok().toOptional().orElseThrow());
    }

    @Test
    void sideEffectFreeRefusalAndPreMutationAbortRequireJournalRemoval() {
        for (var event : new ShelterPlacementProtocol.Event[]{ABORT_BEFORE_WRITE, NATIVE_NO_EFFECT}) {
            var protocol = new ShelterPlacementProtocol();
            var ticket = protocol.begin(INTENT).ok().toOptional().orElseThrow();
            assertTrue(protocol.acknowledge(ticket, JOURNAL_SAVED).isOk());
            if (event == NATIVE_NO_EFFECT) {
                assertTrue(protocol.acknowledge(ticket, START_MUTATION).isOk());
            }
            assertEquals(CLEAR_PENDING, protocol.acknowledge(ticket, event).ok().toOptional().orElseThrow());
            assertTrue(protocol.begin(INTENT).isErrAnd(BUSY::equals));
            assertTrue(protocol.acknowledge(ticket, JOURNAL_REMOVED).isOk());
            assertTrue(protocol.begin(INTENT).isOk());
        }
    }

    @Test
    void uncertainOutcomeQuarantinesEveryActivePhase() {
        var prefix = new ShelterPlacementProtocol.Event[]{
                JOURNAL_SAVED, START_MUTATION, NATIVE_APPLIED, CHECKPOINT_SAVED
        };
        for (int length = 0; length <= prefix.length; length++) {
            var protocol = new ShelterPlacementProtocol();
            var ticket = protocol.begin(INTENT).ok().toOptional().orElseThrow();
            for (int i = 0; i < length; i++) {
                assertTrue(protocol.acknowledge(ticket, prefix[i]).isOk());
            }
            assertEquals(ShelterPlacementProtocol.Phase.QUARANTINED,
                    protocol.acknowledge(ticket, UNCERTAIN).ok().toOptional().orElseThrow());
            assertTrue(protocol.begin(INTENT).isErrAnd(ShelterPlacementProtocol.Failure.QUARANTINED::equals));
            for (var event : ShelterPlacementProtocol.Event.values()) {
                assertTrue(protocol.acknowledge(ticket, event)
                        .isErrAnd(ShelterPlacementProtocol.Failure.QUARANTINED::equals));
            }
        }
    }

    @Test
    void foreignThreadAndForeignTicketCannotAdvanceTheProtocol() throws InterruptedException {
        var protocol = new ShelterPlacementProtocol();
        var ticket = protocol.begin(INTENT).ok().toOptional().orElseThrow();
        var foreign = new ShelterPlacementProtocol().begin(INTENT).ok().toOptional().orElseThrow();
        assertTrue(protocol.acknowledge(foreign, JOURNAL_SAVED).isErrAnd(STALE_TICKET::equals));
        var beginFailure = new AtomicReference<ShelterPlacementProtocol.Failure>();
        var ackFailure = new AtomicReference<ShelterPlacementProtocol.Failure>();
        var phaseFailure = new AtomicReference<ShelterPlacementProtocol.Failure>();
        var thread = new Thread(() -> {
            beginFailure.set(protocol.begin(INTENT).err().toOptional().orElseThrow());
            ackFailure.set(protocol.acknowledge(ticket, JOURNAL_SAVED).err().toOptional().orElseThrow());
            phaseFailure.set(protocol.phase(ticket).err().toOptional().orElseThrow());
        });
        thread.start();
        thread.join();
        assertEquals(WRONG_THREAD, beginFailure.get());
        assertEquals(WRONG_THREAD, ackFailure.get());
        assertEquals(WRONG_THREAD, phaseFailure.get());
        assertEquals(READY, protocol.acknowledge(ticket, JOURNAL_SAVED).ok().toOptional().orElseThrow());
    }
}
