package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.function.Consumer;
import java.util.function.Function;

/** Transactional ownership handoff: release the new resource if publication fails. */
final class SurveyMapTransfer {

    private SurveyMapTransfer() {}

    static <T, R> R retain(T resource, Function<T, R> publish, Consumer<T> release) {
        try {
            return publish.apply(resource);
        } catch (RuntimeException | Error failure) {
            try {
                release.accept(resource);
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != failure) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }
}
