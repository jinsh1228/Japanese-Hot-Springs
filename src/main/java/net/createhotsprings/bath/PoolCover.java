package net.createhotsprings.bath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * The cells that lie in the water of natural pools and lakes, as the client knows them. Ordinary water that runs into a pool goes on running over its
 * bed, by the rules of the game, but it has mixed with the water of the pool, so none of it is to be seen there.
 */
public final class PoolCover {
    /** Whether a level is the one the player is in, not that of a server or of a Ponder scene. */
    public static Predicate<Level> shown = level -> false;
    /** Told of the cells of a chunk that have come under water or out of it. */
    public static Changed changed = (level, chunk, bottom, top) -> { };

    private static final int SIDE = 16;
    /** By chunk. Read by the threads that build the chunks. */
    private static final Map<Long, List<Part>> PARTS = new ConcurrentHashMap<>();

    private PoolCover() { }

    @FunctionalInterface
    public interface Changed {
        void accept(Level level, ChunkPos chunk, int bottom, int top);
    }

    /** What lies in one chunk of a pool: how many blocks of water there are below the top one, and that itself, by column. */
    private record Part(BlockPos vent, int bottom, int top, byte[] depths) {
        boolean same(Part other) {
            return top == other.top && Arrays.equals(depths, other.depths);
        }
    }

    public static boolean covers(BlockPos pos) {
        if (PARTS.isEmpty()) {
            return false;
        }
        var parts = PARTS.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (parts == null) {
            return false;
        }
        int column = column(pos.getX(), pos.getZ());
        for (var part : parts) {
            int down = part.top - pos.getY();
            if (down >= 0 && down < part.depths[column]) {
                return true;
            }
        }
        return false;
    }

    private static int column(int x, int z) {
        return (x & SIDE - 1) * SIDE + (z & SIDE - 1);
    }

    /** The pool of a vent has this shape now, with its water up to the block {@code top}. */
    public static void show(Level level, BlockPos vent, BathShape shape, int top) {
        var next = new HashMap<Long, Part>();
        for (var column : shape.columns()) {
            int bottom = shape.bottomY(column);
            int depth = Math.min(Byte.MAX_VALUE, top - bottom + 1);
            if (depth <= 0) {
                continue;
            }
            long chunk = ChunkPos.asLong(column.getX() >> 4, column.getZ() >> 4);
            var part = next.get(chunk);
            var depths = part == null ? new byte[SIDE * SIDE] : part.depths;
            depths[column(column.getX(), column.getZ())] = (byte) depth;
            next.put(chunk, new Part(vent, part == null ? bottom : Math.min(bottom, part.bottom), top, depths));
        }
        replace(level, vent, next);
    }

    public static void hide(Level level, BlockPos vent) {
        replace(level, vent, Map.of());
    }

    private static void replace(Level level, BlockPos vent, Map<Long, Part> next) {
        for (var chunk : PARTS.keySet()) {
            if (!next.containsKey(chunk)) {
                put(level, chunk, vent, null);
            }
        }
        next.forEach((chunk, part) -> put(level, chunk, vent, part));
    }

    private static void put(Level level, long chunk, BlockPos vent, Part part) {
        var parts = PARTS.getOrDefault(chunk, List.of());
        Part before = null;
        for (var each : parts) {
            if (each.vent.equals(vent)) {
                before = each;
            }
        }
        if (before == part || before != null && part != null && before.same(part)) {
            return;
        }
        var after = new ArrayList<>(parts);
        after.remove(before);
        if (part != null) {
            after.add(part);
        }
        if (after.isEmpty()) {
            PARTS.remove(chunk);
        } else {
            PARTS.put(chunk, List.copyOf(after));
        }
        int bottom = Math.min(before == null ? Integer.MAX_VALUE : before.bottom, part == null ? Integer.MAX_VALUE : part.bottom);
        int top = Math.max(before == null ? Integer.MIN_VALUE : before.top, part == null ? Integer.MIN_VALUE : part.top);
        changed.accept(level, new ChunkPos(chunk), bottom, top);
    }

    /** The player has left the level. */
    public static void clear() {
        PARTS.clear();
    }
}
