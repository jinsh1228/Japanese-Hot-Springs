package net.createhotsprings.gametest;

import static net.createhotsprings.gametest.BathGameTests.SPOUT;
import static net.createhotsprings.gametest.BathGameTests.buildBath;
import static net.createhotsprings.gametest.BathGameTests.chloride;
import static net.createhotsprings.gametest.BathGameTests.hotSpringWater;
import static net.createhotsprings.gametest.BathGameTests.near;
import static net.createhotsprings.gametest.BathGameTests.water;

import java.util.Map;
import java.util.Set;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.createhotsprings.bath.BathSpoutBlockEntity.Label;
import net.createhotsprings.bath.BathWater;
import net.createhotsprings.bath.CloudyMineral;
import net.createhotsprings.flow.PipeStream;
import net.createhotsprings.registry.HSComponents;
import net.createhotsprings.spring.SpringClassification;
import net.createhotsprings.spring.SpringType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Plain water becomes as good as the hot spring whose yunohana is stirred in, by its minerals alone. */
@GameTestHolder(CreateHotSprings.MOD_ID)
@PrefixGameTestTemplate(false)
public class YunohanaBathGameTests {
    private static final Map<CloudyMineral, Set<SpringType>> MADE = Map.of(
        CloudyMineral.SULFUR, Set.of(SpringType.SULFUR),
        CloudyMineral.IRON, Set.of(SpringType.IRON),
        CloudyMineral.LIME, Set.of(SpringType.CHLORIDE, SpringType.HYDROGEN_CARBONATE, SpringType.SULFATE),
        CloudyMineral.ALUM, Set.of(SpringType.ACIDIC),
        CloudyMineral.SILICA, Set.of(SpringType.SIMPLE));

    private static Set<SpringType> types(BathWater water) {
        return SpringClassification.of(water.analysis().orElseThrow()).types();
    }

    @GameTest(template = "empty")
    public static void oneYunohanaMakesAHotSpringOfPlainWater(GameTestHelper h) {
        buildBath(h);
        h.runAfterDelay(3, () -> {
            var bath = (BathSpoutBlockEntity) h.getBlockEntity(SPOUT);
            for (var mineral : CloudyMineral.values()) {
                bath.water().clear();
                bath.pour(water(9000, 314.15), FluidAction.EXECUTE);
                h.assertTrue(bath.water().analysis().isEmpty() && !bath.conditions().healing(), "Warm water alone does nothing");
                h.assertTrue(bath.stirIn(mineral) == BathSpoutBlockEntity.Stirred.STIRRED, mineral + " goes into plain water");
                var made = MADE.get(mineral);
                h.assertTrue(types(bath.water()).equals(made), mineral + " makes " + types(bath.water()));
                h.assertTrue(bath.conditions().healing() && bath.conditions().regenerating() && made.stream().allMatch(bath.conditions()::has), "with the effects");
                h.assertTrue(bath.water().hotSpring() && bath.analyzed(), "It counts as a hot spring of a known kind");
                h.assertTrue((bath.water().ph() < 3) == (mineral == CloudyMineral.ALUM), "Only alum is acidic: " + bath.water().ph());
                h.assertTrue(bath.water().mainSpring().isEmpty() && bath.labels().contains(Label.BATH_ADDITIVE)
                    && !bath.labels().contains(Label.SOURCE_FLOWING), "but no spring is named, and an additive is posted: " + bath.labels());

                // Out through a drain and back.
                var drained = bath.water().stack(3000);
                h.assertTrue(drained.get(HSComponents.SPRING.get()).stirred(), "Drained water knows that it rose nowhere");
                var other = new BathWater();
                other.add(BathWater.Incoming.of(drained).orElseThrow(), 3000, 9000);
                h.assertTrue(types(other).equals(made) && other.mainSpring().isEmpty() && other.additiveShare() == 1, "and keeps what it is");
                near(h, other.addedWaterShare(), 1, 1e-9, "all of it added water");
                var loaded = new BathWater();
                loaded.load(other.save());
                h.assertTrue(loaded.analysis().equals(other.analysis()), "It is saved");
                other.add(BathWater.Incoming.of(water(6000, 314.15)).orElseThrow(), 6000, 9000);
                h.assertTrue(!types(other).equals(made) && !other.hotSpring(), "Plain water dilutes it away: " + types(other));
            }
            bath.water().clear();
            bath.pour(hotSpringWater(chloride(h, 41), 9000, 314.15), FluidAction.EXECUTE);
            var before = bath.water().analysis();
            h.assertTrue(bath.stirIn(CloudyMineral.IRON) == BathSpoutBlockEntity.Stirred.OTHER_SPRING
                && bath.stirIn(CloudyMineral.LIME) == BathSpoutBlockEntity.Stirred.STIRRED && bath.water().analysis().equals(before),
                "In spring water the kinds without sulfur only change the look");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void warmPlainWaterFallsFromAnOpenPipeIntoTheBath(GameTestHelper h) {
        buildBath(h);
        var pipe = new BlockPos(3, 4, 2);
        var stream = new PipeStream(h.absolutePos(pipe), Direction.DOWN);
        h.onEachTick(() -> stream.tick(h.getLevel()));
        h.runAfterDelay(3, () -> {
            h.assertTrue(!PipeStream.carries(new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER, 100)),
                "Ordinary water is left to Create");
            h.assertTrue(stream.fill(water(600, 314.15), false) > 0, "Warm water goes into the stream");
        });
        h.runAfterDelay(30, () -> {
            var bath = (BathSpoutBlockEntity) h.getBlockEntity(SPOUT);
            h.assertTrue(bath.water().amount() == 600 && bath.water().kelvin() > 311, "It lands in the bath, still warm: " + bath.water().amount());
            h.succeed();
        });
    }
}
