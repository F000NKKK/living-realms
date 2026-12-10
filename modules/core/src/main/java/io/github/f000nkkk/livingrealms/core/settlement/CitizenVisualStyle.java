package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Packed bounded visual catalog key. No native texture or logical state is owned here. */
public final class CitizenVisualStyle {
    public static final int VARIANTS = 3;
    public static final int NO_STYLE = -1;
    private static final int BITS_PER_LAYER = 2;
    private static final int MASK = (1 << BITS_PER_LAYER) - 1;

    private CitizenVisualStyle() {}

    public enum Layer { SKIN, EYES, FACE, NOSE, EYEBROWS, LIPS, HAIR, SHIRT, TROUSERS, BOOTS, COAT, APRON }

    public static int derive(CitizenGenetics.Genome genome, UUID citizen,
            CitizenLifeProfile.Sex sex, CitizenLifeProfile.Stage stage) {
        return derive(genome, citizen, sex, stage, CitizenWardrobe.Context.UNKNOWN);
    }

    public static int derive(CitizenGenetics.Genome genome, UUID citizen,
            CitizenLifeProfile.Sex sex, CitizenLifeProfile.Stage stage, CitizenWardrobe.Context wardrobe) {
        requireNonNull(genome);
        requireNonNull(citizen);
        requireNonNull(sex);
        requireNonNull(stage);
        int identity = citizen.hashCode();
        int age = stage.ordinal();
        var outfit = CitizenWardrobe.select(wardrobe, stage);
        return pack(Layer.SKIN, genetic(genome, CitizenGenetics.Locus.SKIN))
                | pack(Layer.EYES, genetic(genome, CitizenGenetics.Locus.EYES))
                | pack(Layer.FACE, genetic(genome, CitizenGenetics.Locus.FACE))
                | pack(Layer.NOSE, genetic(genome, CitizenGenetics.Locus.NOSE))
                | pack(Layer.EYEBROWS, genetic(genome, CitizenGenetics.Locus.EYEBROWS))
                | pack(Layer.LIPS, genetic(genome, CitizenGenetics.Locus.LIPS))
                | pack(Layer.HAIR, (genome.phenotype(CitizenGenetics.Locus.HAIR) + sex.ordinal()) % VARIANTS)
                | pack(Layer.SHIRT, Math.floorMod(identity + age, VARIANTS))
                | pack(Layer.TROUSERS, Math.floorMod(Integer.rotateRight(identity, 8) + age, VARIANTS))
                | pack(Layer.BOOTS, Math.floorMod(Integer.rotateRight(identity, 16) + age, VARIANTS))
                | pack(Layer.COAT, outfit.coat())
                | pack(Layer.APRON, outfit.apron());
    }

    private static int genetic(CitizenGenetics.Genome genome, CitizenGenetics.Locus locus) {
        return genome.phenotype(locus) % VARIANTS;
    }

    private static int pack(Layer layer, int variant) {
        return variant << (layer.ordinal() * BITS_PER_LAYER);
    }

    public static int variant(int key, Layer layer) {
        int value = (key >>> (requireNonNull(layer).ordinal() * BITS_PER_LAYER)) & MASK;
        return value < VARIANTS ? value : 0;
    }
}
