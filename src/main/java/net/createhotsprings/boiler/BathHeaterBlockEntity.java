package net.createhotsprings.boiler;

import java.util.List;
import java.util.Locale;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.createhotsprings.flow.Handover;
import net.createhotsprings.flow.PipedWater;
import net.createhotsprings.spring.WaterTemperature;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a boiler of the tank it sits on and takes the water pumped into that tank out again, warmed to the temperature it is set to. It takes
 * no more than there is heat to bring all the way up, so what leaves is never lukewarm. Set two blocks under the spout of a bath, where a
 * campfire would burn, it warms the standing water of the bath through the block between, and stops at its temperature.
 */
public class BathHeaterBlockEntity extends SmartBlockEntity implements IHaveGoggleInformation {
    /** Millibuckets of warmed water that wait to be led away. */
    public static final int BUFFER = 1000;
    /** The most that passes through in a tick, as much as the fastest pump moves. */
    public static final int MAX_FLOW = 128;
    /** Water left in the boiler, which would run dry and lose its steam without it. */
    public static final int RESERVE = 100;
    public static final int MIN_CELSIUS = 30;
    public static final int MAX_CELSIUS = 95;
    public static final int DEFAULT_CELSIUS = 42;
    /** Joules a tick for each heat level of the boiler: as much as the blaze burner that gives the level. */
    public static final double JOULES_PER_LEVEL = BathSpoutBlockEntity.BURNER_JOULES_PER_TICK;
    /** A bath or a tub on top that has not asked for this long is gone. */
    private static final int PATIENCE = 40;
    private static final int REPORT = 10;
    private static final double JOULES_PER_KELVIN = 4.18;
    private static final String KEY = CreateHotSprings.MOD_ID + ".bath_heater.";

    private final IFluidHandler outlet = new Outlet();
    private final Handover handover = new Handover();
    private ScrollValueBehaviour temperature;
    /** Water a heater of before 0.6.239 held itself. It goes into the tank. */
    private FluidStack old = FluidStack.EMPTY;
    private FluidStack hot = FluidStack.EMPTY;
    /** Heat drawn from the boiler and not yet in any water, in joules. */
    private double charge;
    /** What the bath above still wants, and when it last asked. */
    private double wanted;
    private long asked = Long.MIN_VALUE / 2;

    /** Levels used and millibuckets warmed a tick, averaged over the last {@link #REPORT} ticks, as clients know them. */
    private double power;
    private double flow;
    private double used;
    private int passed;
    private long told = -1;

    public BathHeaterBlockEntity(BlockPos pos, BlockState state) {
        super(BathHeaters.ENTITY.get(), pos, state);
    }

    static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, BathHeaters.ENTITY.get(),
            (heater, side) -> side == BathHeaterBlock.outlet(heater.getBlockState()) ? heater.outlet : null);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        temperature = new ScrollValueBehaviour(Component.translatable(KEY + "setting"), this, new Dial()).between(MIN_CELSIUS, MAX_CELSIUS)
            .withFormatter(value -> value + "°");
        temperature.value = DEFAULT_CELSIUS;
        behaviours.add(temperature);
    }

    public int celsius() {
        return temperature.getValue();
    }

    public void setCelsius(int celsius) {
        temperature.setValue(celsius);
    }

    private double target() {
        return celsius() + 273.15;
    }

    /** Heat levels of the boiler in use, averaged. */
    public double power() {
        return power;
    }

    /** Millibuckets warmed a tick, averaged. */
    public double flow() {
        return flow;
    }

    public FluidStack hot() {
        return hot.copy();
    }

    @Nullable
    private FluidTankBlockEntity tank() {
        var at = worldPosition.relative(getBlockState().getValue(BathHeaterBlock.FACING).getOpposite());
        return level != null && level.isLoaded(at) && level.getBlockEntity(at) instanceof FluidTankBlockEntity tank ? tank.getControllerBE() : null;
    }

    /** Whether the boiler has steam to spare for heaters. */
    public boolean steaming() {
        var tank = tank();
        return tank != null && ((SteamSource) tank.boiler).hotSprings$free(tank.getTotalTankSize()) > 0;
    }

    /**
     * Gives a bath above up to {@code joules} of what is stored for it, and draws the rest for the next time. The bath asks for no more than
     * brings it to {@link #celsius()}.
     */
    public double warm(double joules) {
        if (level == null || joules <= 0) {
            wanted = 0;
            return 0;
        }
        double given = Math.min(charge, joules);
        charge -= given;
        wanted = joules - given;
        asked = level.getGameTime();
        return given;
    }

    @Override
    public void tick() {
        super.tick();
        if (level == null || level.isClientSide) {
            return;
        }
        long now = level.getGameTime();
        var tank = tank();
        if (tank != null) {
            var boiler = (SteamSource) tank.boiler;
            if (boiler.hotSprings$heaters() == 0) {
                // A world last saved before the boiler kept count of its heaters.
                tank.updateBoilerState();
            }
            if (!old.isEmpty()) {
                old.shrink(boiler.hotSprings$add(old, true, false));
                setChanged();
            }
            pass(tank, boiler, now);
        }
        if (!hot.isEmpty()) {
            int gone = handover.pour((ServerLevel) level, worldPosition, BathHeaterBlock.outlet(getBlockState()), hot, MAX_FLOW);
            if (gone > 0) {
                hot.shrink(gone);
                if (hot.isEmpty()) {
                    hot = FluidStack.EMPTY;
                }
                setChanged();
            }
        }
        if ((now + worldPosition.asLong()) % REPORT == 0) {
            report();
        }
    }

    private void pass(FluidTankBlockEntity tank, SteamSource boiler, long now) {
        var water = boiler.hotSprings$water();
        int room = !PipedWater.fitsBath(water) ? 0 : Math.min(MAX_FLOW, Math.min(water.getAmount() - RESERVE, BUFFER - hot.getAmount()));
        double each = room > 0 ? Math.max(0, target() - WaterTemperature.kelvin(water)) * JOULES_PER_KELVIN : 0;
        double above = now - asked <= PATIENCE ? Math.min(wanted, PATIENCE * 18 * JOULES_PER_LEVEL) : 0;
        double need = Math.max(0, room) * each + above - charge;
        if (need > 1e-6 && tank.boiler.isActive()) {
            double levels = boiler.hotSprings$draw(tank.getTotalTankSize(), now, need / JOULES_PER_LEVEL);
            charge += levels * JOULES_PER_LEVEL;
            used += levels;
        }
        if (room <= 0) {
            return;
        }
        // Water that comes in warm enough passes as it is. The heat a bath above waits for is not spent on what passes.
        int amount = each < 1e-3 ? room : (int) Math.min(room, (charge - above + 1e-6) / each);
        if (amount <= 0) {
            return;
        }
        var warm = boiler.hotSprings$take(amount);
        if (each >= 1e-3) {
            warm = WaterTemperature.with(warm, target());
            charge = Math.max(0, charge - amount * each);
        }
        hot = PipedWater.blend(hot, warm);
        passed += amount;
        setChanged();
    }

    private void report() {
        power = used / REPORT;
        flow = passed / (double) REPORT;
        used = 0;
        passed = 0;
        long now = Math.round(power * 10) * 1_000_000_000L + Math.round(flow * 4) * 1_000_000L + hot.getAmount() / 100;
        if (now != told) {
            told = now;
            sendData();
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (!old.isEmpty()) {
            tag.put("Cold", old.save(registries));
        }
        if (!hot.isEmpty()) {
            tag.put("Hot", hot.save(registries));
        }
        if (clientPacket) {
            tag.putDouble("Power", power);
            tag.putDouble("Flow", flow);
        } else {
            tag.putDouble("Charge", charge);
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        old = tag.contains("Cold") ? FluidStack.parseOptional(registries, tag.getCompound("Cold")) : FluidStack.EMPTY;
        hot = tag.contains("Hot") ? FluidStack.parseOptional(registries, tag.getCompound("Hot")) : FluidStack.EMPTY;
        power = tag.getDouble("Power");
        flow = tag.getDouble("Flow");
        if (!clientPacket) {
            charge = tag.getDouble("Charge");
        }
        if (temperature.value < MIN_CELSIUS) {
            temperature.value = DEFAULT_CELSIUS;
        }
    }

    /** Display only: shows the heater at work in a scene without a server. */
    public void preview(double levels, double millibuckets) {
        power = levels;
        flow = millibuckets;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        line(tooltip, Component.translatable(KEY + "title"));
        line(tooltip, Component.translatable(KEY + "target", celsius()).withStyle(ChatFormatting.AQUA));
        var tank = tank();
        String trouble = trouble(tank);
        if (trouble != null) {
            line(tooltip, Component.translatable(KEY + trouble).withStyle(ChatFormatting.GOLD));
        } else if (tank != null) {
            line(tooltip, Component.translatable(KEY + "steam", format(power), format(((SteamSource) tank.boiler).hotSprings$free(tank.getTotalTankSize())),
                Math.round(power * JOULES_PER_LEVEL)));
        }
        if (flow > 0) {
            line(tooltip, Component.translatable(KEY + "flow", format(flow)));
        }
        if (tank != null) {
            waterLine(tooltip, ((SteamSource) tank.boiler).hotSprings$water(), tank.getTotalTankSize());
        }
        if (!hot.isEmpty()) {
            line(tooltip, Component.translatable(KEY + "hot", hot.getAmount(), format(WaterTemperature.kelvin(hot) - 273.15)).withStyle(ChatFormatting.GRAY));
        }
        return true;
    }

    /** The water in a boiler of that many blocks, for whoever looks at the tank or at a heater on it. */
    public static void waterLine(List<Component> tooltip, FluidStack water, int tankBlocks) {
        if (PipedWater.fitsBath(water)) {
            line(tooltip, Component.translatable(KEY + "cold", water.getAmount(), SteamSource.capacity(tankBlocks),
                format(WaterTemperature.kelvin(water) - 273.15)).withStyle(ChatFormatting.GRAY));
        }
    }

    /** What keeps the boiler from giving steam, as the end of a translation key; null when nothing does. */
    @Nullable
    private String trouble(@Nullable FluidTankBlockEntity tank) {
        if (tank == null) {
            return "no_tank";
        }
        var boiler = (SteamSource) tank.boiler;
        if (boiler.hotSprings$free(tank.getTotalTankSize()) > 0) {
            return null;
        }
        if (tank.boiler.activeHeat == 0 && !tank.boiler.passiveHeat) {
            return "no_fire";
        }
        var water = boiler.hotSprings$water();
        return water.isEmpty() ? "no_water" : !PipedWater.fitsBath(water) ? "other_fluid" : "engines";
    }

    private static void line(List<Component> tooltip, Component text) {
        tooltip.add(Component.literal("    ").append(text));
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /** The temperature is set on the dial, on the side away from the tank. */
    private static final class Dial extends ValueBoxTransform.Sided {
        @Override
        protected Vec3 getSouthLocation() {
            return new Vec3(.5, .5, 14.1 / 16);
        }

        @Override
        protected boolean isSideActive(BlockState state, Direction side) {
            return state.getValue(BathHeaterBlock.FACING) == side;
        }
    }

    /** Gives the warmed water to a pump at its mouth. */
    private final class Outlet implements IFluidHandler {
        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return hot.copy();
        }

        @Override
        public int getTankCapacity(int tank) {
            return BUFFER;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return false;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return FluidStack.isSameFluidSameComponents(hot, resource) ? drain(resource.getAmount(), action) : FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            int amount = Math.min(maxDrain, hot.getAmount());
            if (amount <= 0) {
                return FluidStack.EMPTY;
            }
            var drained = hot.copyWithAmount(amount);
            if (action.execute()) {
                hot.shrink(amount);
                if (hot.isEmpty()) {
                    hot = FluidStack.EMPTY;
                }
                setChanged();
            }
            return drained;
        }
    }
}
