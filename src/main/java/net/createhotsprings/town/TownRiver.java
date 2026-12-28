package net.createhotsprings.town;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.createhotsprings.river.RiverCrossing;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What structures leave to a hot river in one chunk. The buildings that stand here keep clear of its water and it leaves them alone; it runs on
 * through streets and through what is dug underground ({@link RiverCrossing}). A town is planned round the river: the river digs its
 * bed between the streets and under the bridges, and the town only keeps the columns it has built on.
 */
public final class TownRiver implements RiverCrossing.Crossings {
    /** Nothing above the water of a column. */
    public static final int OPEN = Integer.MAX_VALUE;

    private final List<BoundingBox> boxes = new ArrayList<>();
    private final List<BoundingBox> streets = new ArrayList<>();
    private final List<BoundingBox> tunnels = new ArrayList<>();
    private final int minX;
    private final int minZ;
    private final boolean[] built = new boolean[256];
    /** The lowest block of a bridge or a trough over a column. */
    private final int[] lid = new int[256];
    private boolean town;

    private TownRiver(ChunkPos chunk) {
        minX = chunk.getMinBlockX();
        minZ = chunk.getMinBlockZ();
        Arrays.fill(lid, OPEN);
    }

    /** Reads the structures that reach into a chunk. Their starts are known before anything is built. */
    public static TownRiver of(WorldGenLevel level, ChunkPos chunk) {
        var river = new TownRiver(chunk);
        if (!(level instanceof WorldGenRegion region)) {
            return river;
        }
        for (var start : level.getLevel().structureManager().forWorldGenRegion(region).startsForStructure(chunk, structure -> true)) {
            boolean buried = RiverCrossing.buried(start.getStructure());
            for (var piece : start.getPieces()) {
                var box = piece.getBoundingBox();
                if (!box.intersects(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ())) {
                    continue;
                }
                switch (piece) {
                    case TownPieces.Ground ground -> {
                        river.town = true;
                        ground.leave(river);
                    }
                    case TownPieces.Flumes flumes -> flumes.leave(river);
                    case TownPieces.Building building -> river.boxes.add(box);
                    default -> {
                        if (buried) {
                            river.tunnels.add(box);
                        } else if (RiverCrossing.street(piece)) {
                            river.streets.add(box);
                        } else {
                            river.boxes.add(box.inflatedBy(1));
                        }
                    }
                }
            }
        }
        return river;
    }

    private int index(int x, int z) {
        return x < minX || z < minZ || x > minX + 15 || z > minZ + 15 ? -1 : x - minX << 4 | z - minZ;
    }

    void keep(int x, int z) {
        int i = index(x, z);
        if (i >= 0) {
            built[i] = true;
        }
    }

    void cover(int x, int z, int lowest) {
        int i = index(x, z);
        if (i >= 0) {
            lid[i] = Math.min(lid[i], lowest);
        }
    }

    /** Whether anything is built that the river runs through. */
    public boolean crossed() {
        return !streets.isEmpty() || !tunnels.isEmpty();
    }

    @Override
    public boolean street(int x, int z) {
        return streets.stream().anyMatch(box -> box.intersects(x, z, x, z));
    }

    @Override
    public boolean tunnel(int x, int z) {
        return tunnels.stream().anyMatch(box -> box.intersects(x, z, x, z));
    }

    /** Whether a building stands here. */
    @Override
    public boolean blocked(BlockPos pos) {
        return boxes.stream().anyMatch(box -> box.isInside(pos));
    }

    /** Whether a street or a plot of a town ends here above the bank. */
    public boolean built(int x, int z) {
        return built[index(x, z)];
    }

    @Override
    public int lid(int x, int z) {
        return lid[index(x, z)];
    }

    public boolean town() {
        return town;
    }

    /** Dressed stone for the banks of a river in a town. */
    public static BlockState quay(int x, int y, int z) {
        return TownPieces.wall(x, y, z);
    }
}
