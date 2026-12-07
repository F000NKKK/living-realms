package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.BlockSample;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepository;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** One world-owned capture and storage service. Never exposes a live owned sample. */
public final class SampleCaptureService implements AutoCloseable {

    public sealed interface Failure permits CaptureFailure, StoreFailure {}

    public record CaptureFailure(SampleCaptureGate.Failure cause) implements Failure {
        public CaptureFailure {
            requireNonNull(cause);
        }
    }

    public record StoreFailure(SampleRepository.StoreError cause) implements Failure {
        public StoreFailure {
            requireNonNull(cause);
        }
    }

    private final Thread owner = Thread.currentThread();
    private final SampleCaptureGate gate;
    private final SampleRepository repository;
    private boolean closed;
    private boolean capturing;

    public SampleCaptureService(MemoryBudget budget, int maxBlocksPerCapture, int maxBlocksPerTick,
            int maxPalette, int maxSamples) {
        gate = new SampleCaptureGate(budget, maxBlocksPerCapture, maxBlocksPerTick, maxPalette);
        repository = new SampleRepository(maxSamples);
    }

    public void nextTick() {
        checkOpen();
        gate.nextTick();
    }

    /** Successful publication retains the new evidence; refusal closes only the new sample. */
    public Result<SpatialZone, Failure> capture(PlayerZoneAccess access, RealmZoneTargets.Target expected,
            Predicate<SpatialZone> visible, BlockSample.Reader reader) {
        checkOpen();
        capturing = true;
        try {
            return gate.capture(access, expected, visible, reader)
                    .<Failure>mapErr(CaptureFailure::new).andThen(this::publish);
        } finally {
            capturing = false;
        }
    }

    private Result<SpatialZone, Failure> publish(BlockSample sample) {
        boolean retained = false;
        try {
            var stored = repository.store(sample);
            retained = stored.isOk();
            return stored.<Failure>mapErr(StoreFailure::new);
        } finally {
            if (!retained) {
                sample.close();
            }
        }
    }

    @Override
    public void close() {
        checkIdle();
        if (closed) {
            return;
        }
        repository.close();
        closed = true;
    }

    private void checkOpen() {
        checkIdle();
        if (closed) {
            throw new IllegalStateException("Sample capture service is closed");
        }
    }

    private void checkIdle() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Sample capture service belongs to another thread");
        }
        if (capturing) {
            throw new IllegalStateException("Sample capture service cannot reenter");
        }
    }
}
