package net.createhotsprings.river;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Leads the streets of villages over the hot rivers, after the structures are built and before anything grows. */
public class RiverMendingFeature extends Feature<NoneFeatureConfiguration> {
    public RiverMendingFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        return RiverCrossing.mend(context.level(), new ChunkPos(context.origin()));
    }
}
