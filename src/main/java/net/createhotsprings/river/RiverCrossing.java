package net.createhotsprings.river;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

import net.createhotsprings.registry.HSAttachments;
import net.createhotsprings.registry.HSBlocks;
import net.createhotsprings.river.HotRiverPlan.Column;
import net.createhotsprings.river.HotRiverPlan.Kind;
import net.createhotsprings.town.OnsenTown;
import net.createhotsprings.town.TownLand;
import net.createhotsprings.town.TownRiver;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.ScatteredFeaturePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.StrongholdStructure;

/**
 * Hot rivers, onsen towns and the structures of other makers. A river runs on whatever is built on its way: buildings that would stand in its water are left
 * out before anything is generated, streets cross it on a low bridge, and what is dug underground is closed again where it meets the bed.
 */
public final class RiverCrossing {
    private RiverCrossing() { }

    /** Whether a structure lies in the ground, where it neither stops a river nor is given up for one. */
    public static boolean buried(Structure structure) {
        return structure instanceof StrongholdStructure || switch (structure.step()) {
            case UNDERGROUND_STRUCTURES, UNDERGROUND_ORES, UNDERGROUND_DECORATION, STRONGHOLDS -> true;
            default -> false;
        };
    }

    /** Whether a piece is a street, laid over the ground block by block. */
    public static boolean street(StructurePiece piece) {
        return piece instanceof PoolElementStructurePiece pool && pool.getElement().getProjection() == StructureTemplatePool.Projection.TERRAIN_MATCHING;
    }

    /**
     * Gives up a structure, be it a whole village, any part of which would stand in an onsen town. Out of others takes the buildings that would
     * stand in a hot river, or gives them up too when they cannot do without those.
     */
    public static StructureStart clear(ServerLevel level, StructureStart start) {
        if (!start.isValid() || !level.dimension().equals(Level.OVERWORLD) || buried(start.getStructure()) || start.getStructure() instanceof OnsenTown) {
            return start;
        }
        var pieces = start.getPieces();
        if (inTown(pieces, TownLand.near(level, start.getBoundingBox()))) {
            return StructureStart.INVALID_START;
        }
        var kept = clear(pieces, box -> inWater(level, box));
        return kept.size() == pieces.size() ? start : kept.isEmpty() ? StructureStart.INVALID_START
            : new StructureStart(start.getStructure(), start.getChunkPos(), start.getReferences(), new PiecesContainer(kept));
    }

    /** Whether any part of a structure would stand on the ground of a town. */
    public static boolean inTown(List<StructurePiece> pieces, List<TownLand> towns) {
        return towns.stream().anyMatch(town -> pieces.stream().anyMatch(piece -> town.covers(footprint(piece))));
    }

    /** Whether some place stands in a river. */
    public interface Wet {
        boolean test(BoundingBox box);
    }

    /** The least number of houses that still make a village without its middle. */
    private static final int LEAST_HOUSES = 3;

    /**
     * The pieces that stay. A village does without the houses that would stand in the water, be it the one in its middle. Anything else is given up
     * when its first piece, or one that others hang on to, would stand there.
     */
    public static List<StructurePiece> clear(List<StructurePiece> pieces, Wet wet) {
        var drowned = new ArrayList<StructurePiece>();
        boolean village = pieces.stream().anyMatch(RiverCrossing::street);
        for (var piece : pieces) {
            if (street(piece) || !wet.test(footprint(piece))) {
                continue;
            }
            boolean spared = village || piece != pieces.getFirst() && piece instanceof PoolElementStructurePiece pool && pool.getJunctions().size() < 2;
            if (!spared) {
                return List.of();
            }
            drowned.add(piece);
        }
        if (drowned.isEmpty()) {
            return pieces;
        }
        // Whoever lives in a house goes with it.
        var kept = pieces.stream().filter(piece -> piece == pieces.getFirst() && !drowned.contains(piece) || street(piece) || drowned.stream().noneMatch(house -> house == piece
            || house.getBoundingBox().intersects(piece.getBoundingBox()))).toList();
        return drowned.contains(pieces.getFirst()) && kept.stream().filter(RiverCrossing::house).count() < LEAST_HOUSES ? List.of() : kept;
    }

    /** Whether a piece is a building or a field, and not a street or something no larger than a lamp or a villager. */
    private static boolean house(StructurePiece piece) {
        var box = piece.getBoundingBox();
        return !street(piece) && box.getXSpan() >= 5 && box.getZSpan() >= 5;
    }

    /** Where a piece will stand. Those that look for the ground only when they are built may be at any height until then. */
    private static BoundingBox footprint(StructurePiece piece) {
        var box = piece.getBoundingBox().inflatedBy(1);
        return piece instanceof ScatteredFeaturePiece || piece instanceof TemplateStructurePiece
            ? new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), Integer.MAX_VALUE, box.maxZ()) : box;
    }

    private static boolean inWater(ServerLevel level, BoundingBox box) {
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) {
            for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) {
                var chunk = new ChunkPos(x, z);
                for (var column : HotRivers.plan(level, chunk).columns(chunk)) {
                    if (inWater(column, box)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether a column of water or of its rim lies in or under a box. A river takes away all that is above it. */
    public static boolean inWater(Column column, BoundingBox box) {
        return (column.kind() != Kind.BANK || column.lip()) && box.intersects(column.x(), column.z(), column.x(), column.z())
            && box.maxY() >= column.floor();
    }

    /** Puts the river of a chunk in order again once the structures are built. */
    public static boolean mend(WorldGenLevel level, ChunkPos chunk) {
        var plan = HotRivers.plan(level.getLevel(), chunk);
        if (plan.columns(chunk).isEmpty()) {
            return false;
        }
        var structures = TownRiver.of(level, chunk);
        if (!structures.crossed()) {
            return false;
        }
        mend(level, chunk, plan, level.getChunk(chunk.x, chunk.z).getExistingDataOrNull(HSAttachments.STREAM.get()), structures,
            (x, z) -> level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1, (pos, laid) -> slab(level, pos, laid));
        return true;
    }

    /** What structures have built over the river of a chunk. */
    public interface Crossings {
        boolean street(int x, int z);

        /** The lowest block of a bridge or a trough of a town over a column, or {@link TownRiver#OPEN}. */
        default int lid(int x, int z) {
            return TownRiver.OPEN;
        }

        /** Whether something dug underground passes here. */
        boolean tunnel(int x, int z);

        boolean blocked(BlockPos pos);
    }

    /** What a street is led over the water on. */
    public interface Bridge {
        BlockState deck(BlockPos pos, BlockState laid);
    }

    /**
     * Restores the water, its bed and its rim where structures were built over them. Streets have been laid at the height of the {@code ground}
     * before the river was dug: they are lowered on to the banks and led over the water.
     */
    public static void mend(LevelAccessor level, ChunkPos chunk, HotRiverPlan plan, StreamChunk stream, Crossings crossings, IntBinaryOperator ground,
        Bridge bridge) {
        for (var column : plan.columns(chunk)) {
            boolean street = crossings.street(column.x(), column.z());
            if (!street && !crossings.tunnel(column.x(), column.z())) {
                continue;
            }
            int height = ground.applyAsInt(column.x(), column.z());
            if (column.kind() == Kind.WATER) {
                var water = stream == null ? null : stream.at(column.x(), column.z());
                if (water != null) {
                    water(level, column, plan, water, street, height, crossings.lid(column.x(), column.z()), bridge);
                }
            } else if (column.kind() == Kind.BANK) {
                var pos = new BlockPos(column.x(), column.surface(), column.z());
                if (!crossings.blocked(pos) && !crossings.blocked(pos.atY(height))) {
                    bank(level, column, street, height);
                }
            }
        }
    }

    /** Whether a block is the way itself, rather than the field beside it. */
    private static boolean paving(BlockState state) {
        return state.is(Blocks.DIRT_PATH) || state.blocksMotion() && !state.is(Blocks.FARMLAND) && !state.is(Blocks.DIRT);
    }

    private static void water(LevelAccessor level, Column column, HotRiverPlan plan, StreamChunk.Water water, boolean street, int height,
        int lid, Bridge bridge) {
        var pos = new BlockPos(column.x(), water.surface(), column.z());
        var laid = level.getBlockState(pos.atY(height));
        // Below the bed only the untouched ground is found, and in the bed its own stones.
        boolean way = street && (height > water.floor() ? paving(laid) : laid.is(Blocks.DIRT_PATH) || laid.is(Blocks.SMOOTH_SANDSTONE));
        int highest = Math.max(height + 1, level.getHeight(Heightmap.Types.WORLD_SURFACE, column.x(), column.z()) - 1);
        // The bridges and the troughs of a town stay over the water.
        highest = Math.min(highest, lid - 1);
        Overgrowth.dig(level, pos, highest, water.top(), Math.max(height + 1, water.top() + Overgrowth.HEADROOM));
        var floor = level.getBlockState(pos.atY(water.floor()));
        if (floor.getFluidState().isEmpty() && (!floor.blocksMotion() || floor.is(Blocks.DIRT_PATH) || street && height == water.floor())) {
            HotRivers.set(level, pos.atY(water.floor()), HotRivers.floor(column, plan));
        }
        for (int y = water.floor() + 1; y <= water.top(); y++) {
            if (!level.getBlockState(pos.atY(y)).is(HSBlocks.HOT_STREAM.get())) {
                HotRivers.set(level, pos.atY(y), water.state(y).orElseThrow());
            }
        }
        if (way && !water.falls()) {
            var deck = pos.above();
            HotRivers.set(level, deck, bridge.deck(deck, laid));
        }
    }

    private static void bank(LevelAccessor level, Column column, boolean street, int height) {
        var pos = new BlockPos(column.x(), height, column.z());
        var laid = level.getBlockState(pos);
        int target = Math.clamp(height, column.floor(), Math.max(column.floor(), column.cut()));
        if (street && height > target) {
            boolean way = paving(laid);
            HotRivers.set(level, pos.above(), Blocks.AIR.defaultBlockState());
            HotRivers.set(level, pos, Blocks.AIR.defaultBlockState());
            if (way && level.getBlockState(pos.atY(target)).getFluidState().isEmpty()) {
                HotRivers.set(level, pos.atY(target), laid);
            }
        } else if (street && height < target && (laid.is(Blocks.DIRT_PATH) || laid.is(Blocks.SMOOTH_SANDSTONE))) {
            HotRivers.set(level, pos, Blocks.DIRT.defaultBlockState());
            HotRivers.set(level, pos.atY(target), laid);
        }
        if (column.lip()) {
            for (int y = Math.min(target, column.surface()); y >= column.surface() - 2; y--) {
                var state = level.getBlockState(pos.atY(y));
                if (!state.blocksMotion() && !state.is(HSBlocks.HOT_STREAM.get())) {
                    HotRivers.set(level, pos.atY(y), Blocks.STONE.defaultBlockState());
                }
            }
        }
    }

    /** The planks or the stone that villages of the place are built of. */
    private static BlockState slab(WorldGenLevel level, BlockPos pos, BlockState laid) {
        var biome = level.getBiome(pos);
        return (laid.is(Blocks.SMOOTH_SANDSTONE) ? Blocks.SMOOTH_SANDSTONE_SLAB
            : biome.is(BiomeTags.IS_SAVANNA) ? Blocks.ACACIA_SLAB
            : biome.is(BiomeTags.IS_TAIGA) || biome.value().coldEnoughToSnow(pos) ? Blocks.SPRUCE_SLAB : Blocks.OAK_SLAB).defaultBlockState();
    }
}
