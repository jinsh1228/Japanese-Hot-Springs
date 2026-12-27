package net.createhotsprings.gametest;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.bath.BathShape;
import net.createhotsprings.bath.BathSpoutBlock;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.createhotsprings.bath.PoolCover;
import net.createhotsprings.registry.HSBlocks;
import net.createhotsprings.river.HotStreamBlock;
import net.createhotsprings.river.HotStreams;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Rivers that players dig from natural pools and lakes. */
@GameTestHolder(CreateHotSprings.MOD_ID)
@PrefixGameTestTemplate(false)
public class PoolOutletGameTests {
    /** Time for the pool to look at its shore and for the water to run as far as it can. */
    private static final int SETTLED = 100;
    private static final BlockPos VENT = new BlockPos(0, 3, 2);
    /** The middle of the eastern shore. */
    private static final BlockPos SHORE = new BlockPos(4, 3, 2);

    private static void fill(GameTestHelper h, int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
        for (var pos : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) {
            h.setBlock(pos.immutable(), block);
        }
    }

    /** A pool of 3×3 blocks in a plain of stone whose top is as high as the water. */
    private static void pool(GameTestHelper h) {
        fill(h, 0, 0, 0, 15, 3, 4, Blocks.STONE);
        fill(h, 1, 3, 1, 3, 3, 3, Blocks.AIR);
        NaturalPoolGameTests.placeSpring(h, VENT, 62, 6);
        h.setBlock(VENT, HSBlocks.SPRING_VENT.get().defaultBlockState().setValue(BathSpoutBlock.FACING, Direction.EAST));
    }

    private static BathSpoutBlockEntity vent(GameTestHelper h) {
        return (BathSpoutBlockEntity) h.getBlockEntity(VENT);
    }

    private static void full(GameTestHelper h, int columns) {
        full(h, columns, columns);
    }

    private static void full(GameTestHelper h, int columns, int blocks) {
        var vent = vent(h);
        h.assertTrue(vent.shape().whole() && vent.shape().columns().size() == columns, columns + " blocks of water: " + vent.shape());
        h.assertTrue(vent.water().amount() == blocks * 1000 && vent.capacity() == blocks * 1000, "And full: " + vent.water().amount());
        BathGameTests.assertBalanced(h, vent);
    }

    private static int amount(GameTestHelper h, BlockPos pos) {
        var state = h.getBlockState(pos);
        return state.is(HSBlocks.HOT_STREAM.get()) ? state.getFluidState().getAmount() : 0;
    }

    private static void dig(GameTestHelper h, BlockPos pos) {
        h.getLevel().destroyBlock(h.absolutePos(pos), false);
    }

    private static void dry(GameTestHelper h) {
        for (var pos : BlockPos.betweenClosed(0, 0, 0, 15, 4, 4)) {
            h.assertTrue(amount(h, pos) == 0, "No water is left at " + pos.toShortString());
        }
    }

    /** A shore dug open lets a river out down the slope. The pool stays full, and when the shore is mended the river dries up. */
    @GameTest(template = "empty", batch = "pool_outlet", timeoutTicks = 600)
    public static void aPoolRunsOutWhereItsShoreIsDug(GameTestHelper h) {
        pool(h);
        // A bed that goes down one step and leaves the plain at its end.
        fill(h, 5, 3, 2, 15, 3, 2, Blocks.AIR);
        fill(h, 8, 2, 2, 15, 2, 2, Blocks.AIR);
        h.startSequence()
            .thenIdle(25)
            .thenExecute(() -> {
                full(h, 9);
                dig(h, SHORE);
            })
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 9);
                var vent = vent(h);
                h.assertTrue(vent.shape().outlets().equals(java.util.List.of(new BathShape.Outlet(h.absolutePos(SHORE), Direction.EAST))), "One outlet: " + vent.shape().outlets());
                h.assertTrue(HotStreamBlock.outlet(h.getBlockState(SHORE)) && amount(h, SHORE) == 8, "Water in the gap: " + h.getBlockState(SHORE));
                h.assertTrue(HotStreamBlock.current(h.getBlockState(SHORE)).x > .9, "It runs out of the pool");
                for (int i = 1; i <= 3; i++) {
                    h.assertTrue(amount(h, SHORE.east(i)) == 8 - i, "It runs on: " + i + " " + h.getBlockState(SHORE.east(i)));
                }
                h.assertTrue(HotStreamBlock.spilledFall(h.getBlockState(new BlockPos(8, 2, 2))) && amount(h, new BlockPos(14, 2, 2)) == 2, "Down the step and seven blocks further");
                var reach = HotStreams.reach(h.getLevel(), h.absolutePos(new BlockPos(12, 2, 2))).orElseThrow();
                BathGameTests.near(h, reach.kelvin(), vent.water().kelvin(), 0, "As hot as the pool");
                h.assertTrue(vent.water().mainSpring().filter(reach.water()::equals).isPresent() && !reach.poured(), "The same water, and running");
                h.assertTrue(vent.spillEdges().isEmpty(), "None runs over the rim any more");
                h.assertTrue(BathShape.load(vent.shape().save()).equals(vent.shape()), "The outlets are saved with the shape");
                // As after the world was closed and opened.
                var saved = vent.saveWithoutMetadata(h.getLevel().registryAccess());
                vent.loadWithComponents(saved, h.getLevel().registryAccess());
            })
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 9);
                h.assertTrue(amount(h, SHORE) == 8 && amount(h, new BlockPos(14, 2, 2)) == 2, "It still runs");
                h.setBlock(SHORE, Blocks.STONE);
            })
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 9);
                h.assertTrue(vent(h).shape().outlets().isEmpty(), "Whole again");
                dry(h);
            })
            .thenSucceed();
    }

    /** A trench closed all round is part of the pool. Where its end is opened the river begins there, and a dam gives the water back to the pool. */
    @GameTest(template = "empty", batch = "pool_outlet_trench", timeoutTicks = 700)
    public static void aTrenchLeadsTheWaterToWhereTheRiverBegins(GameTestHelper h) {
        pool(h);
        fill(h, 9, 2, 0, 15, 3, 4, Blocks.AIR);
        h.startSequence()
            .thenIdle(25)
            .thenExecute(() -> {
                for (int i = 0; i < 4; i++) {
                    dig(h, SHORE.east(i));
                }
            })
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 13);
                h.assertBlockPresent(Blocks.AIR, SHORE);
                dig(h, SHORE.east(4));
            })
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 13);
                h.assertTrue(HotStreamBlock.outlet(h.getBlockState(SHORE.east(4))) && HotStreamBlock.spilledFall(h.getBlockState(new BlockPos(9, 2, 2))),
                    "A fall at the end of the trench: " + h.getBlockState(new BlockPos(9, 2, 2)));
                // A dam a block further out.
                fill(h, 9, 2, 0, 9, 3, 4, Blocks.STONE);
            })
            .thenIdle(300)
            .thenExecute(() -> {
                full(h, 14);
                dry(h);
            })
            .thenSucceed();
    }

    /** A hole in the bed lets water fall into the cave under it. Breaking the vent ends pool and river. */
    @GameTest(template = "empty", batch = "pool_outlet_bed", timeoutTicks = 500)
    public static void aPoolRunsThroughAHoleInItsBed(GameTestHelper h) {
        pool(h);
        fill(h, 2, 1, 2, 8, 1, 2, Blocks.AIR);
        var hole = new BlockPos(2, 2, 2);
        h.startSequence()
            .thenIdle(25)
            .thenExecute(() -> dig(h, hole))
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 9);
                h.assertTrue(HotStreamBlock.spilledFall(h.getBlockState(hole)) && HotStreamBlock.spilledFall(h.getBlockState(hole.below())), "It falls through the hole");
                h.assertTrue(amount(h, new BlockPos(5, 1, 2)) == 5, "And runs along the cave: " + java.util.stream.IntStream.range(2, 9).mapToObj(x -> h.getBlockState(new BlockPos(x, 1, 2))).toList());
                dig(h, VENT);
            })
            .thenIdle(SETTLED)
            .thenExecute(() -> dry(h))
            .thenSucceed();
    }

    /** What cannot let water through does not empty the pool either, although it is no wall of a bath. */
    @GameTest(template = "empty", batch = "pool_outlet_glass", timeoutTicks = 200)
    public static void anyBlockInTheShoreHoldsTheWater(GameTestHelper h) {
        pool(h);
        h.startSequence()
            .thenIdle(25)
            .thenExecute(() -> h.setBlock(SHORE, Blocks.GLASS))
            .thenIdle(SETTLED)
            .thenExecute(() -> {
                full(h, 9);
                h.assertTrue(vent(h).shape().outlets().isEmpty(), "Nothing runs out");
            })
            .thenSucceed();
    }

    /** Ordinary water that is poured into a pool, still or running, leaves no hole in it, and the client knows which cells not to draw it in. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void ordinaryWaterIsLostInThePool(GameTestHelper h) {
        pool(h);
        var middle = new BlockPos(2, 3, 2);
        var deep = middle.below();
        h.setBlock(deep, Blocks.AIR);
        h.startSequence().thenIdle(SETTLED).thenExecute(() -> {
            full(h, 9, 10);
            h.setBlock(middle, Blocks.WATER);
        }).thenIdle(SETTLED).thenExecute(() -> {
            h.assertTrue(h.getBlockState(middle).getFluidState().isSource(), "The water stays where it was poured");
            h.assertTrue(!h.getBlockState(middle.east()).getFluidState().isEmpty(), "And runs over the bed as ever");
            full(h, 9, 10);
            h.assertTrue(vent(h).shape().outlets().isEmpty(), "Nothing runs out");

            var level = h.getLevel();
            var vent = h.absolutePos(VENT);
            PoolCover.show(level, vent, vent(h).shape(), h.absolutePos(middle).getY());
            h.assertTrue(PoolCover.covers(h.absolutePos(middle)) && PoolCover.covers(h.absolutePos(deep)) && PoolCover.covers(h.absolutePos(middle.east())),
                "The water of the pool covers it");
            h.assertFalse(PoolCover.covers(h.absolutePos(middle.above())) || PoolCover.covers(h.absolutePos(middle.east().below()))
                || PoolCover.covers(h.absolutePos(SHORE)), "But nothing over, under or beside the pool");
            PoolCover.hide(level, vent);
            h.assertFalse(PoolCover.covers(h.absolutePos(middle)), "Nothing is covered when the pool is gone");
            h.setBlock(middle, Blocks.AIR);
        }).thenIdle(SETTLED).thenExecute(() -> full(h, 9, 10)).thenSucceed();
    }
}
