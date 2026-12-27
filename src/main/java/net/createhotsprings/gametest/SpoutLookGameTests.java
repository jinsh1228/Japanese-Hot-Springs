package net.createhotsprings.gametest;

import static net.createhotsprings.gametest.BathGameTests.*;

import java.util.List;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.bath.RimSpoutBlock;
import net.createhotsprings.registry.HSDecor;
import net.createhotsprings.registry.HSItems;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The spout takes the look of a full block and gives it back, whatever else becomes of it, and shows the water that runs out of it. */
@GameTestHolder(CreateHotSprings.MOD_ID)
@PrefixGameTestTemplate(false)
public class SpoutLookGameTests {
    private static void use(GameTestHelper h, Player player, ItemStack stack) {
        use(h, player, stack, Direction.WEST);
    }

    private static void use(GameTestHelper h, Player player, ItemStack stack, Direction side) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var pos = h.absolutePos(SPOUT);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).relative(side, .5), side, pos, false);
        h.getLevel().getBlockState(pos).useItemOn(stack, h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
    }

    @GameTest(template = "empty")
    public static void aSpoutLooksLikeTheBlockItIsGiven(GameTestHelper h) {
        buildBath(h);
        h.runAfterDelay(3, () -> {
            var level = h.getLevel();
            var pos = h.absolutePos(SPOUT);
            var spout = spout(h);
            var player = h.makeMockPlayer(GameType.SURVIVAL);
            spout.pour(hotSpringWater(chloride(h, 41), 5000, 314.15), IFluidHandler.FluidAction.EXECUTE);

            use(h, player, new ItemStack(Items.TORCH));
            use(h, player, new ItemStack(Items.OAK_SLAB));
            use(h, player, new ItemStack(Items.CHEST));
            h.assertTrue(spout.look() == null, "Only full blocks without data fit");
            var logs = new ItemStack(Items.OAK_LOG, 3);
            use(h, player, logs);
            h.assertTrue(spout.look() != null && spout.look().is(Blocks.OAK_LOG) && logs.getCount() == 2, "It takes one block and its look");
            h.assertTrue(level.getBlockState(pos).getSoundType(level, pos, null) == Blocks.OAK_LOG.defaultBlockState().getSoundType(), "and its sound");
            h.assertTrue(!h.getBlockState(SPOUT).getValue(RimSpoutBlock.CLEAR), "A log hides what is behind it");
            use(h, player, new ItemStack(Items.STONE));
            h.assertTrue(spout.look().is(Blocks.OAK_LOG), "A second block does not go over the first");
            h.assertTrue(spout.water().amount() == 5000 && spout.shape().whole(), "The bath stays as it is");
            var drops = Block.getDrops(h.getBlockState(SPOUT), level, pos, spout);
            h.assertTrue(drops.stream().map(ItemStack::getItem).toList().equals(List.of(HSItems.BATH_SPOUT.get(), Items.OAK_LOG)), "Both drop: " + drops);

            var saved = spout.saveWithoutMetadata(level.registryAccess());
            spout.loadWithComponents(saved, level.registryAccess());
            h.assertTrue(spout.look().is(Blocks.OAK_LOG) && spout.lookItem().is(Items.OAK_LOG), "It is saved");

            use(h, player, new ItemStack(HSItems.FLUME_WRENCH.get()));
            h.assertTrue(spout.look() == null && player.getInventory().countItem(Items.OAK_LOG) == 1, "A wrench gives it back, once");
            h.assertTrue(Block.getDrops(h.getBlockState(SPOUT), level, pos, spout).size() == 1, "and it no longer drops");

            use(h, player, new ItemStack(Items.GLASS));
            h.assertTrue(h.getBlockState(SPOUT).getValue(RimSpoutBlock.CLEAR), "Glass can be seen through");
            use(h, player, new ItemStack(HSItems.FLUME_WRENCH.get()));
            use(h, player, new ItemStack(Items.GLOWSTONE));
            h.assertTrue(level.getBlockState(pos).getLightEmission(level, pos) == 15, "Glowstone shines");
            use(h, player, new ItemStack(HSItems.FLUME_WRENCH.get()), Direction.UP);
            h.assertTrue(spout.mouthless() && spout.look() != null, "On the side with the mouth a wrench takes the mouth alone");
            var bare = spout.saveWithoutMetadata(level.registryAccess());
            spout.setMouthless(false);
            spout.loadWithComponents(bare, level.registryAccess());
            h.assertTrue(spout.mouthless(), "which is saved");
            use(h, player, new ItemStack(HSItems.FLUME_WRENCH.get()), Direction.UP);
            h.assertTrue(!spout.mouthless(), "and sets it back");
            use(h, player, new ItemStack(HSItems.FLUME_WRENCH.get()));
            use(h, player, new ItemStack(HSDecor.get("bath_boulder")));
            h.assertTrue(spout.look() != null && spout.look().is(HSDecor.get("bath_boulder")), "The boulder of an open-air bath fits");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void waterRunsFromTheMouthWhileItComesIn(GameTestHelper h) {
        buildBath(h);
        var running = new boolean[] {true};
        h.onEachTick(() -> {
            var pipe = inlet(h, Direction.WEST);
            if (running[0] && pipe != null) {
                pipe.fill(hotSpringWater(chloride(h, 60), 8, 333.15), IFluidHandler.FluidAction.EXECUTE);
            }
        });
        h.startSequence()
            .thenIdle(90)
            .thenExecute(() -> {
                // The first measure may hold a few ticks less, and a tenth less is kept as it looks the same.
                near(h, spout(h).spoutFlow(), 40, 4, "Eight millibuckets a tick are forty every five ticks");
                var stream = spout(h).spoutStream();
                h.assertTrue(spout(h).raised() && stream != null && !stream.drowned(), "It falls from the raised mouth");
                near(h, stream.lip(), h.absolutePos(SPOUT).getY() + 19 / 16.0, .001, "above the rim");
                spout(h).setMouthless(true);
                int before = spout(h).water().amount();
                inlet(h, Direction.WEST).fill(hotSpringWater(chloride(h, 60), 8, 333.15), IFluidHandler.FluidAction.EXECUTE);
                h.assertTrue(spout(h).spoutStream() == null && spout(h).water().amount() == before + 8, "Without its mouth no stream falls, but water comes in");
                spout(h).setMouthless(false);
                h.setBlock(SPOUT.above(), Blocks.STONE);
                h.assertTrue(!spout(h).raised(), "Under a block the mouth sits in the front");
                running[0] = false;
            })
            .thenIdle(82)
            .thenExecute(() -> h.assertTrue(spout(h).spoutFlow() == 0 && spout(h).spoutStream() == null, "It stops with the water"))
            .thenSucceed();
    }
}
