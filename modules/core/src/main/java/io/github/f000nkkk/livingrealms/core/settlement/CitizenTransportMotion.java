package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/**
 * Owner-confined, one flat transport step. Uses the shared corridor table;
 * logical position changes only at final arrival. Host validates every sample,
 * including its return corridor, and reconciles failed native publication.
 */
public final class CitizenTransportMotion implements AutoCloseable {
    public enum Status { MOVING, ARRIVED, INTERRUPTED, COMMIT_UNCERTAIN, COMMITTED_NEEDS_PROJECTION }

    public interface Driver {
        boolean valid(CitizenStepMotion motion, int tick);
        boolean commit(CitizenStepMotion motion);
        void publish(CitizenStepMotion.Sample sample);
        /** Stop the visual and attempt safe restoration to the authoritative rest.
         * Never force a blocked corridor or discard the resident. */
        void interrupted(CitizenStepMotion motion);
        void arrived(CitizenStepMotion motion);
    }

    private final Thread owner = Thread.currentThread();
    private final CitizenMotionReservations reservations;
    private final CitizenMotionReservations.Lease lease;
    private final Driver driver;
    private int tick;
    private Status status = Status.MOVING;

    private CitizenTransportMotion(CitizenMotionReservations reservations,
            CitizenMotionReservations.Lease lease, Driver driver) {
        this.reservations = reservations;
        this.lease = lease;
        this.driver = driver;
    }

    public static Optional<CitizenTransportMotion> begin(CitizenMotionReservations reservations,
            UUID resident, NamespacedId dimension, CitizenStepMotion motion, Driver driver) {
        requireNonNull(reservations);
        requireNonNull(driver);
        requireNonNull(motion);
        if (motion.scaffold() || motion.terrain() || !driver.valid(motion, 0)) return Optional.empty();
        return reservations.acquire(resident, dimension, motion).ok().toOptional()
                .map(lease -> new CitizenTransportMotion(reservations, lease, driver));
    }

    public Status advance() {
        checkOwner();
        if (status != Status.MOVING) return status;
        var motion = lease.motion();
        boolean commitStarted = false;
        try {
            if (!driver.valid(motion, tick)) {
                interrupt();
                return status;
            }
            var sample = motion.sample(tick + 1).ok().toOptional().orElseThrow();
            if (sample.arrived()) {
                commitStarted = true;
                status = Status.COMMIT_UNCERTAIN;
                if (!driver.commit(motion)) {
                    interrupt();
                    return status;
                }
                status = Status.COMMITTED_NEEDS_PROJECTION;
            }
            driver.publish(sample);
            tick++;
            if (sample.arrived()) {
                driver.arrived(motion);
                status = Status.ARRIVED;
            }
            return status;
        } catch (RuntimeException | Error failure) {
            if (!commitStarted && status == Status.MOVING) {
                try {
                    interrupt();
                } catch (RuntimeException | Error recoveryFailure) {
                    if (failure != recoveryFailure) failure.addSuppressed(recoveryFailure);
                }
            }
            throw failure;
        } finally {
            if (commitStarted && status != Status.INTERRUPTED) reservations.release(lease);
        }
    }

    private void interrupt() {
        status = Status.INTERRUPTED;
        try {
            driver.interrupted(lease.motion());
        } finally {
            reservations.release(lease);
        }
    }

    public Status status() {
        checkOwner();
        return status;
    }

    @Override public void close() {
        checkOwner();
        if (status == Status.MOVING) interrupt();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Transport motion belongs to another thread");
    }
}
