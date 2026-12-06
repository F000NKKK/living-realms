package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Worker-side lease acquisition; queued jobs do not pin snapshot memory. */
public final class SnapshotJobs {

    private SnapshotJobs() {
    }

    /**
     * Executes against the latest snapshot available when the callable starts.
     * Cancellation is not proof of reader quiescence. The callable closes its
     * lease only when it actually exits. Callbacks must not delegate lease use
     * to asynchronous work or retain the lease after returning.
     *
     * The executor must either accept the task or throw on rejection; silently
     * discarding executors cannot guarantee completion of the returned future.
     */
    public static <T> FutureTask<Option<T>> submitLatest(
            IntSnapshotPublisher publisher, Executor executor,
            Function<? super VersionedIntLease, ? extends T> work) {
        requireNonNull(publisher);
        requireNonNull(executor);
        requireNonNull(work);
        var task = new FutureTask<Option<T>>(() -> publisher.tryBorrow().match(lease -> {
            try (lease) {
                return some(work.apply(lease));
            }
        }, () -> none()));
        try {
            executor.execute(task);
            return task;
        } catch (RuntimeException | Error failure) {
            task.cancel(false);
            throw failure;
        }
    }
}
