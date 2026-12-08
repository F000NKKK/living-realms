package io.github.f000nkkk.livingrealms.core.knowledge;

import java.nio.ByteBuffer;
import java.util.ArrayList;

import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Bounded LRKR v1 repository envelope. File I/O and provenance authorization are separate. */
public final class KnowledgeArchiveCodec {

    private static final int MAGIC = 0x4c524b52; // LRKR
    private static final int VERSION = 1;
    private static final int HEADER_BYTES = 3 * Integer.BYTES;
    private static final int FOOTER_BYTES = Integer.BYTES;
    static final int MIN_BYTES = HEADER_BYTES + FOOTER_BYTES;
    public static final int MAX_SAMPLES = 256;
    public static final int MAX_BYTES = 32 * 1024 * 1024;

    public enum ArchiveError {
        LENGTH, MAGIC, VERSION, CHECKSUM, LIMIT, INVALID_FRAME, DUPLICATE_ID, MEMORY_CAPACITY
    }

    private KnowledgeArchiveCodec() {}

    /** Measure the canonical envelope without allocating any encoded frame. */
    static Result<Integer, ArchiveError> encodedSize(SampleRepository repository) {
        var samples = repository.archiveSamples();
        if (samples.size() > MAX_SAMPLES) {
            return err(ArchiveError.LIMIT);
        }
        int bytes = MIN_BYTES;
        for (var sample : samples) {
            var size = SampleArchiveCodec.encodedSize(sample);
            if (!(size.ok() instanceof Some<Integer>(var frameBytes))) {
                return err(ArchiveError.INVALID_FRAME);
            }
            if (frameBytes > MAX_BYTES - bytes - Integer.BYTES) {
                return err(ArchiveError.LIMIT);
            }
            bytes += Integer.BYTES + frameBytes;
        }
        return ok(bytes);
    }

    public static Result<byte[], ArchiveError> encode(SampleRepository repository) {
        return encode(repository, MAX_BYTES);
    }

    /** A smaller aggregate ceiling may be imposed by the trusted storage caller. */
    static Result<byte[], ArchiveError> encode(SampleRepository repository, int byteLimit) {
        requireNonNull(repository);
        if (byteLimit < MIN_BYTES || byteLimit > MAX_BYTES) {
            throw new IllegalArgumentException("Invalid trusted archive byte limit");
        }
        var samples = repository.archiveSamples();
        if (samples.size() > MAX_SAMPLES) {
            return err(ArchiveError.LIMIT);
        }
        var frames = new ArrayList<byte[]>(samples.size());
        int bytes = MIN_BYTES;
        for (var sample : samples) {
            var encoded = SampleArchiveCodec.encode(sample);
            if (!(encoded.ok() instanceof Some<byte[]>(var frame))) {
                return err(ArchiveError.INVALID_FRAME);
            }
            if (frame.length > byteLimit - bytes - Integer.BYTES) {
                return err(ArchiveError.LIMIT);
            }
            bytes += Integer.BYTES + frame.length;
            frames.add(frame);
        }
        var output = ByteBuffer.allocate(bytes);
        output.putInt(MAGIC).putInt(VERSION).putInt(frames.size());
        for (var frame : frames) {
            output.putInt(frame.length).put(frame);
        }
        output.putInt(SampleArchiveCodec.checksum(output.array(), output.position()));
        return ok(output.array());
    }

    /**
     * Return a new repository only after every frame is validated and stored.
     * Caller owns successful output and must authenticate provenance before publishing it.
     * A failed decode leaves existing repositories and their reservations untouched.
     */
    public static Result<SampleRepository, ArchiveError> decode(byte[] bytes, MemoryBudget budget) {
        requireNonNull(budget);
        if (bytes == null || bytes.length < MIN_BYTES || bytes.length > MAX_BYTES) {
            return err(ArchiveError.LENGTH);
        }
        int payloadLength = bytes.length - FOOTER_BYTES;
        var input = ByteBuffer.wrap(bytes);
        if (input.getInt(payloadLength) != SampleArchiveCodec.checksum(bytes, payloadLength)) {
            return err(ArchiveError.CHECKSUM);
        }
        input.limit(payloadLength);
        if (input.getInt() != MAGIC) {
            return err(ArchiveError.MAGIC);
        }
        if (input.getInt() != VERSION) {
            return err(ArchiveError.VERSION);
        }
        int count = input.getInt();
        if (count < 0 || count > MAX_SAMPLES) {
            return err(ArchiveError.LIMIT);
        }

        var staged = SampleRepository.persistent();
        boolean retained = false;
        try {
            for (int i = 0; i < count; i++) {
                if (input.remaining() < Integer.BYTES) {
                    return err(ArchiveError.INVALID_FRAME);
                }
                int length = input.getInt();
                if (length <= 0 || length > SampleArchiveCodec.MAX_BYTES || length > input.remaining()) {
                    return err(ArchiveError.INVALID_FRAME);
                }
                var frame = new byte[length];
                input.get(frame);
                var decoded = SampleArchiveCodec.decode(frame, budget);
                if (!(decoded.ok() instanceof Some<BlockSample>(var sample))) {
                    return err(decoded.isErrAnd(error -> error == SampleArchiveCodec.ArchiveError.MEMORY_CAPACITY)
                            ? ArchiveError.MEMORY_CAPACITY : ArchiveError.INVALID_FRAME);
                }
                if (insert(staged, sample) instanceof Err<SpatialZone, ArchiveError>(var failure)) {
                    return err(failure);
                }
            }
            if (input.hasRemaining()) {
                return err(ArchiveError.INVALID_FRAME);
            }
            Result<SampleRepository, ArchiveError> result = ok(staged);
            retained = true;
            return result;
        } finally {
            if (!retained) {
                staged.close();
            }
        }
    }

    static Result<SpatialZone, ArchiveError> insert(SampleRepository repository, BlockSample sample) {
        boolean retained = false;
        try {
            var stored = repository.insertRestored(sample);
            retained = stored.isOk();
            return stored.mapErr(error -> error == SampleRepository.StoreError.STALE_REVISION
                    ? ArchiveError.DUPLICATE_ID : ArchiveError.LIMIT);
        } finally {
            if (!retained) {
                sample.close();
            }
        }
    }
}
