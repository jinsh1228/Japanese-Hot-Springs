package net.createhotsprings.river;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntBinaryOperator;

import net.createhotsprings.river.HotRiverPlan.Column;
import net.createhotsprings.river.HotRiverPlan.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Ponds of ordinary water on the hills that a hot river cuts through. The river would run out of the ground below them and leave their water
 * standing in the air, so they are filled up round it: the ground rises from the bank of the river to the old water line, where what is left of a
 * greater pond has its new shore. The sea and the rivers at its height stay as they are.
 *
 * <p>Every column is decided by the plan and by the terrain as the generator makes it, so it does not matter which chunk comes first.
 */
public final class RiverPonds {
    /** No ordinary water above the sea in a column. */
    public static final int DRY = Integer.MIN_VALUE;
    /** How far from the river a pond is filled up. */
    public static final int REACH = 12;
    /** So far the ground stays at the height of the river. */
    private static final int BANK = 2;
    /** Earth over deeper water. */
    private static final int THICK = 6;
    /** How far from the river a puddle is filled up, and how far one may reach over the edge of the chunk it was made in. */
    private static final int PUDDLE = 6;
    private static final int OVER = 4;

    private RiverPonds() { }

    /** Fills up the ponds in the chunk's part. It goes before the river is dug. */
    public static boolean fill(WorldGenLevel level, ChunkPos chunk) {
        if (!(level instanceof WorldGenRegion)) {
            return false;
        }
        var near = new ArrayList<Column>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                var beside = new ChunkPos(chunk.x + dx, chunk.z + dz);
                near.addAll(HotRivers.plan(level.getLevel(), beside).columns(beside));
            }
        }
        // These height maps keep the terrain as it was made, whatever has been built or filled up in the chunk since.
        return fill(level, chunk, near, (x, z) -> {
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1;
            return top >= level.getSeaLevel() && top >= level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) ? top : DRY;
        });
    }

    /** The highest water of the columns of a chunk that lie in a pond above the sea. */
    private static List<BlockPos> ponds(LevelAccessor level, ChunkPos chunk) {
        var found = new ArrayList<BlockPos>();
        for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
            for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
                var pos = water(level, x, z);
                if (pos != null) {
                    found.add(pos);
                }
            }
        }
        return found;
    }

    /** The highest block of water above the sea in a column, under ice as well, or null where it is dry. */
    private static BlockPos water(LevelAccessor level, int x, int z) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        if (top < level.getSeaLevel()) {
            return null;
        }
        var pos = new BlockPos(x, Overgrowth.ground(level, x, z, top), z);
        if (level.getBlockState(pos).is(Blocks.ICE)) {
            pos = pos.below();
        }
        return pos.getY() >= level.getSeaLevel() && level.getBlockState(pos).is(Blocks.WATER) ? pos : null;
    }

    /**
     * Fills up the ponds in the chunk's part.
     *
     * @param near the columns of the rivers in the chunk and round it
     * @param pond the highest block of the ordinary water that the terrain has in a column, or {@link #DRY}
     */
    public static boolean fill(LevelAccessor level, ChunkPos chunk, List<Column> near, IntBinaryOperator pond) {
        boolean changed = puddles(level, chunk, near, pond);
        var cuts = new ArrayList<Cut>();
        int fromX = chunk.getMinBlockX() - REACH;
        int fromZ = chunk.getMinBlockZ() - REACH;
        for (var column : near) {
            if (column.kind() == Kind.BANK && !column.lip() || column.x() < fromX || column.z() < fromZ
                || column.x() > fromX + 15 + 2 * REACH || column.z() > fromZ + 15 + 2 * REACH) {
                continue;
            }
            int water = pond.applyAsInt(column.x(), column.z());
            if (water != DRY && water >= column.surface()) {
                cuts.add(new Cut(column, water));
            }
        }
        if (cuts.isEmpty()) {
            return changed;
        }
        var open = new HashSet<Long>();
        for (var pos : ponds(level, chunk)) {
            var cut = nearest(cuts, pos.getX(), pos.getZ(), pos.getY());
            if (cut != null) {
                double away = Math.sqrt(distance(cut.column(), pos.getX(), pos.getZ()));
                int river = cut.column().surface();
                double share = Math.clamp((away - BANK) / (REACH - 1 - BANK), 0, 1);
                column(level, pos, river + (int) Math.ceil((pos.getY() - river) * share));
                open.add(ChunkPos.asLong(pos.getX(), pos.getZ()));
            }
        }
        for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
            for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
                var cut = open.contains(ChunkPos.asLong(x, z)) ? null : nearest(cuts, x, z, DRY);
                if (cut != null) {
                    close(level, x, z, cut.column().surface() - 1, cut.water());
                }
            }
        }
        return true;
    }

    /**
     * Fills up level with their shore the puddles beside the river that are no part of the terrain: some biomes, of other mods too, are given
     * small ponds before a river is dug. One reaches a few blocks into the chunks next door, which may have been finished before.
     */
    private static boolean puddles(LevelAccessor level, ChunkPos chunk, List<Column> near, IntBinaryOperator pond) {
        int size = 16 + 2 * OVER;
        int fromX = chunk.getMinBlockX() - OVER;
        int fromZ = chunk.getMinBlockZ() - OVER;
        // The nearest column of the river to each that it is near enough to.
        var rivers = new Column[size * size];
        var least = new int[size * size];
        boolean any = false;
        for (var column : near) {
            if (column.kind() == Kind.BANK && !column.lip()) {
                continue;
            }
            for (int i = Math.max(0, column.x() - PUDDLE - fromX); i <= Math.min(size - 1, column.x() + PUDDLE - fromX); i++) {
                for (int j = Math.max(0, column.z() - PUDDLE - fromZ); j <= Math.min(size - 1, column.z() + PUDDLE - fromZ); j++) {
                    int distance = distance(column, fromX + i, fromZ + j);
                    int at = i * size + j;
                    if (distance <= PUDDLE * PUDDLE && (rivers[at] == null || distance < least[at])) {
                        rivers[at] = column;
                        least[at] = distance;
                        any = true;
                    }
                }
            }
        }
        if (!any) {
            return false;
        }
        var queue = new ArrayDeque<BlockPos>();
        var seen = new HashSet<Long>();
        for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
            for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
                puddle(level, x, z, rivers[(x - fromX) * size + z - fromZ], pond, seen, queue);
            }
        }
        boolean changed = !queue.isEmpty();
        while (!queue.isEmpty()) {
            var pos = queue.remove();
            column(level, pos, pos.getY());
            // A river dug in the chunk next door may have parted the puddle there.
            for (int k = 0; k < 25; k++) {
                int x = pos.getX() + k / 5 - 2;
                int z = pos.getZ() + k % 5 - 2;
                if (x >= fromX && z >= fromZ && x < fromX + size && z < fromZ + size) {
                    puddle(level, x, z, rivers[(x - fromX) * size + z - fromZ], pond, seen, queue);
                }
            }
        }
        return changed;
    }

    private static void puddle(LevelAccessor level, int x, int z, Column river, IntBinaryOperator pond, HashSet<Long> seen, ArrayDeque<BlockPos> queue) {
        if (river != null && seen.add(ChunkPos.asLong(x, z)) && pond.applyAsInt(x, z) == DRY) {
            var water = water(level, x, z);
            // One a little lower lies where the bank of the river is to be heaped up.
            if (water != null && water.getY() >= river.floor() - PUDDLE) {
                queue.add(water);
            }
        }
    }

    /** Where a river runs through a pond, and how high the pond stood there. */
    private record Cut(Column column, int water) { }

    /** The nearest cut within reach through a pond of a height, or of any height for {@link #DRY}. */
    private static Cut nearest(List<Cut> cuts, int x, int z, int water) {
        Cut nearest = null;
        int least = REACH * REACH + 1;
        for (var cut : cuts) {
            int distance = distance(cut.column(), x, z);
            if (distance < least && (water == DRY || cut.water() == water)) {
                least = distance;
                nearest = cut;
            }
        }
        return nearest;
    }

    /** The water of a pond goes on under the rock beside it. Closed up there, it does not run out into what was the pond. */
    private static void close(LevelAccessor level, int x, int z, int from, int to) {
        for (int y = from; y <= to; y++) {
            var pos = new BlockPos(x, y, z);
            if (level.getBlockState(pos).is(Blocks.WATER)) {
                HotRivers.set(level, pos, Blocks.STONE.defaultBlockState());
            }
        }
    }

    private static int distance(Column column, int x, int z) {
        int dx = column.x() - x;
        int dz = column.z() - z;
        return dx * dx + dz * dz;
    }

    /** Takes the water of a column away and leads its ground up to a height, if it does not reach there. */
    private static void column(LevelAccessor level, BlockPos water, int height) {
        int bed = water.getY();
        while (bed > level.getMinBuildHeight() + 1 && !level.getBlockState(water.atY(bed)).getFluidState().isEmpty()) {
            bed--;
        }
        for (int y = water.getY() + 2; y > Math.max(bed, height); y--) {
            var state = level.getBlockState(water.atY(y));
            if (!state.isAir() && (y <= water.getY() || state.is(Blocks.ICE) || state.is(Blocks.SNOW) || state.is(Blocks.LILY_PAD))) {
                HotRivers.set(level, water.atY(y), Blocks.AIR.defaultBlockState());
            }
        }
        // The bottom of some puddles is laid with cobblestone, which would show in the bank.
        for (int y = bed; y > bed - 3 && level.getBlockState(water.atY(y)).is(Blocks.COBBLESTONE); y--) {
            HotRivers.set(level, water.atY(y), Blocks.DIRT.defaultBlockState());
        }
        var ground = level.getBlockState(water.atY(bed));
        boolean rock = ground.is(BlockTags.BASE_STONE_OVERWORLD);
        boolean sand = ground.is(BlockTags.SAND) && !level.getBiome(water).value().hasPrecipitation();
        BlockState fill = rock ? ground : (sand ? ground.is(Blocks.RED_SAND) ? Blocks.RED_SANDSTONE : Blocks.SANDSTONE : Blocks.DIRT).defaultBlockState();
        BlockState skin = rock || sand ? ground : Blocks.GRASS_BLOCK.defaultBlockState();
        for (int y = Math.max(bed + 1, height - THICK); y < height; y++) {
            HotRivers.set(level, water.atY(y), fill);
        }
        if (height > bed || ground.is(Blocks.DIRT)) {
            HotRivers.set(level, water.atY(Math.max(bed, height)), skin);
        }
    }
}
