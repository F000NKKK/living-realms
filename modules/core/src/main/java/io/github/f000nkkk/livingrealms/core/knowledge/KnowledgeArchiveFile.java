package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Trusted world path. Owner-thread encode/decode and blocking I/O at lifecycle boundaries only. */
public final class KnowledgeArchiveFile {

    public sealed interface Failure permits FileError, CodecFailure {}

    public enum FileError implements Failure {
        IO, SIZE, CLOSED
    }

    public record CodecFailure(KnowledgeArchiveCodec.ArchiveError cause) implements Failure {
        public CodecFailure {
            requireNonNull(cause);
        }
    }

    private KnowledgeArchiveFile() {}

    /** Only an absent file maps to None. Corruption and I/O failure are explicit errors. */
    public static Result<Option<SampleRepository>, Failure> load(Path path, MemoryBudget budget) {
        requireNonNull(path);
        requireNonNull(budget);
        byte[] bytes;
        try (var input = Files.newInputStream(path)) {
            bytes = input.readNBytes(KnowledgeArchiveCodec.MAX_BYTES + 1);
        } catch (NoSuchFileException missing) {
            return ok(none());
        } catch (IOException failure) {
            return err(FileError.IO);
        }
        if (bytes.length > KnowledgeArchiveCodec.MAX_BYTES) {
            return err(FileError.SIZE);
        }
        return KnowledgeArchiveCodec.decode(bytes, budget)
                .map(repository -> some(repository)).<Failure>mapErr(CodecFailure::new);
    }

    /** Encode completely before opening a temporary file; refusal cannot replace prior data. */
    public static Result<Unit, Failure> save(Path path, SampleRepository repository) {
        requireNonNull(path);
        return KnowledgeArchiveCodec.encode(repository).<Failure>mapErr(CodecFailure::new)
                .andThen(bytes -> replace(path, bytes));
    }

    static Result<Unit, Failure> replace(Path path, byte[] bytes) {
        try {
            AtomicFile.replace(path, output -> output.write(bytes));
            return ok();
        } catch (IOException failure) {
            return err(FileError.IO);
        }
    }
}
