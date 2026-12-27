package net.createhotsprings.river;

import java.util.PriorityQueue;
import java.util.function.IntBinaryOperator;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

/**
 * A hollow of the ground that a hot river has filled: the height of its water, and the ground under every column of it. The shore is the slope of
 * the hollow itself.
 */
record HollowLake(int level, Long2IntOpenHashMap bed, int minX, int minZ, int maxX, int maxZ) {
    /** The widest a hollow may be, in columns of water. A wider one is filled only as high as it stays within this. */
    static final int MOST_WATER = 3600;
    static final int LEAST_WATER = 90;
    static final int LEAST_DEPTH = 2;
    static final int MOST_DEPTH = 12;

    private record Column(int x, int z, int height) { }

    boolean water(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ && bed.containsKey(ChunkPos.asLong(x, z));
    }

    /** How far a place lies from the square round the water. */
    double from(int x, int z) {
        return Math.hypot(Math.max(0, Math.max(minX - x, x - maxX)), Math.max(0, Math.max(minZ - z, z - maxZ)));
    }

    /** The column of water nearest to a place, no further than {@code reach} along either axis, or null. */
    int[] nearest(int x, int z, int reach) {
        if (x < minX - reach || x > maxX + reach || z < minZ - reach || z > maxZ + reach) {
            return null;
        }
        int[] best = null;
        int closest = Integer.MAX_VALUE;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz < closest && water(x + dx, z + dz)) {
                    closest = dx * dx + dz * dz;
                    best = new int[] { x + dx, z + dz };
                }
            }
        }
        return best;
    }

    /**
     * Fills the ground round a place from its lowest column upward, no higher than {@code highest}. The water may not touch ground that is
     * {@code closed}. Nothing where the ground holds no lake worth the name, as on a slope.
     */
    static HollowLake fill(int x, int z, int highest, IntBinaryOperator ground, HotRiverPlan.Places closed) {
        var queue = new PriorityQueue<Column>((a, b) -> a.height != b.height ? Integer.compare(a.height, b.height)
            : a.x != b.x ? Integer.compare(a.x, b.x) : Integer.compare(a.z, b.z));
        var seen = new LongOpenHashSet();
        var wet = new Long2IntOpenHashMap();
        queue.add(new Column(x, z, ground.applyAsInt(x, z)));
        seen.add(ChunkPos.asLong(x, z));
        int filled = Integer.MIN_VALUE;
        int lowest = Integer.MAX_VALUE;
        int level = Integer.MIN_VALUE;
        while (!queue.isEmpty()) {
            var next = queue.peek();
            if (next.height > filled) {
                // Everything round the water so far stands at least this high, so it holds water up to here.
                if (next.height > highest || lowest != Integer.MAX_VALUE && next.height - lowest > MOST_DEPTH) {
                    break;
                }
                if (!wet.isEmpty()) {
                    level = next.height;
                }
                filled = next.height;
            }
            queue.poll();
            if (closed.test(next.x, next.z) || wet.size() >= MOST_WATER) {
                break;
            }
            wet.put(ChunkPos.asLong(next.x, next.z), next.height);
            lowest = Math.min(lowest, next.height);
            for (int side = 0; side < 4; side++) {
                int nx = next.x + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = next.z + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (seen.add(ChunkPos.asLong(nx, nz))) {
                    queue.add(new Column(nx, nz, ground.applyAsInt(nx, nz)));
                }
            }
        }
        if (level == Integer.MIN_VALUE) {
            return null;
        }
        // What was looked at while the water rose further stands above the last level that held.
        int surface = level;
        wet.values().removeIf((int height) -> height >= surface);
        return of(surface, connected(wet, x, z));
    }

    /** A lake over the beds of some columns, as far as they hang together with a place. Nothing where that is no lake worth the name. */
    static HollowLake over(int level, Long2IntOpenHashMap beds, int x, int z) {
        return of(level, connected(beds, x, z));
    }

    /** The part of the water that reaches the place. Lower ground beyond a pass was looked at too, and does not belong to it. */
    private static Long2IntOpenHashMap connected(Long2IntOpenHashMap wet, int x, int z) {
        var part = new Long2IntOpenHashMap();
        var open = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        long start = ChunkPos.asLong(x, z);
        if (wet.containsKey(start)) {
            part.put(start, wet.get(start));
            open.enqueue(start);
        }
        while (!open.isEmpty()) {
            long at = open.dequeueLong();
            for (int side = 0; side < 4; side++) {
                long next = ChunkPos.asLong(ChunkPos.getX(at) + (side == 0 ? 1 : side == 1 ? -1 : 0), ChunkPos.getZ(at) + (side == 2 ? 1 : side == 3 ? -1 : 0));
                if (wet.containsKey(next) && !part.containsKey(next)) {
                    part.put(next, wet.get(next));
                    open.enqueue(next);
                }
            }
        }
        return part;
    }

    private static HollowLake of(int level, Long2IntOpenHashMap bed) {
        if (bed.size() < LEAST_WATER || bed.values().intStream().min().orElse(level) > level - LEAST_DEPTH) {
            return null;
        }
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (long key : bed.keySet().toLongArray()) {
            minX = Math.min(minX, ChunkPos.getX(key));
            maxX = Math.max(maxX, ChunkPos.getX(key));
            minZ = Math.min(minZ, ChunkPos.getZ(key));
            maxZ = Math.max(maxZ, ChunkPos.getZ(key));
        }
        return new HollowLake(level, bed, minX, minZ, maxX, maxZ);
    }
}
