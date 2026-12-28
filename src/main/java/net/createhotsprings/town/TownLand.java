package net.createhotsprings.town;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/**
 * The ground a town takes up, known before anything of it is generated, so that villages and other structures can leave it alone. A town is planned
 * from the seed and the noise only: planning it once more for a neighbour gives the very town that will stand there.
 */
public final class TownLand {
    /** What lies deeper than this under the ground of a town does not disturb it. */
    private static final int DEEP = 4;
    /** Towns remembered for a level. All pieces of a village, and the villages round a town, ask for the same few. */
    private static final int KEPT = 16;
    private static final Map<ServerLevel, Map<Site, Optional<TownLand>>> CACHE = new WeakHashMap<>();

    /** A place that towns of different kinds may be planned for. */
    private record Site(OnsenTown town, ChunkPos chunk) { }

    /** The height of the ground of the town in its columns. */
    private final Long2IntOpenHashMap columns = new Long2IntOpenHashMap();

    public TownLand(List<StructurePiece> pieces) {
        for (var piece : pieces) {
            switch (piece) {
                case TownPieces.Ground ground -> ground.land(columns);
                case TownPieces.Flumes flumes -> flumes.land(columns);
                default -> { }
            }
        }
    }

    /** Whether something that fills a box would stand on the ground of the town, over it or right under it. */
    public boolean covers(BoundingBox box) {
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                long at = ChunkPos.asLong(x, z);
                if (columns.containsKey(at) && box.maxY() >= columns.get(at) - DEEP) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The towns whose ground may reach into a box. */
    public static List<TownLand> near(ServerLevel level, BoundingBox box) {
        var towns = new ArrayList<TownLand>();
        var state = level.getChunkSource().getGeneratorState();
        int reach = TownGrid.RADIUS + 16;
        int fromX = box.minX() - reach >> 4;
        int fromZ = box.minZ() - reach >> 4;
        int toX = box.maxX() + reach >> 4;
        int toZ = box.maxZ() + reach >> 4;
        for (var set : state.possibleStructureSets()) {
            var structures = set.value().structures();
            if (structures.stream().noneMatch(entry -> entry.structure().value() instanceof OnsenTown)
                || !(set.value().placement() instanceof RandomSpreadStructurePlacement placement)) {
                continue;
            }
            int spacing = placement.spacing();
            for (int x = Math.floorDiv(fromX, spacing); x <= Math.floorDiv(toX, spacing); x++) {
                for (int z = Math.floorDiv(fromZ, spacing); z <= Math.floorDiv(toZ, spacing); z++) {
                    var chunk = placement.getPotentialStructureChunk(state.getLevelSeed(), x * spacing, z * spacing);
                    if (chunk.x < fromX || chunk.z < fromZ || chunk.x > toX || chunk.z > toZ || !placement.isStructureChunk(state, chunk.x, chunk.z)) {
                        continue;
                    }
                    // Of the towns of a set no more than one suits the ground, so it does not matter which is tried first.
                    for (var entry : structures) {
                        if (entry.structure().value() instanceof OnsenTown town) {
                            var land = land(level, town, chunk);
                            if (land.isPresent()) {
                                towns.add(land.get());
                                break;
                            }
                        }
                    }
                }
            }
        }
        return towns;
    }

    private static Optional<TownLand> land(ServerLevel level, OnsenTown town, ChunkPos chunk) {
        var key = new Site(town, chunk);
        Map<Site, Optional<TownLand>> cache;
        synchronized (CACHE) {
            cache = CACHE.computeIfAbsent(level, any -> new LinkedHashMap<>(16, .75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Site, Optional<TownLand>> eldest) {
                    return size() > KEPT;
                }
            });
        }
        synchronized (cache) {
            var known = cache.get(key);
            if (known != null) {
                return known;
            }
        }
        // Planned outside the lock, as it takes a while. Two threads that plan the same town come to the same result.
        var source = level.getChunkSource();
        var start = town.generate(level.registryAccess(), source.getGenerator(), source.getGenerator().getBiomeSource(), source.randomState(),
            level.getStructureManager(), source.getGeneratorState().getLevelSeed(), chunk, 0, level, town.biomes()::contains);
        var land = start.isValid() ? Optional.of(new TownLand(start.getPieces())) : Optional.<TownLand>empty();
        synchronized (cache) {
            cache.put(key, land);
        }
        return land;
    }
}
