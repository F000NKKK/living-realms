package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.NativeOutcome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StarterBuildStallTest {
    @Test
    void retriesAnAdmittedIntentWithoutRewritingTheJournalAndNeverRetriesUncertainWrites() {
        var gate = new StarterBuildStall.WriteGate();
        assertFalse(gate.ready());
        assertThrows(IllegalStateException.class, gate::enter);
        gate.saving();
        assertThrows(IllegalStateException.class, gate::saving);
        gate.confirmed();
        for (int i = 0; i < 3; i++) {
            assertTrue(gate.ready());
            assertThrows(IllegalStateException.class, gate::saving);
            gate.enter();
            assertFalse(gate.ready());
            assertThrows(IllegalStateException.class, gate::enter);
            gate.outcome(NativeOutcome.NO_EFFECT);
        }
        gate.enter();
        gate.outcome(NativeOutcome.APPLIED);
        assertFalse(gate.ready());
        gate.saving();
        gate.confirmed();
        gate.enter();
        gate.outcome(NativeOutcome.UNCERTAIN);
        assertFalse(gate.ready());
        assertThrows(IllegalStateException.class, gate::enter);
        assertThrows(IllegalStateException.class, gate::saving);
    }

    @Test
    void leavesTimeForTemporaryObstructionButCannotRetryForever() {
        var stall = new StarterBuildStall();
        for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
            assertFalse(stall.exhausted(), "premature halt at " + attempt);
        }
        assertTrue(stall.exhausted());
        assertTrue(stall.exhausted());
    }

    @Test
    void actualProgressGrantsTheNextPlacementAFreshWindow() {
        var stall = new StarterBuildStall();
        for (int leg = 0; leg < 3; leg++) {
            for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
                assertFalse(stall.exhausted());
            }
            stall.progressed();
        }
        for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
            assertFalse(stall.exhausted());
        }
        assertTrue(stall.exhausted());
    }
}
