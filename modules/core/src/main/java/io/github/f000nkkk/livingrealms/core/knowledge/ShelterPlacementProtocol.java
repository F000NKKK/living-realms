package io.github.f000nkkk.livingrealms.core.knowledge;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Owner-thread handshake for one exclusively owned placement journal path.
 * Events are trusted host acknowledgements, not requests to perform I/O.
 * The host must return async completions to the owner thread and keep all
 * competing mutations excluded until the corresponding durable outcome.
 * This protocol neither performs native writes nor establishes their durability.
 */
public final class ShelterPlacementProtocol {
    public enum Phase {
        JOURNAL_PENDING, READY, MUTATING, CHECKPOINT_PENDING, CLEAR_PENDING, QUARANTINED, RELEASED
    }

    public enum Event {
        JOURNAL_SAVED, START_MUTATION, ABORT_BEFORE_WRITE, NATIVE_NO_EFFECT,
        NATIVE_APPLIED, CHECKPOINT_SAVED, JOURNAL_REMOVED, UNCERTAIN
    }

    public enum Failure { WRONG_THREAD, BUSY, STALE_TICKET, INVALID_PHASE, QUARANTINED }

    /** Opaque in-process identity: even identical intents get different tickets. */
    public static final class Ticket {
        private final ShelterPlacementIntent intent;

        private Ticket(ShelterPlacementIntent intent) {
            this.intent = intent;
        }

        public ShelterPlacementIntent intent() {
            return intent;
        }
    }

    private final Thread owner = Thread.currentThread();
    private Ticket active;
    private Phase phase = Phase.RELEASED;

    /**
     * Host must first establish that the exclusive journal path has no
     * unresolved record. Startup recovery is not a new transaction.
     */
    public Result<Ticket, Failure> begin(ShelterPlacementIntent intent) {
        requireNonNull(intent);
        if (Thread.currentThread() != owner) {
            return err(Failure.WRONG_THREAD);
        }
        if (active != null) {
            return err(phase == Phase.QUARANTINED ? Failure.QUARANTINED : Failure.BUSY);
        }
        active = new Ticket(intent);
        phase = Phase.JOURNAL_PENDING;
        return ok(active);
    }

    /**
     * JOURNAL_SAVED confirms durable intent persistence.
     * START_MUTATION requires fresh native and logical admission, immediately
     * before the exclusive physical transaction.
     * NATIVE_NO_EFFECT requires a proven side-effect-free refusal.
     * CHECKPOINT_SAVED confirms durable world, inventory and logical progress.
     * JOURNAL_REMOVED confirms durable removal, not merely scheduling deletion.
     * Any ambiguous effect or persistence failure must signal UNCERTAIN.
     */
    public Result<Phase, Failure> acknowledge(Ticket ticket, Event event) {
        requireNonNull(ticket);
        requireNonNull(event);
        if (Thread.currentThread() != owner) {
            return err(Failure.WRONG_THREAD);
        }
        if (active != ticket) {
            return err(Failure.STALE_TICKET);
        }
        if (phase == Phase.QUARANTINED) {
            return err(Failure.QUARANTINED);
        }
        Result<Phase, Failure> transition = switch (event) {
            case JOURNAL_SAVED -> from(Phase.JOURNAL_PENDING, Phase.READY);
            case START_MUTATION -> from(Phase.READY, Phase.MUTATING);
            case ABORT_BEFORE_WRITE -> from(Phase.READY, Phase.CLEAR_PENDING);
            case NATIVE_NO_EFFECT -> from(Phase.MUTATING, Phase.CLEAR_PENDING);
            case NATIVE_APPLIED -> from(Phase.MUTATING, Phase.CHECKPOINT_PENDING);
            case CHECKPOINT_SAVED -> from(Phase.CHECKPOINT_PENDING, Phase.CLEAR_PENDING);
            case JOURNAL_REMOVED -> from(Phase.CLEAR_PENDING, Phase.RELEASED);
            case UNCERTAIN -> ok(Phase.QUARANTINED);
        };
        transition.inspect(next -> {
            phase = next;
            if (next == Phase.RELEASED) {
                active = null;
            }
        });
        return transition;
    }

    /** Read-only owner-thread admission check for the exact active ticket. */
    public Result<Phase, Failure> phase(Ticket ticket) {
        requireNonNull(ticket);
        if (Thread.currentThread() != owner) {
            return err(Failure.WRONG_THREAD);
        }
        if (active != ticket) {
            return err(Failure.STALE_TICKET);
        }
        return ok(phase);
    }

    private Result<Phase, Failure> from(Phase expected, Phase next) {
        return phase == expected ? ok(next) : err(Failure.INVALID_PHASE);
    }
}
