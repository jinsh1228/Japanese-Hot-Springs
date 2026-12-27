package net.createhotsprings.gametest;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntBinaryOperator;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.registry.HSBlocks;
import net.createhotsprings.river.HotRiverPlan;
import net.createhotsprings.river.HotRivers;
import net.createhotsprings.river.HotStreamBlock;
import net.createhotsprings.river.SurfaceHeight;
import net.createhotsprings.river.TerrainSampler;
import net.createhotsprings.spring.SpringRegion;
import net.createhotsprings.worldgen.AlpinePool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Hot rivers that run on past the edge of the square they rise in, and through hollows that they fill. */
@GameTestHolder(CreateHotSprings.MOD_ID)
@PrefixGameTestTemplate(false)
public class RiverOnwardGameTests {
    private static final int SIZE = HotRivers.REGION_CHUNKS * 16;
    private static final int SEA_LEVEL = 63;
    private static final AlpinePool.Site LAKE = new AlpinePool.Site(new BlockPos(90, 140, 190), 32, 27, 0.8, SpringRegion.PEAKS);

    /** A valley that falls to the east and reaches the sea well beyond the square. */
    private static int valley(int x, int z) {
        double height = 140 - Math.max(0, x - 120) * 0.13 + Math.abs(z - 190 - 18 * Math.sin(x / 30.0)) * 0.16;
        return x > 640 ? SEA_LEVEL - 1 : Math.max(SEA_LEVEL + 1, (int) Math.round(height));
    }

    /** The same valley with a bowl across it whose rim is lowest on the far side. */
    private static int bowl(int x, int z) {
        double from = Math.hypot(x - 240, z - 190 - 18 * Math.sin(8));
        int valley = valley(x, z);
        return from >= 34 ? valley : (int) Math.round(valley - 11 * (1 - from * from / (34 * 34)));
    }

    /** A valley that ends in a basin with walls too high to leave by. */
    private static int basin(int x, int z) {
        double from = Math.hypot(x - 280, z - 190);
        return (int) Math.round(from < 30 ? 96 + from * from / 90 : x < 250 ? Math.min(150, valley(x, z)) : Math.min(170, 106 + (from - 30) * 2));
    }

    private record Squares(HotRiverPlan west, HotRiverPlan east) {
        HotRiverPlan at(ChunkPos chunk) {
            return chunk.x < HotRivers.REGION_CHUNKS ? west : east;
        }
    }

    private static HotRiverPlan base(GameTestHelper h, int squareX, IntBinaryOperator ground, HotRiverPlan.Places wet) {
        var head = new HotRiverPlan.Head(LAKE.centre(), Optional.of(LAKE), BathExtrasGameTests.sulfur(h), 343.15, HotRiverPlan.LAKE_FLOW, SpringRegion.PEAKS);
        return HotRiverPlan.survey(4242, squareX * SIZE, 0, SIZE, ground, SEA_LEVEL, (x, z) -> 273.15, squareX == 0 ? List.of(LAKE) : List.of(),
            squareX == 0 ? List.of(head) : List.of(), (x, z) -> false, (x, z) -> true, wet);
    }

    private static Optional<HotRiverPlan> onward(HotRiverPlan west, HotRiverPlan east, IntBinaryOperator ground, HotRiverPlan.Places wet) {
        return HotRiverPlan.onward(west, SIZE, ground, (x, z) -> 273.15, new HotRiverPlan.Surroundings() {
            @Override
            public List<HotRiverPlan> rivers(int squareX, int squareZ) {
                return squareZ != 0 ? List.of() : squareX == 0 ? List.of(west) : squareX == 1 ? List.of(east) : List.of();
            }

            @Override
            public List<AlpinePool.Site> lakes(int squareX, int squareZ) {
                return squareX == 0 && squareZ == 0 ? List.of(LAKE) : List.of();
            }
        }, (x, z) -> false, wet);
    }

    private static Squares squares(GameTestHelper h, IntBinaryOperator ground) {
        return squares(h, ground, (x, z) -> true);
    }

    private static Squares squares(GameTestHelper h, IntBinaryOperator ground, HotRiverPlan.Places wet) {
        var west = base(h, 0, ground, wet);
        var east = base(h, 1, ground, wet);
        var plans = new ArrayList<>(List.of(west, east));
        onward(west, east, ground, wet).ifPresent(plans::add);
        return new Squares(HotRiverPlan.together(west, plans), HotRiverPlan.together(east, plans));
    }

    private static BlockState state(Map<BlockPos, BlockState> writes, IntBinaryOperator ground, BlockPos pos) {
        var written = writes.get(pos);
        if (written != null) {
            return written;
        }
        int height = ground.applyAsInt(pos.getX(), pos.getZ());
        return (height < SEA_LEVEL && pos.getY() < SEA_LEVEL && pos.getY() > SEA_LEVEL - 12 ? Blocks.WATER : pos.getY() <= height ? Blocks.STONE : Blocks.AIR)
            .defaultBlockState();
    }

    private static LevelAccessor level(Map<BlockPos, BlockState> writes, IntBinaryOperator ground) {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] { LevelAccessor.class },
            (proxy, method, args) -> switch (method.getName()) {
                case "getMinBuildHeight" -> -64;
                case "getMaxBuildHeight" -> 320;
                case "getHeight" -> {
                    int y = ground.applyAsInt((int) args[1], (int) args[2]) + 60;
                    while (state(writes, ground, new BlockPos((int) args[1], y, (int) args[2])).isAir()) {
                        y--;
                    }
                    yield y + 1;
                }
                case "getBlockEntity" -> null;
                case "getBlockState" -> state(writes, ground, (BlockPos) args[0]);
                case "getFluidState" -> state(writes, ground, (BlockPos) args[0]).getFluidState();
                case "setBlock" -> {
                    writes.put(((BlockPos) args[0]).immutable(), (BlockState) args[1]);
                    yield true;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    private static Map<BlockPos, BlockState> build(Squares squares, IntBinaryOperator ground) {
        var writes = new HashMap<BlockPos, BlockState>();
        var level = level(writes, ground);
        for (int x = 0; x < 2 * HotRivers.REGION_CHUNKS; x++) {
            for (int z = 0; z < HotRivers.REGION_CHUNKS; z++) {
                var chunk = new ChunkPos(x, z);
                AlpinePool.placeChunk(level, chunk, LAKE);
                HotRivers.place(level, chunk, squares.at(chunk), pos -> false);
            }
        }
        return writes;
    }

    /** No water runs out, and all of it hangs together from the lake to its end. */
    private static void holds(GameTestHelper h, Map<BlockPos, BlockState> writes, IntBinaryOperator ground) {
        for (var entry : writes.entrySet()) {
            if (!entry.getValue().is(HSBlocks.HOT_STREAM.get())) {
                continue;
            }
            var pos = entry.getKey();
            h.assertTrue(state(writes, ground, pos.below()).is(HSBlocks.HOT_STREAM.get()) || state(writes, ground, pos.below()).blocksMotion(), "A bed under " + pos);
            if (entry.getValue().getValue(HotStreamBlock.FALLING)) {
                continue;
            }
            for (var side : Direction.Plane.HORIZONTAL) {
                var beside = pos.relative(side);
                var state = state(writes, ground, beside);
                h.assertTrue(state.is(HSBlocks.HOT_STREAM.get()) || state.blocksMotion() || !state.getFluidState().isEmpty()
                    || LAKE.water(beside.getX(), beside.getZ()), "Water walled in at " + pos + " toward " + side);
            }
        }
    }

    @GameTest(template = "empty")
    public static void aRiverRunsOnOverTheEdgeOfItsSquareToTheSea(GameTestHelper h) {
        h.assertTrue(base(h, 0, RiverOnwardGameTests::valley, (x, z) -> true).loose(), "The square is too small for it");
        var squares = squares(h, RiverOnwardGameTests::valley);
        var parts = squares.west().rivers();
        h.assertTrue(parts.size() == 2 && parts.getLast().sea() && parts.getLast().head().continued(), "It runs on to the sea: " + parts.size());
        h.assertTrue(parts.getFirst().course().getLast().distManhattan(parts.getLast().course().getFirst()) <= 2, "From where it ended");
        h.assertTrue(parts.getLast().course().getLast().getX() > 630, "As far as the shore: " + parts.getLast().course().getLast());
        int before = Integer.MAX_VALUE;
        double warm = Double.POSITIVE_INFINITY;
        for (var part : parts) {
            for (int i = 0; i < part.course().size(); i++) {
                h.assertTrue(part.course().get(i).getY() <= before, "Water never rises, at " + part.course().get(i));
                before = part.course().get(i).getY();
                double kelvin = squares.west().reaches().get(part.reaches().get(i)).kelvin();
                h.assertTrue(kelvin <= warm + 0.01 && kelvin > 306, "It cools slowly on: " + kelvin + " after " + warm);
                warm = kelvin;
            }
        }
        holds(h, build(squares, RiverOnwardGameTests::valley), RiverOnwardGameTests::valley);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void bothSquaresSeeTheSameRiverAtTheirEdge(GameTestHelper h) {
        var squares = squares(h, RiverOnwardGameTests::valley);
        int across = 0;
        for (int z = 0; z < SIZE; z++) {
            var west = column(squares.west(), SIZE - 1, z);
            var east = column(squares.east(), SIZE, z);
            boolean wet = west.filter(column -> column.kind() == HotRiverPlan.Kind.WATER).isPresent();
            if (wet && east.filter(column -> column.kind() == HotRiverPlan.Kind.WATER).isPresent()) {
                h.assertTrue(Math.abs(west.get().surface() - east.get().surface()) <= 8, "Level or a fall");
                across++;
            }
            h.assertTrue(squares.west().columns(new ChunkPos(HotRivers.REGION_CHUNKS, z >> 4)).isEmpty(), "Each square keeps to its own chunks");
        }
        h.assertTrue(across >= 3, "Water crosses the edge: " + across);
        h.succeed();
    }

    private static Optional<HotRiverPlan.Column> column(HotRiverPlan plan, int x, int z) {
        return plan.columns(new ChunkPos(x >> 4, z >> 4)).stream().filter(column -> column.x() == x && column.z() == z).findFirst();
    }

    @GameTest(template = "empty")
    public static void aHollowOnTheWayFillsAndTheRiverLeavesItAgain(GameTestHelper h) {
        var squares = squares(h, RiverOnwardGameTests::bowl);
        var hollows = squares.west().hollows();
        h.assertTrue(hollows.size() == 1 && hollows.getFirst().water() > 1200 && hollows.getFirst().depth() >= 5, "The bowl is a lake: " + hollows);
        h.assertTrue(squares.west().rivers().getLast().sea(), "And the river still reaches the sea");
        var writes = build(squares, RiverOnwardGameTests::bowl);
        holds(h, writes, RiverOnwardGameTests::bowl);
        var middle = hollows.getFirst().place();
        var level = squares.west().rivers().stream().flatMap(river -> river.course().stream()).filter(point -> point.getX() > 290).findFirst().orElseThrow();
        h.assertTrue(level.getY() <= middle.getY() && level.getY() >= middle.getY() - 12, "It leaves over the rim: " + level + " from " + middle);
        h.assertTrue(state(writes, RiverOnwardGameTests::bowl, middle).is(HSBlocks.HOT_STREAM.get()), "Water up to the surface");
        h.succeed();
    }

    /** The valley with the mouth of a cave across it that lies below the sea and is dry. */
    private static int cave(int x, int z) {
        return Math.hypot(x - 250, z - 190 - 18 * Math.sin(250 / 30.0)) < 20 ? SEA_LEVEL - 1 : valley(x, z);
    }

    @GameTest(template = "empty")
    public static void aDryCaveBelowTheSeaIsNotTheEndOfARiver(GameTestHelper h) {
        var flooded = squares(h, RiverOnwardGameTests::cave);
        h.assertTrue(flooded.west().rivers().getFirst().sea() && flooded.west().rivers().getFirst().course().getLast().getX() < 280, "Water there is an end");
        var dry = squares(h, RiverOnwardGameTests::cave, (x, z) -> x > 640);
        var last = dry.west().rivers().getLast();
        h.assertTrue(last.sea() && last.course().getLast().getX() > 630, "It goes round the cave to the sea: " + last.course().getLast());
        for (var river : dry.west().rivers()) {
            for (var point : river.course()) {
                h.assertTrue(cave(point.getX(), point.getZ()) == valley(point.getX(), point.getZ()), "Clear of the cave at " + point);
            }
        }
        holds(h, build(dry, RiverOnwardGameTests::cave), RiverOnwardGameTests::cave);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void aHollowWithoutAWayOutKeepsTheRiverAsALake(GameTestHelper h) {
        var squares = squares(h, RiverOnwardGameTests::basin);
        var last = squares.west().rivers().getLast();
        h.assertTrue(last.hollow() && !last.sea(), "It ends in the hollow: " + last.course().getLast());
        h.assertTrue(squares.west().hollows().getLast().water() > 600, "Which it has filled: " + squares.west().hollows());
        holds(h, build(squares, RiverOnwardGameTests::basin), RiverOnwardGameTests::basin);
        h.succeed();
    }

    /** The valley ends at an even floor below high walls, with no hollow to gather in. */
    private static int pit(int x, int z) {
        double from = Math.hypot(x - 280, z - 190);
        return (int) Math.round(from < 40 ? 96 : x < 250 ? valley(x, z) + Math.max(0, Math.abs(z - 190) - 40) : 200);
    }

    @GameTest(template = "empty")
    public static void waterShutInOnAllSidesWashesOutALake(GameTestHelper h) {
        var squares = squares(h, RiverOnwardGameTests::pit);
        var last = squares.west().rivers().getLast();
        h.assertTrue(last.hollow() && last.head().continued(), "It ends in a lake: " + last + " town " + squares.west().town());
        h.assertTrue(squares.west().hollows().getLast().water() >= 200 && squares.west().hollows().getLast().depth() >= 3, "Wide and deep: " + squares.west().hollows());
        h.assertTrue(squares.west().rivers().getFirst().course().getLast().getY() == last.course().getLast().getY(), "Level with the river");
        holds(h, build(squares, RiverOnwardGameTests::pit), RiverOnwardGameTests::pit);
        h.succeed();
    }

    /** The quick height decides where lakes lie, so it has to be the generator's own. */
    @GameTest(template = "empty")
    public static void theQuickHeightOfAMountainIsTheGeneratorsOwn(GameTestHelper h) {
        var access = h.getLevel().registryAccess();
        var settings = access.registryOrThrow(Registries.NOISE_SETTINGS).getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var random = RandomState.create(settings.value(), access.lookupOrThrow(Registries.NOISE), 1);
        var heights = LevelHeightAccessor.create(-64, 384);
        var generator = new NoiseBasedChunkGenerator(h.getLevel().getChunkSource().getGenerator().getBiomeSource(), settings);
        var rough = TerrainSampler.of(settings.value(), random, heights).orElseThrow();
        var quick = SurfaceHeight.of(settings.value(), random, heights, rough).orElseThrow();
        int known = 0;
        for (int x = -1900; x < -1400; x += 37) {
            for (int z = -2200; z < -1800; z += 41) {
                int height = quick.find(x, z);
                if (height != SurfaceHeight.UNKNOWN) {
                    int own = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heights, random) - 1;
                    h.assertTrue(height == own, "At " + x + ", " + z + ": " + height + " for " + own);
                    known++;
                }
            }
        }
        h.assertTrue(known > 40, "High ground enough to compare: " + known);
        h.succeed();
    }
}
