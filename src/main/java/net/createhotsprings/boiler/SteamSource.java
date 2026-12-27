package net.createhotsprings.boiler;

import net.neoforged.neoforge.fluids.FluidStack;

/**
 * The boiler of a Create fluid tank as the bath heaters on it see it (mixed into Create's boiler data). While a heater is attached, what is
 * pumped into the tank stays there, instead of vanishing as steam, until a heater takes it out.
 */
public interface SteamSource {
    /** The most a boiler holds back for its heaters: little enough that a circulation does not empty the bath into the tank. */
    int LEAST_WATER = 1000;
    int WATER_PER_BLOCK = 250;
    int MOST_WATER = 4000;

    static int capacity(int tankBlocks) {
        return Math.clamp((long) WATER_PER_BLOCK * tankBlocks, LEAST_WATER, MOST_WATER);
    }

    /** The bath heaters attached to the tank. */
    int hotSprings$heaters();

    /** The water waiting in the tank, not to be changed. */
    FluidStack hotSprings$water();

    /**
     * Mixes water into the tank and returns how much went in: up to {@link #capacity}, or with {@code brimming} as much as the tank holds.
     * Anything that cannot go into a bath stays out.
     */
    int hotSprings$add(FluidStack water, boolean brimming, boolean simulate);

    /** Takes up to {@code amount} of the water out. */
    FluidStack hotSprings$take(int amount);

    /**
     * Heat levels that the engines on the boiler leave over: the least of the heat under it and its size, as long as there is water in it. A
     * tank too small for an engine still does for one level. A boiler heated without a flame has an eighth of a level, if no engine is on it.
     */
    double hotSprings$free(int tankBlocks);

    /** Takes up to {@code wanted} levels for one tick. The heaters share evenly, and what one leaves is there for the others. */
    double hotSprings$draw(int tankBlocks, long now, double wanted);
}
