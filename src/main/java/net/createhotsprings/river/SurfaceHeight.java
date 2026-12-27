package net.createhotsprings.river;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntBinaryOperator;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.createhotsprings.worldgen.TerrainDensity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * The height that the generator itself gives for a column, several times as fast. The generator works out the noise of four whole columns for every
 * answer. This finds the place roughly with a {@link TerrainSampler}, interpolates the noise as the generator does only from there down to the ground,
 * and keeps the noise for the next question. Near the sea, where water under the ground can decide, the generator has to be asked. Used by one thread.
 */
public final class SurfaceHeight {
    /** The answer where the generator has to be asked. */
    public static final int UNKNOWN = Integer.MIN_VALUE;
    /** How far above the rough height the ground is looked for. */
    private static final int ABOVE = 24;
    /** Lower ground than this above the sea is left to the generator. */
    private static final int CLEAR_OF_THE_SEA = 40;
    /** Columns that a thread keeps between its questions. */
    private static final int MOST_KEPT = 4096;
    private static final ThreadLocal<Kept> KEPT = new ThreadLocal<>();

    private final DensityFunction density;
    private final Map<DensityFunction, DensityFunction> caches;
    private final TerrainSampler rough;
    private final int width;
    private final int maxY;
    private final int least;

    /** What a thread keeps holds no level, which would stay in memory after its world was left. */
    private record Kept(WeakReference<RandomState> random, Optional<SurfaceHeight> heights) { }

    private SurfaceHeight(DensityFunction density, Map<DensityFunction, DensityFunction> caches, TerrainSampler rough, int width, int maxY,
        int least) {
        this.density = density;
        this.caches = caches;
        this.rough = rough;
        this.width = width;
        this.maxY = maxY;
        this.least = least;
    }

    /** The highest block of a column, water included. The calling thread keeps what it works out; not to be handed to another thread. */
    public static IntBinaryOperator here(ServerLevel level) {
        var generator = TerrainSampler.heights(level);
        var random = level.getChunkSource().randomState();
        if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise)) {
            return generator;
        }
        var kept = KEPT.get();
        if (kept == null || kept.random().get() != random) {
            var settings = noise.generatorSettings().value();
            kept = new Kept(new WeakReference<>(random), TerrainSampler.of(settings, random, level).flatMap(rough -> of(settings, random, level, rough)));
            KEPT.set(kept);
        }
        var heights = kept.heights();
        return heights.isEmpty() ? generator : (x, z) -> {
            int y = heights.get().find(x, z);
            return y == UNKNOWN ? generator.applyAsInt(x, z) : y;
        };
    }

    /** As {@link #here}, for a noise generator that has no level yet. Nothing where the density does not take our caches. */
    public static Optional<SurfaceHeight> of(NoiseGeneratorSettings settings, RandomState random, LevelHeightAccessor accessor, TerrainSampler rough) {
        var cells = settings.noiseSettings().clampToHeightAccessor(accessor);
        Map<DensityFunction, DensityFunction> caches = new HashMap<>();
        int first = Math.floorDiv(cells.minY(), cells.getCellHeight());
        int layers = cells.height() / cells.getCellHeight() + 2;
        return TerrainDensity.with(random, function -> caches.computeIfAbsent(function,
            marked -> cached(marked, cells.getCellWidth(), cells.getCellHeight(), first, layers)))
            .map(density -> new SurfaceHeight(density, caches, rough, cells.getCellWidth(), cells.minY() + cells.height(),
                settings.seaLevel() + CLEAR_OF_THE_SEA));
    }

    /** The highest block of a column, or {@link #UNKNOWN}. */
    public int find(int x, int z) {
        rough.trim();
        int west = Math.floorDiv(x, width) * width;
        int north = Math.floorDiv(z, width) * width;
        int highest = Math.max(Math.max(rough.applyAsInt(west, north), rough.applyAsInt(west + width, north)),
            Math.max(rough.applyAsInt(west, north + width), rough.applyAsInt(west + width, north + width)));
        if (highest >= least) {
            for (var cache : caches.values()) {
                if (cache instanceof Cells cells && cells.columns.size() > MOST_KEPT) {
                    cells.columns.clear();
                }
            }
            int y = Math.min(maxY - 1, highest + ABOVE);
            while (y < maxY - 1 && solid(x, y, z)) {
                y = Math.min(maxY - 1, y + 2 * ABOVE);
            }
            while (y >= least && !solid(x, y, z)) {
                y--;
            }
            if (y >= least) {
                return y;
            }
        }
        return UNKNOWN;
    }

    private boolean solid(int x, int y, int z) {
        return density.compute(new DensityFunction.SinglePointContext(x, y, z)) > 0;
    }

    private static DensityFunction cached(DensityFunction function, int width, int height, int first, int layers) {
        if (function instanceof DensityFunctions.MarkerOrMarked marker) {
            Object type = marker.type();
            String name = type instanceof StringRepresentable named ? named.getSerializedName() : "";
            return switch (name) {
                case "interpolated" -> new Cells(marker.wrapped(), width, height, first, layers);
                case "flat_cache" -> new Flat(marker.wrapped(), true);
                case "cache_2d" -> new Flat(marker.wrapped(), false);
                default -> marker.wrapped();
            };
        }
        return function;
    }

    /** Noise at the corners of the generator's cells, evened out between them in its order. */
    private static final class Cells implements DensityFunction.SimpleFunction {
        private final DensityFunction wrapped;
        private final int width;
        private final int height;
        private final int first;
        private final int layers;
        private final Long2ObjectOpenHashMap<double[]> columns = new Long2ObjectOpenHashMap<>();

        Cells(DensityFunction wrapped, int width, int height, int first, int layers) {
            this.wrapped = wrapped;
            this.width = width;
            this.height = height;
            this.first = first;
            this.layers = layers;
        }

        private double corner(int x, int layer, int z) {
            long key = ChunkPos.asLong(x, z);
            double[] column = columns.get(key);
            if (column == null) {
                column = new double[layers];
                Arrays.fill(column, Double.NaN);
                columns.put(key, column);
            }
            double value = column[layer - first];
            if (Double.isNaN(value)) {
                value = wrapped.compute(new SinglePointContext(x * width, layer * height, z * width));
                column[layer - first] = value;
            }
            return value;
        }

        private double edge(int x, int layer, int z, double share) {
            return Mth.lerp(share, corner(x, layer, z), corner(x, layer + 1, z));
        }

        @Override
        public double compute(FunctionContext context) {
            int x = Math.floorDiv(context.blockX(), width);
            int layer = Math.floorDiv(context.blockY(), height);
            int z = Math.floorDiv(context.blockZ(), width);
            double east = (context.blockX() - x * width) / (double) width;
            double up = (context.blockY() - layer * height) / (double) height;
            double south = (context.blockZ() - z * width) / (double) width;
            double near = edge(x, layer, z, up);
            double far = south == 0 ? near : edge(x, layer, z + 1, up);
            if (east > 0) {
                near = Mth.lerp(east, near, edge(x + 1, layer, z, up));
                far = south == 0 ? near : Mth.lerp(east, far, edge(x + 1, layer, z + 1, up));
            }
            return Mth.lerp(south, near, far);
        }

        @Override
        public double minValue() {
            return wrapped.minValue();
        }

        @Override
        public double maxValue() {
            return wrapped.maxValue();
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            return wrapped.codec();
        }
    }

    /** Remembers the last column. What the generator keeps for four by four blocks is asked for at their corner. */
    private static final class Flat implements DensityFunction.SimpleFunction {
        private final DensityFunction wrapped;
        private final boolean ground;
        private boolean filled;
        private int x;
        private int z;
        private double value;

        Flat(DensityFunction wrapped, boolean ground) {
            this.wrapped = wrapped;
            this.ground = ground;
        }

        @Override
        public double compute(FunctionContext context) {
            int column = ground ? context.blockX() >> 2 << 2 : context.blockX();
            int row = ground ? context.blockZ() >> 2 << 2 : context.blockZ();
            if (!filled || column != x || row != z) {
                x = column;
                z = row;
                value = wrapped.compute(ground ? new SinglePointContext(x, 0, z) : context);
                filled = true;
            }
            return value;
        }

        @Override
        public double minValue() {
            return wrapped.minValue();
        }

        @Override
        public double maxValue() {
            return wrapped.maxValue();
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            return wrapped.codec();
        }
    }
}
