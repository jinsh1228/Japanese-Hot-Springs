package net.createhotsprings.gametest;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.netty.buffer.Unpooled;
import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.createhotsprings.bath.BathSpoutBlock;
import net.createhotsprings.bath.BathShape;
import net.createhotsprings.bath.Bathing;
import net.createhotsprings.bath.MineralDeposit;
import net.createhotsprings.item.SpringWaterReading;
import net.createhotsprings.registry.HSAttachments;
import net.createhotsprings.registry.HSBlocks;
import net.createhotsprings.registry.HSComponents;
import net.createhotsprings.registry.HSItems;
import net.createhotsprings.river.FallFan;
import net.createhotsprings.river.HotRiverPlan;
import net.createhotsprings.river.HotRivers;
import net.createhotsprings.river.HotStreamBlock;
import net.createhotsprings.river.HotStreams;
import net.createhotsprings.river.RiverCrossing;
import net.createhotsprings.river.StreamChunk;
import net.createhotsprings.spring.Constituent;
import net.createhotsprings.spring.SpringClassification;
import net.createhotsprings.spring.SpringData;
import net.createhotsprings.spring.SpringRegion;
import net.createhotsprings.spring.SpringType;
import net.createhotsprings.town.TownPlanner;
import net.createhotsprings.town.TownStream;
import net.createhotsprings.town.TownTerrain;
import net.createhotsprings.worldgen.AlpinePool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Hot rivers on a made-up mountainside: a lake on a shelf, a valley with a cliff across it, the sea, and an iron spring beside the valley. */
@GameTestHolder(CreateHotSprings.MOD_ID)
@PrefixGameTestTemplate(false)
public class HotRiverGameTests {
    private static final int SIZE = HotRivers.REGION_CHUNKS * 16;
    private static final int SEA_LEVEL = 63;
    private static final int CLIFF = 235;
    private static final int CLIFF_HEIGHT = 16;
    /** How high over the ground the leaves of overgrown terrain begin. */
    private static final int CROWN = 3;
    private static final AlpinePool.Site LAKE = new AlpinePool.Site(new BlockPos(90, 140, 190), 32, 27, 0.8, SpringRegion.PEAKS);

    private static int ground(int x, int z) {
        double height = 140 - Math.max(0, x - 120) * 0.22 - (x >= CLIFF ? CLIFF_HEIGHT : 0) + Math.abs(z - 190 - 18 * Math.sin(x / 30.0)) * 0.16;
        return x > 345 ? SEA_LEVEL - 1 : Math.max(SEA_LEVEL - 1, (int) Math.round(height));
    }

    private static HotRiverPlan.Head lakeHead(GameTestHelper h) {
        var water = BathExtrasGameTests.sulfur(h);
        return new HotRiverPlan.Head(LAKE.centre(), Optional.of(LAKE), water, 343.15, HotRiverPlan.LAKE_FLOW, SpringRegion.PEAKS);
    }

    private static HotRiverPlan.Head ironHead(GameTestHelper h) {
        var iron = BathExtrasGameTests.iron(h);
        var minerals = new HashMap<>(iron.constituents());
        minerals.put(Constituent.FERROUS, 120f);
        var hot = new SpringData(iron.dimension(), iron.chunkX(), iron.chunkZ(), 333.15f, iron.ph(), minerals);
        return new HotRiverPlan.Head(new BlockPos(200, ground(200, 104), 104), Optional.empty(), hot, 333.15, 10, SpringRegion.PEAKS);
    }

    private static HotRiverPlan plan(GameTestHelper h) {
        return HotRiverPlan.survey(4242, 0, 0, SIZE, HotRiverGameTests::ground, SEA_LEVEL, (x, z) -> 273.15, List.of(LAKE),
            List.of(lakeHead(h), ironHead(h)));
    }

    private static List<ChunkPos> chunks() {
        var chunks = new ArrayList<ChunkPos>();
        for (int x = 0; x < HotRivers.REGION_CHUNKS; x++) {
            for (int z = 0; z < HotRivers.REGION_CHUNKS; z++) {
                chunks.add(new ChunkPos(x, z));
            }
        }
        return chunks;
    }

    private static Map<BlockPos, BlockState> build(HotRiverPlan plan, List<ChunkPos> chunks) {
        return build(plan, chunks, false);
    }

    private static Map<BlockPos, BlockState> build(HotRiverPlan plan, List<ChunkPos> chunks, boolean overgrown) {
        Map<BlockPos, BlockState> writes = new HashMap<>();
        for (var chunk : chunks) {
            var level = terrain(chunk, writes, overgrown);
            AlpinePool.placeChunk(level, chunk, LAKE);
            HotRivers.place(level, chunk, plan, pos -> false);
        }
        return writes;
    }

    /** Throws when a chunk is touched other than the one being built; a null chunk is a survey of the finished ground. */
    private static LevelAccessor terrain(ChunkPos chunk, Map<BlockPos, BlockState> writes) {
        return terrain(chunk, writes, false);
    }

    /** With {@code overgrown}, chunks grown earlier have reached over with crowns of trees and flowers, everywhere. */
    private static LevelAccessor terrain(ChunkPos chunk, Map<BlockPos, BlockState> writes, boolean overgrown) {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] { LevelAccessor.class },
            (proxy, method, args) -> switch (method.getName()) {
                case "getMinBuildHeight" -> -64;
                case "getMaxBuildHeight" -> 320;
                case "getSeaLevel" -> SEA_LEVEL;
                case "getHeight" -> {
                    int x = (int) args[1];
                    int z = (int) args[2];
                    int y = ground(x, z) + 60;
                    while (state(chunk, writes, new BlockPos(x, y, z), overgrown).isAir()) {
                        y--;
                    }
                    yield y + 1;
                }
                case "getBlockEntity" -> null;
                case "getBlockState" -> state(chunk, writes, (BlockPos) args[0], overgrown);
                case "getFluidState" -> state(chunk, writes, (BlockPos) args[0], overgrown).getFluidState();
                case "setBlock" -> {
                    var pos = ((BlockPos) args[0]).immutable();
                    require(chunk, pos);
                    writes.put(pos, (BlockState) args[1]);
                    yield true;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    private static BlockState state(ChunkPos chunk, Map<BlockPos, BlockState> writes, BlockPos pos, boolean overgrown) {
        require(chunk, pos);
        var written = writes.get(pos);
        if (written != null) {
            return written;
        }
        int ground = ground(pos.getX(), pos.getZ());
        if (pos.getX() > 345 && pos.getY() > SEA_LEVEL - 12 && pos.getY() < SEA_LEVEL) {
            return Blocks.WATER.defaultBlockState();
        }
        // Neither grows out in the sea.
        overgrown &= pos.getX() <= 345;
        if (overgrown && pos.getY() == ground + 1 && Math.floorMod(pos.getX() + 3 * pos.getZ(), 5) == 0) {
            return Blocks.POPPY.defaultBlockState();
        }
        if (overgrown && pos.getY() >= ground + CROWN && pos.getY() <= ground + CROWN + 2) {
            return Blocks.OAK_LEAVES.defaultBlockState();
        }
        return (pos.getY() <= -60 ? Blocks.BEDROCK : pos.getY() < ground ? Blocks.STONE : pos.getY() == ground ? Blocks.GRASS_BLOCK : Blocks.AIR)
            .defaultBlockState();
    }

    @GameTest(template = "empty")
    public static void crownsOfTreesNextDoorAreNotTakenForTheGround(GameTestHelper h) {
        var plan = plan(h);
        var bare = build(plan, chunks());
        var overgrown = build(plan, chunks(), true);
        for (var written : overgrown.entrySet()) {
            var state = written.getValue();
            h.assertTrue(state.isAir() || state.equals(bare.get(written.getKey())),
                "Laid because of the trees: " + state.getBlock() + " at " + written.getKey());
        }
        int water = 0;
        for (var written : bare.entrySet()) {
            var state = written.getValue();
            h.assertTrue(state.isAir() || state.equals(overgrown.get(written.getKey())), "Missing under the trees at " + written.getKey());
            water += state.is(HSBlocks.HOT_STREAM.get()) ? 1 : 0;
        }
        h.assertTrue(water > 500, "A river was built: " + water);
        int hanging = 0;
        for (var chunk : chunks()) {
            for (var column : plan.columns(chunk)) {
                if (column.kind() != HotRiverPlan.Kind.WATER || column.x() > 345) {
                    continue;
                }
                // High over the water the crowns hang as they grew; within reach of a bather there is nothing.
                for (int up = 1; up <= 2; up++) {
                    var near = new BlockPos(column.x(), column.top() + up, column.z());
                    h.assertTrue(state(null, overgrown, near, true).isAir(), "Something hangs right over the water at " + near);
                }
                int crown = ground(column.x(), column.z()) + CROWN;
                if (crown > column.top() + 2) {
                    var high = new BlockPos(column.x(), crown, column.z());
                    h.assertTrue(state(null, overgrown, high, true).is(Blocks.OAK_LEAVES), "A crown was cut through at " + high);
                    hanging++;
                }
            }
        }
        h.assertTrue(hanging > 100, "Crowns over the river: " + hanging);
        h.succeed();
    }

    private static void require(ChunkPos chunk, BlockPos pos) {
        if (chunk != null && (pos.getX() >> 4 != chunk.x || pos.getZ() >> 4 != chunk.z)) {
            throw new AssertionError("Access outside construction chunk: " + pos);
        }
    }

    @GameTest(template = "empty")
    public static void aHotRiverIsTheSameWhateverOrderItsChunksAreGeneratedIn(GameTestHelper h) {
        var chunks = chunks();
        var first = build(plan(h), chunks);
        Collections.shuffle(chunks, new java.util.Random(5));
        var second = build(plan(h), chunks);
        h.assertTrue(first.equals(second), "The seed alone decides the river");
        h.assertTrue(first.values().stream().anyMatch(state -> state.is(HSBlocks.HOT_STREAM.get())), "There is water in it");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void aHotRiverRunsDownhillFromTheLakeToTheSea(GameTestHelper h) {
        var plan = plan(h);
        var river = plan.rivers().getFirst();
        h.assertTrue(river.head().lake().isPresent() && river.sea(), "From the lake to the sea: " + river.course().getLast());
        var course = river.course();
        h.assertTrue(course.getFirst().getY() == LAKE.centre().getY() && course.getLast().getY() == SEA_LEVEL - 1, "Level with both");
        double straight = Math.sqrt(course.getFirst().distSqr(course.getLast()));
        h.assertTrue(course.size() > straight * 1.08, "It winds: " + course.size() + " blocks for " + straight);
        for (int i = 1; i < course.size(); i++) {
            h.assertTrue(course.get(i).getY() <= course.get(i - 1).getY(), "Water never rises, at " + course.get(i));
            h.assertTrue(Math.abs(course.get(i).getX() - course.get(i - 1).getX()) <= 1
                && Math.abs(course.get(i).getZ() - course.get(i - 1).getZ()) <= 1, "Without a gap at " + course.get(i));
        }
        h.assertTrue(river.highestFall() >= CLIFF_HEIGHT - 3, "It falls over the cliff: " + river.highestFall());
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void waterUnderAFallDoesNotCutOutItsColumn(GameTestHelper h) {
        var plan = plan(h);
        for (var chunk : chunks()) {
            for (var col : plan.columns(chunk)) {
                int y = Math.max(ground(col.x(), col.z()) + 2, col.surface() + 1);
                if (col.kind() != HotRiverPlan.Kind.WATER || y >= col.top()) {
                    continue;
                }
                var pool = new BlockPos(col.x(), y, col.z());
                var writes = new HashMap<BlockPos, BlockState>();
                writes.put(pool, Blocks.WATER.defaultBlockState());
                writes.put(pool.below(), Blocks.WATER.defaultBlockState());
                var level = terrain(chunk, writes);
                var river = HotRivers.place(level, chunk, plan, pos -> false).orElseThrow();
                h.assertTrue(river.at(col.x(), col.z()).surface() == y, "Record the actual landing");
                h.assertTrue(level.getBlockState(pool.below()).is(Blocks.WATER), "Keep the lake underneath");
                for (int k = y; k <= col.top(); k++) {
                    var state = level.getBlockState(pool.atY(k));
                    h.assertTrue(state.is(HSBlocks.HOT_STREAM.get()) && state.getValue(HotStreamBlock.FALLING) == (k > y),
                        "Continuous fall down to the water at " + k);
                }
                h.succeed();
                return;
            }
        }
        h.fail("No exposed cliff in the fixture");
    }

    @GameTest(template = "empty")
    public static void theBedHoldsTheWaterAndTheLakeStaysOneBath(GameTestHelper h) {
        var plan = plan(h);
        var writes = build(plan, chunks());
        var level = terrain(null, writes);
        int highest = 0;
        for (var entry : writes.entrySet()) {
            if (!entry.getValue().is(HSBlocks.HOT_STREAM.get())) {
                continue;
            }
            var pos = entry.getKey();
            var below = level.getBlockState(pos.below());
            h.assertTrue(below.is(HSBlocks.HOT_STREAM.get()) || below.blocksMotion(), "Water stands on its bed at " + pos);
            if (entry.getValue().getValue(HotStreamBlock.FALLING)) {
                int fall = 1;
                while (level.getBlockState(pos.above(fall)).is(HSBlocks.HOT_STREAM.get())) {
                    fall++;
                }
                highest = Math.max(highest, fall);
                continue;
            }
            for (var side : Direction.Plane.HORIZONTAL) {
                var beside = pos.relative(side);
                var state = level.getBlockState(beside);
                h.assertTrue(state.is(HSBlocks.HOT_STREAM.get()) || state.blocksMotion() || !state.getFluidState().isEmpty()
                    || LAKE.water(beside.getX(), beside.getZ()) || basin(plan, beside), "Water walled in at " + pos + " toward " + side + ": " + state);
            }
        }
        h.assertTrue(highest >= CLIFF_HEIGHT - 3, "A continuous sheet of falling water: " + highest);
        var lake = BathShape.find(level, LAKE.vent(), Direction.EAST);
        h.assertTrue(lake.whole(), "The outlet does not empty the lake: " + lake.problem() + " at " + lake.at());
        var vent = plan.rivers().get(1).head().centre();
        var spring = writes.entrySet().stream().filter(e -> e.getValue().is(HSBlocks.SPRING_VENT.get()) && e.getKey().distManhattan(vent) < 8).findFirst();
        h.assertTrue(spring.isPresent(), "The mountain spring has its own vent");
        var pool = BathShape.find(level, spring.get().getKey(), spring.get().getValue().getValue(net.createhotsprings.bath.BathSpoutBlock.FACING));
        h.assertTrue(pool.whole(), "And a whole basin that the river leaves: " + pool.problem() + " at " + pool.at());
        h.succeed();
    }

    private static boolean basin(HotRiverPlan plan, BlockPos pos) {
        return plan.rivers().stream().anyMatch(river -> river.head().lake().isEmpty() && river.head().centre().closerThan(pos, 5));
    }

    @GameTest(template = "empty")
    public static void theRiverCoolsToAComfortableBathDownstream(GameTestHelper h) {
        var alone = HotRiverPlan.survey(4242, 0, 0, SIZE, HotRiverGameTests::ground, SEA_LEVEL, (x, z) -> 273.15, List.of(LAKE),
            List.of(lakeHead(h)));
        var river = alone.rivers().getFirst();
        double before = Double.POSITIVE_INFINITY;
        int comfortable = 0;
        for (int i = 0; i < river.course().size(); i++) {
            double kelvin = alone.reaches().get(river.reaches().get(i)).kelvin();
            h.assertTrue(kelvin <= before + 1e-9, "It only cools without a tributary");
            before = kelvin;
            if (Bathing.Band.of(kelvin) == Bathing.Band.COMFORTABLE) {
                comfortable++;
            }
        }
        h.assertTrue(alone.reaches().get(river.reaches().getFirst()).kelvin() > 338, "Scalding at the lake");
        h.assertTrue(before > 311.15 && before < 315.15, "Still a bath at the mouth: " + before);
        double halfway = alone.reaches().get(river.reaches().get(river.course().size() / 2)).kelvin();
        h.assertTrue(halfway > 318, "So much water is still hot halfway: " + halfway);
        h.assertTrue(comfortable >= 15, "A stretch to bathe in: " + comfortable);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void theMoreWaterARiverCarriesTheSlowerItCools(GameTestHelper h) {
        var lake = lakeHead(h);
        double before = 0;
        for (int flow : new int[] { 5, 15, HotRiverPlan.LAKE_FLOW }) {
            var head = new HotRiverPlan.Head(lake.centre(), lake.lake(), lake.water(), lake.kelvin(), flow, lake.region());
            var plan = HotRiverPlan.survey(4242, 0, 0, SIZE, HotRiverGameTests::ground, SEA_LEVEL, (x, z) -> 273.15, List.of(LAKE), List.of(head));
            var river = plan.rivers().getFirst();
            double kelvin = plan.reaches().get(river.reaches().get(river.course().size() * 2 / 3)).kelvin();
            h.assertTrue(kelvin > before + 0.5, "Hotter with a flow of " + flow + ": " + kelvin + " after " + before);
            before = kelvin;
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void lakeFeedsEachLipEvenWithoutAnUpstreamStreamChunk(GameTestHelper h) {
        var reaches = List.of(new StreamChunk.Reach(330, 8, BathGameTests.chloride(h, 60)));
        for (var side : Direction.Plane.HORIZONTAL) {
            var water = new StreamChunk.Water(0, 0, 60, 62, 97, 3, 8, 0, 1 << side.get2DDataValue());
            var chunk = new StreamChunk(reaches, new long[] {water.packed()});
            var fall = chunk.at(0, 0);
            h.assertTrue(water.equals(fall), "Saving the lip preserves its upstream side and reach");
            h.assertTrue(Integer.valueOf(97).equals(FallFan.lip(chunk::at, 0, 0, fall, side)), "The pool feeds the lip");
            h.assertTrue(FallFan.lip(chunk::at, 0, 0, fall, side.getOpposite()) == null, "No flow from the dry bank");
        }
        var old = new StreamChunk.Water(0, 0, 60, 62, 97, 3, 8, 0);
        var visible = new FallFan.Columns() {
            public StreamChunk.Water at(int x, int z) { return null; }
            public boolean pool(int x, int y, int z) { return x == -1 && y == 97 && z == 0; }
        };
        h.assertTrue(Integer.valueOf(97).equals(FallFan.lip(visible, 0, 0, old, Direction.WEST)), "Visible lake in an old save");
        h.succeed();
    }

    /** Rivers of older worlds hold lower water before a fall, which made a step at the lip. */
    @GameTest(template = "empty")
    public static void theWaterStandsLevelUpToTheLipOfAFall(GameTestHelper h) {
        for (int amount : HotStreamBlock.AMOUNT.getPossibleValues()) {
            var fluid = HSBlocks.HOT_STREAM.get().defaultBlockState().setValue(HotStreamBlock.AMOUNT, amount).getFluidState();
            h.assertTrue(fluid.getAmount() == 8, "Full water in a block of " + amount + ": " + fluid.getAmount());
            var left = HSBlocks.HOT_STREAM.get().defaultBlockState().setValue(HotStreamBlock.AMOUNT, amount).setValue(HotStreamBlock.SPILLED, true).getFluidState();
            h.assertTrue(left.getAmount() == amount && !left.isSource(), "Water that has left the river stands as high as it is: " + left);
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void whereTwoSpringsMeetTheWaterChanges(GameTestHelper h) {
        var plan = plan(h);
        h.assertTrue(plan.rivers().size() == 2 && plan.rivers().get(1).joins() == 0, "The iron spring runs into the river from the lake");
        var main = plan.rivers().getFirst();
        int at = plan.rivers().get(1).joinsAt();
        var above = plan.reaches().get(main.reaches().get(at - 1));
        var below = plan.reaches().get(main.reaches().get(at));
        var types = SpringClassification.of(below.water()).types();
        h.assertTrue(!SpringClassification.of(above.water()).types().contains(SpringType.IRON) && types.contains(SpringType.IRON)
            && types.contains(SpringType.SULFUR), "Sulfur water takes up the iron: " + types);
        h.assertTrue(below.flow() == above.flow() + 10, "And their flows add up");
        var tributary = plan.rivers().get(1);
        double arrives = plan.reaches().get(tributary.reaches().getLast()).kelvin();
        h.assertTrue(arrives > 316 && arrives < ironHead(h).kelvin(), "A tributary arrives hot, however short: " + arrives);
        var iron = Constituent.FERROUS;
        BathGameTests.near(h, below.water().amount(iron), ironHead(h).water().amount(iron) * 10 / (HotRiverPlan.LAKE_FLOW + 10), 0.02,
            "Mixed by the amount of water");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void aRiverHasLeftTheMineralsOfItsOwnWaterOnTheRock(GameTestHelper h) {
        var plan = plan(h);
        var main = plan.rivers().getFirst();
        int at = plan.rivers().get(1).joinsAt();
        var sulfur = MineralDeposit.lasting(plan.reaches().get(main.reaches().get(at - 1)).water());
        var iron = MineralDeposit.lasting(ironHead(h).water());
        h.assertTrue(sulfur.stage() == 3 && sulfur.color() == 0xF1CD55, "Yellow from sulfur: " + Integer.toHexString(sulfur.color()));
        h.assertTrue(iron.stage() == 3 && iron.color() == 0xBE6034, "Rust from iron: " + Integer.toHexString(iron.color()));
        h.assertTrue(iron.strength() >= 0.6f && iron.strength() <= 1, "Seen even under clear water: " + iron.strength());
        var pure = new SpringData(h.getLevel().dimension(), 0, 0, 333.15f, 7, Map.of());
        h.assertTrue(MineralDeposit.lasting(pure).stage() == 0, "Nothing from water without minerals");
        for (var rock : List.of(Blocks.STONE, Blocks.CALCITE, Blocks.TUFF, Blocks.ANDESITE, Blocks.MOSSY_COBBLESTONE, Blocks.GRAVEL)) {
            h.assertTrue(MineralDeposit.holds(rock.defaultBlockState()), "Scale on " + rock);
        }
        for (var other : List.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.OAK_PLANKS, Blocks.AIR)) {
            h.assertTrue(!MineralDeposit.holds(other.defaultBlockState()), "No scale on " + other);
        }
        h.succeed();
    }

    // ---- the water in a world ----

    /** A level reach of river running east, with its record in every chunk it crosses. Other tests may have laid theirs in the same chunk. */
    static void lay(GameTestHelper h, BlockPos at, int length, double celsius) {
        var level = h.getLevel();
        var reach = new StreamChunk.Reach(celsius + 273.15, 8, BathGameTests.chloride(h, 60));
        Map<ChunkPos, List<BlockPos>> chunks = new HashMap<>();
        for (int i = 0; i < length; i++) {
            var pos = h.absolutePos(at.east(i));
            chunks.computeIfAbsent(new ChunkPos(pos), ignored -> new ArrayList<>()).add(pos);
        }
        chunks.forEach((chunk, places) -> {
            var reaches = new ArrayList<StreamChunk.Reach>();
            var columns = new HashMap<Integer, Long>();
            StreamChunk.at(level, places.getFirst()).ifPresent(before -> {
                reaches.addAll(before.reaches());
                for (var column : before.columns()) {
                    var there = new BlockPos(chunk.getBlockX(column.x()), column.surface(), chunk.getBlockZ(column.z()));
                    if (level.getBlockState(there).is(HSBlocks.HOT_STREAM.get())) {
                        columns.put(column.x() << 4 | column.z(), column.packed());
                    }
                }
            });
            for (var pos : places) {
                var column = new StreamChunk.Water(pos.getX() & 15, pos.getZ() & 15, pos.getY() - 1, pos.getY(), pos.getY(), 0, 8, reaches.size());
                columns.put(column.x() << 4 | column.z(), column.packed());
                level.setBlockAndUpdate(pos, column.state(pos.getY()).orElseThrow());
            }
            reaches.add(reach);
            level.getChunk(chunk.x, chunk.z).setData(HSAttachments.STREAM,
                new StreamChunk(List.copyOf(reaches), columns.values().stream().mapToLong(Long::longValue).toArray()));
        });
    }

    @GameTest(template = "empty", batch = "hot_river_source", timeoutTicks = 200)
    public static void aPoolThatFeedsARiverDoesNotRunOverItsRim(GameTestHelper h) {
        for (int x = 1; x <= 5; x++) {
            for (int z = 0; z <= 4; z++) {
                h.setBlock(new BlockPos(x, 1, z), Blocks.CALCITE);
                h.setBlock(new BlockPos(x, 2, z), x == 1 || x == 5 || z == 0 || z == 4 ? Blocks.CALCITE : Blocks.AIR);
            }
        }
        var vent = new BlockPos(1, 2, 2);
        h.setBlock(vent, HSBlocks.SPRING_VENT.get().defaultBlockState().setValue(BathSpoutBlock.FACING, Direction.EAST));
        h.startSequence()
            .thenIdle(5)
            .thenExecute(() -> {
                var pool = (BathSpoutBlockEntity) h.getBlockEntity(vent);
                h.assertTrue(pool.shape().whole() && !pool.spillEdges().isEmpty(), "A pool without a river runs over its rim: " + pool.shape());
                lay(h, new BlockPos(5, 2, 2), 3, 60);
            })
            .thenIdle(110)
            .thenExecute(() -> {
                var pool = (BathSpoutBlockEntity) h.getBlockEntity(vent);
                h.assertTrue(pool.shape().whole(), "The river is no hole in the pool: " + pool.shape());
                h.assertTrue(pool.spillEdges().isEmpty(), "Its surplus leaves by the river: " + pool.spillEdges());
                h.assertTrue(pool.rim().size() == 11, "The minerals still mark the whole rim: " + pool.rim());
            })
            .thenSucceed();
    }

    @GameTest(template = "empty", batch = "hot_river_bathing", timeoutTicks = 100)
    public static void aHotRiverIsABathThatCanBeMeasuredAndSampled(GameTestHelper h) {
        var at = new BlockPos(2, 2, 2);
        lay(h, at, 1, 41);
        var pos = h.absolutePos(at);
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        player.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 90);
        HotStreams.soak(player);
        var state = player.getData(HSAttachments.BATHING);
        h.assertTrue(state.soakTicks() > 0, "Standing in the river is bathing");
        player.moveTo(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 0, 90);
        var reading = SpringWaterReading.find(h.getLevel(), player);
        h.assertTrue(reading.isPresent(), "The thermometer reads the river");
        BathGameTests.near(h, reading.get().kelvin(), 314.15, 0.01, "At the temperature of the stretch");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
        HotStreams.onUseItem(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        var sample = player.getMainHandItem();
        h.assertTrue(sample.is(HSItems.HOT_SPRING_SAMPLE.get()) && reading.get().spring().equals(sample.get(HSComponents.SPRING.get())),
            "A bottle takes a sample: " + sample);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "hot_river_water", timeoutTicks = 100)
    public static void riverWaterStaysPutMeltsSnowAndFillsItsBedAgain(GameTestHelper h) {
        var at = new BlockPos(2, 2, 2);
        lay(h, at, 3, 60);
        var level = h.getLevel();
        var middle = at.east();
        var snow = at.north(3);
        level.setBlockAndUpdate(h.absolutePos(snow), Blocks.SNOW.defaultBlockState());
        level.setBlockAndUpdate(h.absolutePos(at.north(5)), Blocks.SNOW.defaultBlockState());
        for (int i = 0; i < 20; i++) {
            h.getBlockState(at).randomTick(level, h.absolutePos(at), level.random);
        }
        h.assertBlockPresent(Blocks.AIR, snow);
        level.setBlockAndUpdate(h.absolutePos(middle), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(h.absolutePos(middle), Blocks.AIR.defaultBlockState());
        h.runAfterDelay(20, () -> {
            h.assertBlockPresent(HSBlocks.HOT_STREAM.get(), middle);
            h.assertBlockPresent(Blocks.AIR, at.south());
            h.assertBlockPresent(Blocks.AIR, at.east(3));
            h.assertTrue(!h.getBlockState(middle).getFluidState().isSource(), "Nothing to fill a bucket with");
            h.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void theWaterOfAChunkIsSavedAndSent(GameTestHelper h) {
        var plan = plan(h);
        Map<BlockPos, BlockState> writes = new HashMap<>();
        int checked = 0;
        for (var chunk : chunks()) {
            var water = HotRivers.place(terrain(chunk, writes), chunk, plan, pos -> false);
            if (water.isEmpty()) {
                continue;
            }
            var saved = StreamChunk.CODEC.parse(NbtOps.INSTANCE, StreamChunk.CODEC.encodeStart(NbtOps.INSTANCE, water.get()).getOrThrow()).getOrThrow();
            h.assertTrue(saved.columns().equals(water.get().columns()) && saved.reaches().equals(water.get().reaches()), "Saved with " + chunk);
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), h.getLevel().registryAccess());
            StreamChunk.SYNC.write(buffer, water.get(), true);
            var sent = StreamChunk.SYNC.read(null, buffer, null);
            h.assertTrue(sent.columns().equals(water.get().columns()) && sent.reaches().equals(water.get().reaches()), "Sent with " + chunk);
            for (var column : sent.columns()) {
                for (int y = column.floor() + 1; y <= column.top(); y++) {
                    var pos = new BlockPos(chunk.getMinBlockX() + column.x(), y, chunk.getMinBlockZ() + column.z());
                    h.assertTrue(column.state(y).orElseThrow().equals(writes.get(pos)), "The record matches the block at " + pos);
                    checked++;
                }
            }
        }
        h.assertTrue(checked > 500, "Many blocks of water: " + checked);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void buildingsAreLeftAlone(GameTestHelper h) {
        var plan = plan(h);
        Map<BlockPos, BlockState> writes = new HashMap<>();
        for (var chunk : chunks()) {
            HotRivers.place(terrain(chunk, writes), chunk, plan, pos -> pos.getX() >= 260 && pos.getX() < 275);
        }
        h.assertTrue(writes.keySet().stream().noneMatch(pos -> pos.getX() >= 260 && pos.getX() < 275), "Nothing is dug under a structure");
        h.succeed();
    }

    /** A street laid over the finished river at the height of the old ground, as the generator lays it, and a tunnel cut through its bed. */
    @GameTest(template = "empty")
    public static void theRiverRunsOnUnderAStreetAndThroughATunnel(GameTestHelper h) {
        var plan = plan(h);
        Map<BlockPos, BlockState> writes = new HashMap<>();
        var crossings = new RiverCrossing.Crossings() {
            @Override
            public boolean street(int x, int z) {
                return x >= 260 && x < 264;
            }

            @Override
            public boolean tunnel(int x, int z) {
                return x >= 290 && x < 294;
            }

            @Override
            public boolean blocked(BlockPos pos) {
                return false;
            }
        };
        int decks = 0;
        int crossed = 0;
        for (var chunk : chunks()) {
            var level = terrain(chunk, writes);
            var stream = HotRivers.place(level, chunk, plan, pos -> false).orElse(null);
            for (var column : plan.columns(chunk)) {
                var pos = new BlockPos(column.x(), ground(column.x(), column.z()), column.z());
                if (crossings.street(column.x(), column.z())) {
                    writes.put(pos, ((column.x() + column.z()) % 7 == 0 ? Blocks.GRASS_BLOCK : Blocks.DIRT_PATH).defaultBlockState());
                } else if (crossings.tunnel(column.x(), column.z())) {
                    for (int y = column.floor() - 1; y <= column.surface() + 1; y++) {
                        writes.put(pos.atY(y), (y == column.surface() ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState());
                    }
                }
            }
            RiverCrossing.mend(level, chunk, plan, stream, crossings, HotRiverGameTests::ground, (pos, laid) -> Blocks.OAK_SLAB.defaultBlockState());
            for (var column : plan.columns(chunk)) {
                var pos = new BlockPos(column.x(), column.surface(), column.z());
                boolean street = crossings.street(column.x(), column.z());
                if (!street && !crossings.tunnel(column.x(), column.z())) {
                    continue;
                }
                if (column.kind() == HotRiverPlan.Kind.WATER) {
                    crossed++;
                    h.assertTrue(level.getBlockState(pos.atY(column.floor())).blocksMotion(), "The bed is open at " + pos);
                    for (int y = column.floor() + 1; y <= column.top(); y++) {
                        h.assertTrue(level.getBlockState(pos.atY(y)).is(HSBlocks.HOT_STREAM.get()), "The river is cut at " + pos.atY(y));
                    }
                    if (street && !column.falls() && ground(column.x(), column.z()) >= column.surface()) {
                        decks++;
                        h.assertTrue(level.getBlockState(pos.above()).is(Blocks.OAK_SLAB), "No bridge over " + pos);
                        h.assertTrue(level.getBlockState(pos.above(2)).isAir(), "The street hangs over its bridge at " + pos);
                    }
                } else if (column.lip()) {
                    h.assertTrue(level.getBlockState(pos).blocksMotion(), "The rim is open at " + pos);
                }
            }
        }
        h.assertTrue(crossed > 20 && decks > 8, "The street crosses " + crossed + " columns of water on " + decks);
        h.succeed();
    }

    /** What is closed underground must not cost a town the bridge or the trough over it. */
    @GameTest(template = "empty")
    public static void bridgesStayWhereATunnelPassesUnderThem(GameTestHelper h) {
        var plan = plan(h);
        Map<BlockPos, BlockState> writes = new HashMap<>();
        var planks = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        var bridge = new HashMap<Long, Integer>();
        var crossings = new RiverCrossing.Crossings() {
            @Override
            public boolean street(int x, int z) {
                return false;
            }

            @Override
            public boolean tunnel(int x, int z) {
                return true;
            }

            @Override
            public boolean blocked(BlockPos pos) {
                return false;
            }

            @Override
            public int lid(int x, int z) {
                return bridge.getOrDefault(ChunkPos.asLong(x, z), net.createhotsprings.town.TownRiver.OPEN);
            }
        };
        for (var chunk : chunks()) {
            var level = terrain(chunk, writes);
            var stream = HotRivers.place(level, chunk, plan, pos -> false).orElse(null);
            for (var column : plan.columns(chunk)) {
                if (column.kind() == HotRiverPlan.Kind.WATER && column.x() >= 260 && column.x() < 264) {
                    bridge.put(ChunkPos.asLong(column.x(), column.z()), column.top() + 1);
                    writes.put(new BlockPos(column.x(), column.top() + 1, column.z()), planks);
                    writes.put(new BlockPos(column.x(), column.top() + 2, column.z()), planks);
                    writes.put(new BlockPos(column.x(), column.floor(), column.z()), Blocks.AIR.defaultBlockState());
                }
            }
            RiverCrossing.mend(level, chunk, plan, stream, crossings, HotRiverGameTests::ground, (pos, laid) -> laid);
            for (var column : plan.columns(chunk)) {
                if (bridge.containsKey(ChunkPos.asLong(column.x(), column.z()))) {
                    var pos = new BlockPos(column.x(), column.top() + 1, column.z());
                    h.assertTrue(level.getBlockState(pos).equals(planks) && level.getBlockState(pos.above()).equals(planks), "The bridge is gone at " + pos);
                    h.assertTrue(level.getBlockState(pos.atY(column.floor())).blocksMotion(), "The bed is open at " + pos);
                }
            }
        }
        h.assertTrue(bridge.size() > 12, "A bridge over " + bridge.size() + " columns");
        h.succeed();
    }

    /** A pond on the hillside, higher than the river that runs through it. */
    private static final int POND_X = 290;
    private static final int POND_Z = 190 + (int) Math.round(18 * Math.sin(POND_X / 30.0));
    private static final int POND_TOP = ground(POND_X, POND_Z) + 6;

    private static boolean flooded(int x, int z) {
        return Math.hypot(x - POND_X, z - POND_Z) <= 26 && ground(x, z) < POND_TOP;
    }

    /** Where the water lies under the open sky, and not under a roof of rock. */
    private static boolean pond(int x, int z) {
        return flooded(x, z) && (x < 296 || x > 299);
    }

    /** No water of a pond may be left standing over the river, and what is left of a great pond keeps a shore. Any chunk may come first. */
    @GameTest(template = "empty")
    public static void pondsAreFilledUpWhereTheRiverCutsThem(GameTestHelper h) {
        var plan = plan(h);
        Map<BlockPos, BlockState> first = null;
        for (var order : List.of(chunks(), chunks().reversed())) {
            Map<BlockPos, BlockState> writes = new HashMap<>();
            for (int x = POND_X - 26; x <= POND_X + 26; x++) {
                for (int z = POND_Z - 26; z <= POND_Z + 26; z++) {
                    for (int y = ground(x, z); flooded(x, z) && y <= POND_TOP; y++) {
                        writes.put(new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
                    }
                    if (flooded(x, z) && !pond(x, z)) {
                        writes.put(new BlockPos(x, POND_TOP + 1, z), Blocks.STONE.defaultBlockState());
                    }
                }
            }
            for (var chunk : order) {
                var level = terrain(chunk, writes);
                var near = new ArrayList<HotRiverPlan.Column>();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        near.addAll(plan.columns(new ChunkPos(chunk.x + dx, chunk.z + dz)));
                    }
                }
                net.createhotsprings.river.RiverPonds.fill(level, chunk, near,
                    (x, z) -> pond(x, z) ? POND_TOP : net.createhotsprings.river.RiverPonds.DRY);
                HotRivers.place(level, chunk, plan, pos -> false);
            }
            var all = terrain(null, writes);
            int crossed = 0;
            for (var chunk : chunks()) {
                for (var column : plan.columns(chunk)) {
                    if (!flooded(column.x(), column.z())) {
                        continue;
                    }
                    var pos = new BlockPos(column.x(), column.surface(), column.z());
                    if (column.kind() == HotRiverPlan.Kind.WATER) {
                        crossed++;
                        h.assertTrue(all.getBlockState(pos).is(HSBlocks.HOT_STREAM.get()), "The river is cut by the pond at " + pos);
                    }
                    for (int y = column.floor(); y <= POND_TOP; y++) {
                        h.assertTrue(!all.getBlockState(pos.atY(y)).is(Blocks.WATER), "Water of the pond is left at " + pos.atY(y));
                    }
                }
            }
            int left = 0;
            for (var written : writes.entrySet()) {
                if (!written.getValue().is(Blocks.WATER)) {
                    continue;
                }
                left++;
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var beside = written.getKey().relative(side);
                    h.assertTrue(!flooded(beside.getX(), beside.getZ()) || !all.getBlockState(beside).isAir(), "The pond has no shore at " + beside);
                }
            }
            h.assertTrue(crossed > 40 && left > 200, "The river crosses " + crossed + " columns of a pond, and " + left + " blocks of water are left");
            h.assertTrue(first == null || first.equals(writes), "The ground does not depend on which chunk comes first");
            first = writes;
        }
        h.succeed();
    }

    /** Small ponds that are given to a chunk just before its river is dug leave nothing in the river, not in a chunk finished before either. */
    @GameTest(template = "empty")
    public static void puddlesAreFilledUpWhereTheRiverCutsThem(GameTestHelper h) {
        var plan = plan(h);
        var clean = build(plan, chunks());
        for (var order : List.of(chunks(), chunks().reversed())) {
            Map<BlockPos, BlockState> writes = new HashMap<>();
            var level = terrain(null, writes);
            int inRiver = 0;
            int over = 0;
            for (var chunk : order) {
                // One puddle for each chunk, on the river where it leaves the chunk or enters it, and where no other puddle has been.
                var middle = plan.columns(chunk).stream().filter(c -> c.kind() == HotRiverPlan.Kind.WATER && !c.falls()
                    && ground(c.x(), c.z()) > c.surface() && c.x() <= 340
                    && !writes.containsKey(new BlockPos(c.x(), ground(c.x(), c.z()), c.z()))).findFirst().orElse(null);
                for (int i = 0; middle != null && i < 25; i++) {
                    int x = middle.x() + i / 5 - 2;
                    int z = middle.z() + i % 5 - 2;
                    var pos = new BlockPos(x, ground(x, z), z);
                    if (i % 20 == 0 || i % 20 == 4 || writes.containsKey(pos)) {
                        continue;
                    }
                    writes.put(pos, Blocks.WATER.defaultBlockState());
                    writes.put(pos.below(), Blocks.COBBLESTONE.defaultBlockState());
                    inRiver += plan.columns(chunk).stream().anyMatch(c -> c.kind() == HotRiverPlan.Kind.WATER && c.x() == x && c.z() == z) ? 1 : 0;
                    over += new ChunkPos(pos).equals(chunk) ? 0 : 1;
                }
                var near = new ArrayList<HotRiverPlan.Column>();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        near.addAll(plan.columns(new ChunkPos(chunk.x + dx, chunk.z + dz)));
                    }
                }
                net.createhotsprings.river.RiverPonds.fill(level, chunk, near, (x, z) -> net.createhotsprings.river.RiverPonds.DRY);
                HotRivers.place(level, chunk, plan, pos -> false);
            }
            h.assertTrue(inRiver > 40 && over > 10, "Puddles lie in the river (" + inRiver + ") and over the edges of chunks (" + over + ")");
            for (var written : writes.entrySet()) {
                h.assertTrue(!written.getValue().is(Blocks.WATER), "Water of a puddle is left at " + written.getKey() + " beside " + plan.columns(new ChunkPos(written.getKey())).stream()
                    .filter(c -> Math.hypot(c.x() - written.getKey().getX(), c.z() - written.getKey().getZ()) < 1.5).toList());
            }
            for (var dug : clean.entrySet()) {
                h.assertTrue(!dug.getValue().is(HSBlocks.HOT_STREAM.get()) || dug.getValue().equals(writes.get(dug.getKey())),
                    "The river is cut by a puddle at " + dug.getKey());
            }
        }
        h.succeed();
    }

    private static PoolElementStructurePiece piece(GameTestHelper h, String name, BlockPos at, StructureTemplatePool.Projection projection) {
        var templates = h.getLevel().getStructureManager();
        var element = StructurePoolElement.legacy("village/plains/" + name).apply(projection);
        return new PoolElementStructurePiece(templates, element, at, 1, Rotation.NONE, element.getBoundingBox(templates, at, Rotation.NONE),
            LiquidSettings.APPLY_WATERLOGGING);
    }

    /** Only the house in the water is left out; without its middle a village needs enough others, and a building in one piece is given up. */
    @GameTest(template = "empty")
    public static void housesAreNotBuiltInTheRiver(GameTestHelper h) {
        var rigid = StructureTemplatePool.Projection.RIGID;
        var middle = piece(h, "town_centers/plains_fountain_01", new BlockPos(0, 70, 0), rigid);
        var street = piece(h, "streets/straight_01", new BlockPos(20, 70, 0), StructureTemplatePool.Projection.TERRAIN_MATCHING);
        var dry = piece(h, "houses/plains_small_house_1", new BlockPos(0, 70, 40), rigid);
        var wet = piece(h, "houses/plains_small_house_1", new BlockPos(40, 70, 0), rigid);
        var villager = piece(h, "villagers/unemployed", new BlockPos(42, 71, 2), rigid);
        List<StructurePiece> village = List.of(middle, street, dry, wet, villager);
        h.assertTrue(RiverCrossing.clear(village, box -> false) == village, "A village away from the river stays as it is");
        h.assertTrue(RiverCrossing.clear(village, box -> box.maxX() > 19).equals(List.of(middle, street, dry)), "The house in the river is left out");
        h.assertTrue(RiverCrossing.clear(village, box -> box.minX() < 19).isEmpty(), "One house makes no village");
        var third = piece(h, "houses/plains_small_house_1", new BlockPos(60, 70, 40), rigid);
        h.assertTrue(RiverCrossing.clear(List.of(middle, street, dry, wet, third), box -> box.minX() < 19 && box.minZ() < 19)
            .equals(List.of(street, dry, wet, third)), "A village stands without its middle");
        h.assertTrue(RiverCrossing.clear(List.of(middle), box -> true).isEmpty(), "No single building stands in the river");
        h.succeed();
    }

    /** The mountainside as a town sees it: the ground, with the river that is still to be dug. */
    private record Riverside(HotRiverPlan plan) implements TownTerrain {
        @Override
        public int ground(int x, int z) {
            return HotRiverGameTests.ground(x, z);
        }

        @Override
        public boolean wet(int x, int z) {
            return ground(x, z) < SEA_LEVEL;
        }

        @Override
        public int waterLine() {
            return SEA_LEVEL - 1;
        }

        @Override
        public TownStream stream(int minX, int minZ, int size) {
            return TownStream.of(List.of(plan), List.of(LAKE), minX, minZ, size);
        }
    }

    @GameTest(template = "empty")
    public static void aTownStandsByItsRiverAndLeavesTheWaterFree(GameTestHelper h) {
        var plan = plan(h);
        var middle = plan.town().orElseThrow();
        h.assertTrue(plan(h).town().equals(plan.town()), "The same place for the town every time");
        var water = new java.util.HashSet<BlockPos>();
        for (var chunk : chunks()) {
            for (var column : plan.columns(chunk)) {
                if (column.kind() != HotRiverPlan.Kind.BANK || column.lip()) {
                    water.add(new BlockPos(column.x(), 0, column.z()));
                }
            }
        }
        var springs = List.of(new TownPlanner.Spring(0, 340), new TownPlanner.Spring(1, 325));
        int towns = 0;
        for (int seed = 0; seed < 4; seed++) {
            var town = TownPlanner.plan(new Riverside(plan), middle.getX(), middle.getZ(), springs, 288, net.minecraft.util.RandomSource.create(seed));
            if (town == null) {
                continue;
            }
            towns++;
            TownGameTests.check(h, town, "the river, seed " + seed);
            for (var lots : List.of(town.lots(), town.towers())) {
                for (var lot : lots) {
                    for (int x = 0; x < lot.building().size.getX(); x++) {
                        for (int z = 0; z < lot.building().size.getZ(); z++) {
                            var at = lot.at(x, 0, z).atY(0);
                            h.assertTrue(!water.contains(at) && !LAKE.water(at.getX(), at.getZ()), lot.building() + " stands in the river at " + at);
                        }
                    }
                }
            }
        }
        h.assertTrue(towns >= 3, "Only " + towns + " of 4 towns found room by the river");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void aFallIsAsBroadAsItsRiver(GameTestHelper h) {
        int falls = 0;
        for (long seed = 1; seed <= 6; seed++) {
            var plan = HotRiverPlan.survey(seed, 0, 0, SIZE, HotRiverGameTests::ground, SEA_LEVEL, (x, z) -> 273.15, List.of(LAKE), List.of(lakeHead(h)));
            var surfaces = new HashMap<Long, Integer>();
            for (var chunk : chunks()) {
                for (var column : plan.columns(chunk)) {
                    if (column.kind() == HotRiverPlan.Kind.WATER) {
                        surfaces.put(ChunkPos.asLong(column.x(), column.z()), column.surface());
                    }
                }
            }
            var course = plan.rivers().getFirst().course();
            for (int i = 3; i + 2 < course.size(); i++) {
                var lip = course.get(i - 1);
                if (lip.getY() - course.get(i).getY() < 3 || course.get(i - 3).getY() != lip.getY()) {
                    continue;
                }
                falls++;
                double alongX = course.get(i + 2).getX() - course.get(i - 3).getX();
                double alongZ = course.get(i + 2).getZ() - course.get(i - 3).getZ();
                double length = Math.hypot(alongX, alongZ);
                for (int side = -1; side <= 1; side++) {
                    // A block before the lip there is water of the upper reach, or dry bank where the river is narrow, but never the pool below.
                    int x = Mth.floor(lip.getX() + .5 - alongX / length - side * 1.5 * alongZ / length);
                    int z = Mth.floor(lip.getZ() + .5 - alongZ / length + side * 1.5 * alongX / length);
                    h.assertTrue(surfaces.getOrDefault(ChunkPos.asLong(x, z), Integer.MAX_VALUE) >= lip.getY(),
                        "The pool under the fall at " + lip + " eats into its lip at " + x + ", " + z + ", seed " + seed);
                }
            }
        }
        h.assertTrue(falls >= 6, "Every river falls over the cliff: " + falls);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void aTallFallOpensOnItsWayDown(GameTestHelper h) {
        int top = 43;
        // A river four blocks broad runs south over a cliff.
        FallFan.Columns columns = (x, z) -> x < 0 || x > 3 || z < -4 || z > 4 ? null
            : z < 0 ? new StreamChunk.Water(x & 15, z & 15, top - 2, top, top, 0, 8, 0)
            : new StreamChunk.Water(x & 15, z & 15, -2, 0, z == 0 ? top : 0, 0, 8, 0);
        var fan = new FallFan.Falls(columns).at(0, 0);
        for (int x = 0; x < 4; x++) {
            var same = new FallFan.Falls(columns).at(x, 0);
            h.assertTrue(fan.x() == same.x() && fan.z() == same.z() && fan.half() == same.half() && fan.strength() == same.strength()
                && fan.out().equals(same.out()), "Every column finds the same fall: " + x + ", " + same);
        }
        h.assertTrue(fan.half() == 2 && fan.out().y == 1, "The fall is as broad as the river and faces away from it: " + fan);
        h.assertTrue(fan.opened(0, top) == 0, "The water leaves the lip as broad as the river");
        for (int fallen = 1; fallen <= 300; fallen++) {
            float step = fan.opened(fallen, 300) - fan.opened(fallen - 1, 300);
            h.assertTrue(step > 0, "Ever broader on the way down: " + fallen);
            h.assertTrue(step > fan.opened(fallen + 1, 300) - fan.opened(fallen, 300), "Steeper and steeper, without a kink: " + fallen);
            h.assertTrue(fan.opened(fallen, 300) < FallFan.WIDEST, "Within the chunks around it: " + fallen);
        }
        h.assertTrue(fan.opened(2, top) > .15f * fan.opened(top, top), "It opens from the lip on: " + fan.opened(2, top));
        h.assertTrue(fan.breadth(4, 4) == 1 && fan.breadth(top, top) > 2.5f, "Low falls stay narrow, tall ones open: " + fan.breadth(top, top));
        var left = fan.drift(0, 0, top, top, .5f);
        var right = fan.drift(4, 0, top, top, .5f);
        h.assertTrue(left.x < -2 && Math.abs(left.x + right.x) < 1e-3 && left.y > 0 && left.y == right.y, "To both sides and away from the rock");
        h.assertTrue(fan.drift(2, 0, top, top, .5f).x == 0, "The middle falls straight");
        h.succeed();
    }
}
