package io.github.f000nkkk.livingrealms.core.ecs;

/** Outcomes of one completed structural command playback batch. */
public record StructuralCommandReport(int changed, int unchanged, int stale, int rejected) {

    public int processed() {
        return changed + unchanged + stale + rejected;
    }
}
