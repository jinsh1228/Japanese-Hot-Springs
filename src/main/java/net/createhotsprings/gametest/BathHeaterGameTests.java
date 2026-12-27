package net.createhotsprings.gametest;

import static net.createhotsprings.gametest.BathGameTests.*;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import net.createhotsprings.bath.BathDrainBlockEntity;
import net.createhotsprings.bath.BathFilterBlock;
import net.createhotsprings.bath.BathFilterBlockEntity;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.createhotsprings.bath.DrainMode;
import net.createhotsprings.boiler.BathHeaterBlock;
import net.createhotsprings.boiler.BathHeaterBlockEntity;
import net.createhotsprings.boiler.BathHeaters;
import net.createhotsprings.boiler.SteamSource;
import net.createhotsprings.flow.PipedWater;
import net.createhotsprings.registry.HSBlocks;
import net.createhotsprings.registry.HSComponents;
import net.createhotsprings.spring.WaterTemperature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The bath heater makes a boiler of a Create tank, gives water the heat Create's own rules allow and no more, and keeps a circulation warm. */
@PrefixGameTestTemplate(false)
public class BathHeaterGameTests {
    private static final String NAMESPACE = "japanese_hot_springs";

    /** Four tanks side by side, the least that make a boiler of one level, with a kindled burner under the first. */
    private static void boiler(GameTestHelper h, BlockPos corner, int height, int burners) {
        for (int i = 0; i < 4; i++) {
            var at = corner.offset(i % 2, 0, i / 2);
            if (i < burners) {
                burner(h, at.below());
            }
            for (int y = 0; y < height; y++) {
                h.setBlock(at.above(y), AllBlocks.FLUID_TANK.get());
            }
        }
    }

    private static void burner(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos, AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.KINDLED));
        ((com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity) h.getBlockEntity(pos)).tick();
        BlazeBurnerBlock.tryInsert(h.getBlockState(pos), h.getLevel(), h.absolutePos(pos),
            net.minecraft.world.item.Items.COAL.getDefaultInstance(), false, false, false);
    }

    private static int feed(GameTestHelper h, BlockPos tank, FluidStack water) {
        return port(h, tank, Direction.UP).fill(water, FluidAction.EXECUTE);
    }

    private static FluidTankBlockEntity tank(GameTestHelper h, BlockPos tank) {
        return ((FluidTankBlockEntity) h.getBlockEntity(tank)).getControllerBE();
    }

    private static FluidStack held(GameTestHelper h, BlockPos tank) {
        return tank(h, tank).getTankInventory().getFluid();
    }

    private static BathHeaterBlockEntity heater(GameTestHelper h, BlockPos pos, Direction facing, Direction outlet) {
        h.setBlock(pos, BathHeaters.BLOCK.get().facing(facing, outlet));
        return (BathHeaterBlockEntity) h.getBlockEntity(pos);
    }

    private static IFluidHandler port(GameTestHelper h, BlockPos pos, Direction side) {
        return h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, h.absolutePos(pos), side);
    }

    @GameTest(templateNamespace = NAMESPACE, template = "empty")
    public static void thePipeOfAHeaterLiesAlongItsTankEveryWayRound(GameTestHelper h) {
        var block = BathHeaters.BLOCK.get();
        for (var facing : Direction.values()) {
            for (var side : Direction.values()) {
                if (side.getAxis() == facing.getAxis()) {
                    continue;
                }
                var state = block.facing(facing, side);
                h.assertTrue(BathHeaterBlock.outlet(state) == side && state.getValue(BathHeaterBlock.FACING) == facing,
                    "On the " + facing + " side a pipe can run to the " + side);
                for (var turn : net.minecraft.world.level.block.Rotation.values()) {
                    h.assertTrue(BathHeaterBlock.outlet(state.rotate(turn)) == turn.rotate(side), "The pipe turns with a structure");
                }
            }
        }
        h.succeed();
    }

    @GameTest(templateNamespace = NAMESPACE, template = "empty", batch = "bath_heater", timeoutTicks = 300)
    public static void aHeaterMakesABoilerAndGivesItsHeatAndNoMore(GameTestHelper h) {
        var tank = new BlockPos(4, 2, 1);
        var at = new BlockPos(3, 2, 1);
        boiler(h, tank, 1, 1);
        var heater = heater(h, at, Direction.WEST, Direction.SOUTH);
        h.startSequence()
            .thenIdle(10)
            .thenExecute(() -> {
                var boiler = ((FluidTankBlockEntity) h.getBlockEntity(tank)).getControllerBE().boiler;
                h.assertTrue(boiler.isActive() && boiler.attachedEngines == 0, "The heater alone makes a boiler of the tank");
                h.assertTrue(((SteamSource) boiler).hotSprings$heaters() == 1, "It is counted once");
                h.assertTrue(port(h, at, Direction.EAST) == null && port(h, at, Direction.WEST) == null && port(h, at, Direction.NORTH) == null,
                    "The heater has one mouth");
                h.assertTrue(feed(h, tank, new FluidStack(Fluids.LAVA, 100)) == 0, "No lava");
                h.assertTrue(((SteamSource) boiler).hotSprings$free(4) == 0, "An empty boiler gives no steam");
                h.assertTrue(feed(h, tank, hotSpringWater(chloride(h, 30), 1500, 303.15)) == 1000 && held(h, tank).getAmount() == 1000,
                    "Water is pumped into the tank and stays, as much as the heater works with");
                h.assertTrue(port(h, tank, Direction.UP).drain(1000, FluidAction.SIMULATE).isEmpty(), "Only the heater takes it out");
                h.assertTrue(port(h, at, Direction.SOUTH).fill(hotSpringWater(chloride(h, 30), 1000, 303.15), FluidAction.EXECUTE) == 0,
                    "and not at the front");
            })
            .thenIdle(60)
            .thenExecute(() -> {
                var hot = heater.hot();
                near(h, WaterTemperature.kelvin(hot), 315.15, .11, "What has passed is as warm as it was set");
                // One level is 418 joules a tick: 8.3 mB warmed by 12 degrees.
                double joules = hot.getAmount() * 12 * 4.18;
                h.assertTrue(joules > 418 * 50 && joules <= 418 * 62, "One burner's heat went into the water: " + joules + " J in 60 ticks");
                near(h, WaterTemperature.kelvin(held(h, tank)), 303.15, .01, "The rest waits as cold as it came");
                h.assertTrue(held(h, tank).getAmount() + hot.getAmount() == 1000, "No water is lost");
                h.assertTrue(hot.get(HSComponents.SPRING.get()).equals(chloride(h, 30)), "The minerals stay");
                h.assertTrue(port(h, at, Direction.SOUTH).drain(1000, FluidAction.EXECUTE).getAmount() == hot.getAmount(), "It comes out at the front");
                h.setBlock(tank.below(), Blocks.STONE);
                com.simibubi.create.content.fluids.tank.FluidTankBlock.updateBoilerState(h.getBlockState(tank), h.getLevel(), h.absolutePos(tank));
            })
            .thenIdle(5)
            .thenExecute(() -> port(h, at, Direction.SOUTH).drain(1000, FluidAction.EXECUTE))
            .thenIdle(20)
            .thenExecute(() -> {
                var saved = heater.saveWithoutMetadata(h.getLevel().registryAccess());
                h.assertTrue(!saved.contains("Cold"), "The heater holds no cold water");
                saved.put("Cold", hotSpringWater(chloride(h, 30), 300, 303.15).save(h.getLevel().registryAccess()));
                int before = held(h, tank).getAmount();
                heater.loadWithComponents(saved, h.getLevel().registryAccess());
                heater.tick();
                h.assertTrue(held(h, tank).getAmount() == before + 300, "What an older heater held goes into the tank");
                var boiler = tank(h, tank).boiler;
                boiler.read(boiler.write(), 4);
                h.assertTrue(((SteamSource) boiler).hotSprings$heaters() == 1, "The heaters are saved with the boiler");
                h.assertTrue(heater.hot().isEmpty(), "Without a fire nothing passes: " + heater.hot().getAmount());
                h.setBlock(at, Blocks.AIR);
                h.assertTrue(!tank(h, tank).boiler.isActive(), "Without its heater the tank is a tank");
                h.assertTrue(port(h, tank, Direction.UP).drain(1000, FluidAction.SIMULATE).getAmount() == held(h, tank).getAmount(), "that gives its water back");
            })
            .thenSucceed();
    }

    @GameTest(templateNamespace = NAMESPACE, template = "empty", batch = "bath_heater", timeoutTicks = 200)
    public static void heatersShareTheSteamThatEnginesLeave(GameTestHelper h) {
        // Eight tanks and two burners: two levels.
        var tank = new BlockPos(4, 1, 1);
        h.setBlock(tank.below(), Blocks.AIR);
        boiler(h, tank, 2, 2);
        var one = heater(h, new BlockPos(3, 1, 1), Direction.WEST, Direction.SOUTH);
        var two = heater(h, new BlockPos(3, 2, 2), Direction.WEST, Direction.SOUTH);
        var before = new int[1];
        h.startSequence()
            .thenIdle(12)
            .thenExecute(() -> {
                h.assertTrue(feed(h, tank, water(5000, 283.15)) == 2000, "Eight tanks work with twice as much");
            })
            .thenIdle(40)
            .thenExecute(() -> {
                h.assertTrue(held(h, tank).getAmount() + one.hot().getAmount() + two.hot().getAmount() == 2000, "Heaters boil no water off");
                near(h, one.hot().getAmount(), two.hot().getAmount(), 8, "Two heaters get as much each");
                double joules = (one.hot().getAmount() + two.hot().getAmount()) * 32 * 4.18;
                h.assertTrue(joules > 836 * 34 && joules <= 836 * 42, "Two levels between them: " + joules);
                h.setBlock(new BlockPos(6, 1, 1), AllBlocks.STEAM_ENGINE.getDefaultState()
                    .setValue(BlockStateProperties.ATTACH_FACE, net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
                var boiler = ((FluidTankBlockEntity) h.getBlockEntity(tank)).getControllerBE();
                h.assertTrue(boiler.boiler.attachedEngines == 1, "The engine is counted beside the heaters");
                near(h, ((SteamSource) boiler.boiler).hotSprings$free(boiler.getTotalTankSize()), 1, 0, "An engine comes first");
                h.assertTrue(boiler.boiler.getEngineEfficiency(boiler.getTotalTankSize()) == 1, "and runs as well as ever");
                before[0] = held(h, tank).getAmount() + one.hot().getAmount() + two.hot().getAmount();
            })
            .thenIdle(20)
            .thenExecute(() -> {
                int boiled = before[0] - held(h, tank).getAmount() - one.hot().getAmount() - two.hot().getAmount();
                h.assertTrue(boiled >= 190 && boiled <= 210, "The engine boils off its ten millibuckets a tick: " + boiled);
                h.setBlock(new BlockPos(3, 1, 1), Blocks.AIR);
                h.setBlock(new BlockPos(3, 2, 2), Blocks.AIR);
                int left = held(h, tank).getAmount();
                h.assertTrue(feed(h, tank, water(100, 283.15)) == 100 && held(h, tank).getAmount() == left, "Without a heater it is Create's boiler again");
            })
            .thenSucceed();
    }

    /** Two blocks under the spout, where a fire would burn, it warms the standing bath and stops at its temperature. */
    @GameTest(templateNamespace = NAMESPACE, template = "empty", batch = "bath_heater", timeoutTicks = 400)
    public static void aHeaterUnderTheSpoutWarmsTheBathAndStops(GameTestHelper h) {
        buildBath(h);
        // The tank stands west of the bath, with the heater in the ground under the spout.
        var at = SPOUT.below(2);
        var tank = at.south();
        h.setBlock(tank, Blocks.AIR);
        boiler(h, tank, 1, 1);
        var heater = heater(h, at, Direction.NORTH, Direction.EAST);
        h.startSequence()
            .thenIdle(12)
            .thenExecute(() -> {
                feed(h, tank, water(500, 293.15));
                var bath = spout(h);
                bath.pour(hotSpringWater(chloride(h, 20), 1000, 293.15), FluidAction.EXECUTE);
                heater.setCelsius(30);
            })
            .thenIdle(60)
            .thenExecute(() -> {
                double warmed = spout(h).water().kelvin();
                h.assertTrue(warmed > 296 && warmed < 300, "The bath warms by a tenth of a degree a tick: " + warmed);
                h.assertTrue(spout(h).water().heatedShare() == 1, "and is posted as heated");
            })
            .thenIdle(120)
            .thenExecute(() -> {
                near(h, spout(h).water().kelvin(), 303.15, .5, "It stops at the temperature it is set to");
                h.assertTrue(!held(h, tank).isEmpty(), "The boiler does not run dry");
                h.assertTrue(heater.power() < .3, "and leaves the steam alone then: " + heater.power());
            })
            .thenSucceed();
    }

    @GameTest(templateNamespace = NAMESPACE, template = "empty")
    public static void bathWaterRunsOnThroughPipesWhileItCools(GameTestHelper h) {
        var spring = chloride(h, 60);
        h.assertTrue(PipedWater.flowsOn(hotSpringWater(spring, 10, 330), hotSpringWater(spring, 900, 315)), "Cooler water of a spring is the same water");
        h.assertTrue(!PipedWater.flowsOn(hotSpringWater(spring, 10, 330), water(10, 330)), "Plain water is not");
        h.assertTrue(PipedWater.flowsOn(water(5, 320), water(10, 330)), "Warmed plain water runs on as well");
        h.assertTrue(!PipedWater.flowsOn(new FluidStack(Fluids.WATER, 5), water(10, 330)), "Water that was never warmed or in a bath is left to Create");
        h.assertTrue(!PipedWater.flowsOn(new FluidStack(Fluids.LAVA, 5), FluidStack.EMPTY), "Nothing is no water");
        var blend = PipedWater.blend(hotSpringWater(spring, 300, 330.15), hotSpringWater(spring, 100, 310.15));
        h.assertTrue(blend.getAmount() == 400 && !blend.has(HSComponents.TREATMENT.get()), "Fresh spring water stays fresh when it mixes");
        near(h, WaterTemperature.kelvin(blend), 325.15, .06, "with the mean of its heat");
        h.succeed();
    }

    private static void pipe(GameTestHelper h, BlockPos pos, Direction... open) {
        var state = AllBlocks.FLUID_PIPE.getDefaultState();
        for (var side : Direction.values()) {
            state = state.setValue(com.simibubi.create.content.fluids.pipes.FluidPipeBlock.PROPERTY_BY_DIRECTION.get(side), java.util.List.of(open).contains(side));
        }
        h.setBlock(pos, state);
    }

    private static BlockPos pump(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos, AllBlocks.MECHANICAL_PUMP.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST));
        h.setBlock(pos.south(), AllBlocks.COGWHEEL.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        h.setBlock(pos.south().east(), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST));
        return pos.south().east();
    }

    /** One tank over one burner and a heater against the spout: plain water in, a warm bath out, and yunohana makes a hot spring of it. */
    @GameTest(templateNamespace = NAMESPACE, template = "empty", batch = "bath_heater", timeoutTicks = 200)
    public static void plainWaterFillsAWarmBath(GameTestHelper h) {
        buildBath(h);
        var at = SPOUT.west();
        var tank = at.south();
        burner(h, tank.below());
        h.setBlock(tank, AllBlocks.FLUID_TANK.get());
        heater(h, at, Direction.NORTH, Direction.EAST);
        h.startSequence()
            .thenIdle(12)
            .thenExecute(() -> h.assertTrue(feed(h, tank, new FluidStack(Fluids.WATER, 1000)) == 1000, "Ordinary water goes into the tank"))
            .thenIdle(100)
            .thenExecute(() -> {
                var bath = spout(h);
                // 17 degrees take 71 joules each: 5.9 mB a tick.
                h.assertTrue(bath.water().amount() > 450 && bath.water().amount() < 620, "One burner fills the bath: " + bath.water().amount());
                h.assertTrue(bath.water().kelvin() > 312, "with warm water: " + bath.water().kelvin());
                h.assertTrue(bath.water().analysis().isEmpty() && bath.labels().contains(BathSpoutBlockEntity.Label.HEATED), "that is only heated water");
                bath.stirIn(net.createhotsprings.bath.CloudyMineral.IRON);
                h.assertTrue(bath.conditions().healing(), "until yunohana makes a hot spring of it");
            })
            .thenSucceed();
    }

    /**
     * From the drain through the filter and the boiler back to the spout, with pipes and pumps as one would build it. The filter stands against
     * the tank, and its water needs no pump between them.
     */
    @GameTest(templateNamespace = NAMESPACE, template = "empty", batch = "bath_circulation", timeoutTicks = 700)
    public static void aCirculationKeepsTheBathCleanAndWarm(GameTestHelper h) {
        buildBath(h);
        h.setBlock(DRAIN, HSBlocks.BATH_DRAIN.get());
        pipe(h, new BlockPos(3, 0, 2), Direction.UP, Direction.EAST);
        pipe(h, new BlockPos(4, 0, 2), Direction.WEST, Direction.EAST);
        var first = pump(h, new BlockPos(5, 0, 2));
        pipe(h, new BlockPos(6, 0, 2), Direction.WEST, Direction.UP);
        pipe(h, new BlockPos(6, 1, 2), Direction.DOWN, Direction.NORTH);
        pipe(h, new BlockPos(6, 1, 1), Direction.SOUTH, Direction.EAST);
        var filter = new BlockPos(7, 1, 1);
        h.setBlock(filter, HSBlocks.BATH_FILTER.get().defaultBlockState().setValue(BathFilterBlock.FACING, Direction.EAST));
        var tank = new BlockPos(8, 1, 0);
        h.setBlock(tank.below(), Blocks.AIR);
        boiler(h, tank, 1, 1);
        var at = new BlockPos(8, 1, 2);
        heater(h, at, Direction.SOUTH, Direction.EAST);
        var second = pump(h, new BlockPos(9, 1, 2));
        pipe(h, new BlockPos(10, 1, 2), Direction.WEST, Direction.UP);
        pipe(h, new BlockPos(10, 2, 2), Direction.DOWN, Direction.UP);
        pipe(h, new BlockPos(10, 3, 2), Direction.DOWN, Direction.WEST);
        for (int x = 2; x < 10; x++) {
            pipe(h, new BlockPos(x, 3, 2), Direction.EAST, Direction.WEST);
        }
        pipe(h, new BlockPos(1, 3, 2), Direction.EAST, Direction.DOWN);
        var before = new long[1];
        h.startSequence()
            .thenIdle(6)
            .thenExecute(() -> {
                var bath = spout(h);
                bath.pour(hotSpringWater(chloride(h, 36), 9000, 309.15), FluidAction.EXECUTE);
                bath.soil(40, 10);
                ((BathDrainBlockEntity) h.getBlockEntity(DRAIN)).setMode(DrainMode.DRAIN);
                for (var motor : new BlockPos[] {first, second}) {
                    ((CreativeMotorBlockEntity) h.getBlockEntity(motor)).generatedSpeed.setValue(32);
                }
            })
            .thenIdle(200)
            .thenExecute(() -> before[0] = spout(h).ledger().drained())
            .thenIdle(300)
            .thenExecute(() -> {
                var bath = spout(h);
                long moved = bath.ledger().drained() - before[0];
                com.mojang.logging.LogUtils.getLogger().info("Circulation: {} mB in 300 ticks, bath {} °C, dirt {}, clogging {}", moved,
                    bath.water().kelvin() - 273.15, bath.water().dirt(), ((BathFilterBlockEntity) h.getBlockEntity(filter)).clogging());
                // At 36 °C and 32 rpm the heater passes all the pump brings.
                h.assertTrue(moved >= 300 * 12, "The water runs without a break: " + moved + " mB in 300 ticks");
                h.assertTrue(bath.water().kelvin() > 310.15, "The bath warms up: " + (bath.water().kelvin() - 273.15));
                h.assertTrue(bath.water().dirt() < 36, "and gets cleaner: " + bath.water().dirt());
                h.assertTrue(bath.water().heatedShare() > .2 && bath.water().circulatedShare() > .2, "It is posted as heated and circulated");
                h.assertTrue(bath.spoutFlow() > 0, "The spout shows its stream");
                assertBalanced(h, bath);
            })
            .thenSucceed();
    }
}
