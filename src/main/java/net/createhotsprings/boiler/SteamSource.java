package net.createhotsprings.boiler;

/** The boiler of a Create fluid tank as the bath heaters on it see it (mixed into Create's boiler data). */
public interface SteamSource {
    /** The bath heaters attached to the tank. */
    int hotSprings$heaters();

    /**
     * Heat levels of the boiler that its engines leave over, by Create's own rule: the least of the heat under it, its size and its water supply.
     * A boiler heated without a flame has an eighth of a level, for bath heaters only if no engine is on it.
     */
    double hotSprings$free(int tankBlocks);

    /** Takes up to {@code wanted} levels for one tick. The heaters share evenly, and what one leaves is there for the others. */
    double hotSprings$draw(int tankBlocks, long now, double wanted);
}
