package io.github.f000nkkk.livingrealms.core.knowledge;

import java.nio.file.Path;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/**
 * An isolated encoded checkpoint. Capture on the repository owner, then transfer to
 * a file worker. No live sample, scope, column or mutable byte view escapes.
 * The reservation accounts for retained payload bytes, not encoder scratch or heap overhead.
 */
public final class KnowledgeArchiveSnapshot implements AutoCloseable {

    private final MemoryReservation reservation;
    private byte[] bytes;

    private KnowledgeArchiveSnapshot(MemoryReservation reservation, byte[] bytes) {
        this.reservation = reservation;
        this.bytes = bytes;
    }

    public static Result<KnowledgeArchiveSnapshot, KnowledgeArchiveCodec.ArchiveError> capture(
            SampleRepository repository, MemoryBudget budget) {
        requireNonNull(repository);
        requireNonNull(budget);
        return KnowledgeArchiveCodec.encodedSize(repository).andThen(size ->
                budget.reserve(size).mapErr(error -> KnowledgeArchiveCodec.ArchiveError.MEMORY_CAPACITY)
                        .andThen(reservation -> encode(reservation, () -> KnowledgeArchiveCodec.encode(repository))));
    }

    static Result<KnowledgeArchiveSnapshot, KnowledgeArchiveCodec.ArchiveError> encode(
            MemoryReservation reservation, Supplier<Result<byte[], KnowledgeArchiveCodec.ArchiveError>> encoder) {
        boolean retained = false;
        try {
            var result = encoder.get().map(bytes -> new KnowledgeArchiveSnapshot(reservation, bytes));
            retained = result.isOk();
            return result;
        } finally {
            if (!retained) {
                reservation.close();
            }
        }
    }

    public long byteSize() {
        return reservation.bytes();
    }

    /** Serialize write and close so a payload is never uncharged while in use. */
    public synchronized Result<Unit, KnowledgeArchiveFile.Failure> write(Path path) {
        requireNonNull(path);
        if (bytes == null) {
            return err(KnowledgeArchiveFile.FileError.CLOSED);
        }
        return KnowledgeArchiveFile.replace(path, bytes);
    }

    @Override
    public synchronized void close() {
        bytes = null;
        reservation.close();
    }
}
