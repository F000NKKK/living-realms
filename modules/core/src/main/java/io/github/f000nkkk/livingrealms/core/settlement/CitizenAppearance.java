package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Derived appearance, never separately persisted or chosen by the client. */
public record CitizenAppearance(CitizenGenetics.Genome genome, CitizenLifeProfile.Sex sex,
        CitizenLifeProfile.Stage stage, float scale) {

    public static final float MIN_ADULT_SCALE = 0.85F;
    public static final float MAX_ADULT_SCALE = 1.0F;

    public CitizenAppearance {
        requireNonNull(genome);
        requireNonNull(sex);
        requireNonNull(stage);
        if (!Float.isFinite(scale) || scale <= 0.0F || scale > MAX_ADULT_SCALE) {
            throw new IllegalArgumentException("Invalid citizen scale");
        }
    }

    /** Remain within the existing adult collision envelope at every age. */
    public static CitizenAppearance derive(CitizenGenetics.Genome genome, CitizenLifeProfile life, long day) {
        requireNonNull(genome);
        requireNonNull(life);
        float stature = MIN_ADULT_SCALE + (MAX_ADULT_SCALE - MIN_ADULT_SCALE)
                * genome.phenotype(CitizenGenetics.Locus.HEIGHT) / (CitizenGenetics.ALLELE_COUNT - 1);
        return new CitizenAppearance(genome, life.sex(), life.stage(day), stature * life.scale(day));
    }

    public int variant(CitizenGenetics.Locus locus) {
        return genome.phenotype(requireNonNull(locus));
    }
}
