package io.github.f000nkkk.livingrealms.core.knowledge;

import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Owner-confined, one-flight persistence adapter for a single placement.
 * The worker receives only a detached request and a trusted persistence port.
 * The port must not access mutable Minecraft state or acknowledge durability
 * merely because a file write succeeded. No automatic retry or cancellation.
 */
public final class ShelterPlacementIo {
    @FunctionalInterface
    public interface Writer {
        ShelterPlacementDispatch.Persistence write(ShelterPlacementDispatch.Request request);
    }

    private final ShelterPlacementDispatch dispatch;
    private final Writer writer;
    private final SingleFlight<ShelterPlacementDispatch.Persistence> flight;
    private ShelterPlacementDispatch.Request outstanding;

    /** Host must retain exclusive ownership of the dispatch and its journal paths. */
    public ShelterPlacementIo(ShelterPlacementDispatch dispatch, Writer writer) {
        this(dispatch, writer, new SingleFlight<>());
    }

    ShelterPlacementIo(ShelterPlacementDispatch dispatch, Writer writer,
            SingleFlight<ShelterPlacementDispatch.Persistence> flight) {
        this.dispatch = requireNonNull(dispatch);
        this.writer = requireNonNull(writer);
        this.flight = requireNonNull(flight);
    }

    /**
     * Never wait on the owner tick. Observe one completion or submit at most
     * one new persistence request; the returned phase is an acknowledgement,
     * not the phase of a newly scheduled operation. Stop after RELEASED or
     * QUARANTINED. Native admission remains a separate owner-thread operation.
     */
    public Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> tick() {
        if (flight.isOccupied()) {
            return observe(false);
        }
        return dispatch.poll().map(request -> {
            request.inspect(this::submit);
            return none();
        });
    }

    /**
     * Begin or continue an orderly nonblocking stop. Once admitted, no more
     * native placements are allowed on this dispatch. An unsaved intent still
     * goes through persistence before being aborted; a known applied step
     * must complete its checkpoint and removal. Stop driving on RELEASED or
     * QUARANTINED; the latter requires independent reconciliation. The host
     * must retain exclusive resources until that terminal acknowledgement.
     */
    public Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> stopTick() {
        return dispatch.beginStop().andThen(phase -> switch (phase) {
            case READY -> dispatch.abortBeforeWrite().map(next -> some(next));
            case QUARANTINED -> ok(some(phase));
            default -> tick();
        });
    }

    /** Shutdown-only drain; never submits a new request or releases a hold on its own. */
    public Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> awaitPending() {
        return observe(true);
    }

    private void submit(ShelterPlacementDispatch.Request request) {
        outstanding = request;
        // Capture the port and immutable request, not the owner-confined adapter.
        var port = writer;
        try {
            // The owner checked the flight was empty; no other submitter exists.
            flight.submit(() -> port.write(request));
        } catch (RuntimeException | Error failure) {
            quarantine();
            throw failure;
        }
    }

    private Result<Option<ShelterPlacementProtocol.Phase>, ShelterWorkReservations.Failure> observe(boolean wait) {
        Option<ShelterPlacementDispatch.Persistence> result;
        try {
            result = wait ? flight.await() : flight.poll();
        } catch (RuntimeException | Error failure) {
            // SingleFlight clears the completed future before propagating a worker fault.
            // A foreign-thread access has no authority to alter the journal.
            if (Thread.currentThread() == owner) {
                quarantine();
            }
            throw failure;
        }
        if (result.isNone()) {
            return ok(none());
        }
        var request = outstanding;
        outstanding = null;
        return dispatch.complete(request, result.toOptional().orElseThrow()).map(phase -> some(phase));
    }

    private final Thread owner = Thread.currentThread();

    private void quarantine() {
        var request = outstanding;
        outstanding = null;
        dispatch.complete(request, ShelterPlacementDispatch.Persistence.UNCERTAIN)
                .ok().toOptional().orElseThrow();
    }
}
