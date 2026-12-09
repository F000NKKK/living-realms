package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/**
 * Owns an entire immutable-in-flight source prefix alongside a fenced device
 * generation. A backend may retain source bytes until the completion fence.
 * The callback must enqueue all references before returning; no deferred enqueue.
 */
public final class SurveyGpuFrameUpload<T> {

    public sealed interface Failure permits StagingRejected, DeviceRejected, PackingRejected {}
    public record StagingRejected(MemoryError cause) implements Failure {}
    public record DeviceRejected(SurveyGpuDeviceBuffer.Failure cause) implements Failure {}
    public record PackingRejected(SurveyGpuBatchEncoder.Error cause) implements Failure {}

    private final MemoryBudget stagingBudget;
    private final SurveyGpuDeviceBuffer<T> device;
    private final BiConsumer<T, ByteBuffer> upload;
    private SurveyGpuStaging staging;

    public SurveyGpuFrameUpload(MemoryBudget stagingBudget, SurveyGpuDeviceBuffer<T> device,
            BiConsumer<T, ByteBuffer> upload) {
        this.stagingBudget = requireNonNull(stagingBudget);
        this.device = requireNonNull(device);
        this.upload = requireNonNull(upload);
    }

    public Result<Integer, Failure> submit(int[] source, int count, BlockPoint anchor,
            SurveyGpuBatchEncoder.Visibility visibility) {
        // Owner check precedes allocation or any access to confined staging memory.
        var state = device.state();
        if (state == SurveyGpuDeviceBuffer.State.RETIRING) {
            return err(new DeviceRejected(SurveyGpuDeviceBuffer.Admission.RETIRING));
        }
        if (state == SurveyGpuDeviceBuffer.State.QUARANTINED) {
            return err(new DeviceRejected(SurveyGpuDeviceBuffer.Admission.QUARANTINED));
        }
        if (staging == null) {
            var created = SurveyGpuStaging.createFrame(stagingBudget);
            if (created.isErr()) {
                return err(new StagingRejected(created.err().toOptional().orElseThrow()));
            }
            staging = created.ok().toOptional().orElseThrow();
        }
        var result = device.submitResult(handle -> staging.packFrame(source, count, anchor, visibility,
                bytes -> upload.accept(handle, bytes)));
        if (device.state() == SurveyGpuDeviceBuffer.State.EMPTY) {
            releaseStaging();
        }
        return result.<Failure>mapErr(DeviceRejected::new)
                .andThen(packed -> packed.<Failure>mapErr(PackingRejected::new));
    }

    public void retire() {
        device.retire();
    }

    /** Release the source only after the device confirms no outstanding reference. */
    public boolean poll() {
        if (!device.poll()) {
            return false;
        }
        releaseStaging();
        return true;
    }

    public SurveyGpuDeviceBuffer.State state() {
        return device.state();
    }

    private void releaseStaging() {
        if (staging != null) {
            staging.close();
            staging = null;
        }
    }
}
