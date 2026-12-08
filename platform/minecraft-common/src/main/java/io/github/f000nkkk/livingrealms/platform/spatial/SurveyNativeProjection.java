package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** One client-thread native projection, with one bounded conversion batch per tick. */
public final class SurveyNativeProjection<T> {

    @FunctionalInterface
    public interface Factory<T> {
        T create(int x, int y, int z, int argb);
    }

    private final Factory<T> factory;
    private final int[] buffer = new int[SurveyRenderInstances.BATCH_LIMIT * SurveyRenderInstances.INTS_PER_INSTANCE];
    private final ArrayList<T> prepared = new ArrayList<>();
    private Object generation;

    public SurveyNativeProjection(Factory<T> factory) {
        this.factory = requireNonNull(factory);
    }

    /**
     * Caller must validate live context before use. Native values belong to the
     * current cache generation only. No re-projection of an unchanged prefix.
     * The injected factory must not reenter the session or projection.
     */
    public void prepare(ClientSurveySession session, Cuboid visible) {
        requireNonNull(session);
        requireNonNull(visible);
        var progress = session.advanceCache(visible);
        if (progress.isErr()) {
            clear();
            return;
        }
        var identity = session.renderGeneration().toOptional().orElseThrow();
        if (generation != identity) {
            clear();
            generation = identity;
        }
        int start = prepared.size();
        if (start == progress.ok().toOptional().orElseThrow().markers()) {
            return;
        }
        var batch = session.copyRenderInstances(start, buffer).ok().toOptional().orElseThrow();
        var additions = new ArrayList<T>(batch.next() - start);
        for (int i = 0; i < batch.next() - start; i++) {
            int offset = i * SurveyRenderInstances.INTS_PER_INSTANCE;
            additions.add(requireNonNull(factory.create(buffer[offset], buffer[offset + 1],
                    buffer[offset + 2], buffer[offset + 3])));
        }
        prepared.addAll(additions);
    }

    /** Query only actually prepared values, never unprojected cells. */
    public boolean anyMatch(Predicate<T> predicate) {
        requireNonNull(predicate);
        for (int i = 0; i < prepared.size(); i++) {
            if (predicate.test(prepared.get(i))) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return prepared.size();
    }

    public T get(int index) {
        return prepared.get(index);
    }

    public void clear() {
        generation = null;
        prepared.clear();
    }
}
