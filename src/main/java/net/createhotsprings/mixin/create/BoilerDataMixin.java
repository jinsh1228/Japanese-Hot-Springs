package net.createhotsprings.mixin.create;
import java.util.List;

import com.simibubi.create.content.fluids.tank.BoilerData;
import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity;
import com.simibubi.create.content.fluids.tank.FluidTankBlock;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import net.createhotsprings.boiler.BathHeaterBlock;
import net.createhotsprings.boiler.BathHeaterBlockEntity;
import net.createhotsprings.boiler.SteamSource;
import net.createhotsprings.flow.PipedWater;
import net.createhotsprings.registry.HSComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A bath heater on a fluid tank makes a boiler of it, as a steam engine or a whistle does. It is counted with the whistles: they turn the tank
 * into a boiler with a gauge without taking part in the sums of the engines, and Create saves and sends their number.
 * The water pumped in for the heaters lies in the tank's own inventory, which Create leaves alone while the tank is a boiler.
 */
@Mixin(value = BoilerData.class, remap = false)
public abstract class BoilerDataMixin implements SteamSource {
    @Unique
    private static final String HEATERS = "HotSpringsHeaters";
    @Unique
    private static final int SUPPLY_PER_LEVEL = 10;

    @Shadow
    public int activeHeat;
    @Shadow
    public int attachedEngines;
    @Shadow
    public int attachedWhistles;
    @Shadow
    public boolean passiveHeat;
    @Shadow
    int gatheredSupply;

    @Unique
    private FluidTankBlockEntity hotSprings$tank;
    @Unique
    private int hotSprings$heaters;
    @Unique
    private int hotSprings$whistlesBefore;
    @Unique
    private int hotSprings$enginesBefore;
    @Unique
    private long hotSprings$tick = Long.MIN_VALUE;
    /** What is left of this tick's steam, what the last tick left over, and how many heaters have not asked yet. */
    @Unique
    private double hotSprings$left;
    @Unique
    private double hotSprings$spare;
    @Unique
    private int hotSprings$waiting;

    @Shadow
    public abstract int getMaxHeatLevelForBoilerSize(int boilerSize);

    /**
     * Engines boil their water off, ten millibuckets a tick for each level as ever, and take it from the tank before the heaters do. The steam
     * of a heater comes back as water, so what lies in the tank is supply enough for the levels no engine uses.
     */
    @Inject(method = "tick", at = @At("HEAD"))
    private void hotSprings$feed(FluidTankBlockEntity controller, CallbackInfo info) {
        hotSprings$tank = controller;
        if (hotSprings$heaters == 0 || controller.getLevel().isClientSide || !PipedWater.fitsBath(hotSprings$water())) {
            return;
        }
        int levels = Math.min(passiveHeat ? 1 : activeHeat, getMaxHeatLevelForBoilerSize(controller.getTotalTankSize()));
        int engines = SUPPLY_PER_LEVEL * Math.min(levels, attachedEngines);
        int boiled = engines == 0 ? 0 : hotSprings$take(engines).getAmount();
        gatheredSupply += boiled;
        if (!hotSprings$water().isEmpty()) {
            gatheredSupply += SUPPLY_PER_LEVEL * levels - boiled;
        }
    }

    @Inject(method = "evaluate", at = @At("HEAD"))
    private void hotSprings$before(FluidTankBlockEntity controller, CallbackInfoReturnable<Boolean> info) {
        hotSprings$tank = controller;
        hotSprings$whistlesBefore = attachedWhistles;
        hotSprings$enginesBefore = attachedEngines;
    }

    @Inject(method = "evaluate", at = @At("RETURN"), cancellable = true)
    private void hotSprings$count(FluidTankBlockEntity controller, CallbackInfoReturnable<Boolean> info) {
        var level = controller.getLevel();
        hotSprings$heaters = 0;
        for (var pos : BlockPos.betweenClosed(controller.getBlockPos(),
            controller.getBlockPos().offset(controller.getWidth() - 1, controller.getHeight() - 1, controller.getWidth() - 1))) {
            if (!FluidTankBlock.isTank(level.getBlockState(pos))) {
                continue;
            }
            for (var side : Direction.values()) {
                var state = level.getBlockState(pos.relative(side));
                if (state.getBlock() instanceof BathHeaterBlock && state.getValue(BathHeaterBlock.FACING) == side) {
                    hotSprings$heaters++;
                }
            }
        }
        if (hotSprings$heaters == 0) {
            return;
        }
        attachedWhistles += hotSprings$heaters;
        // Create compared the whistles alone with the number that held the heaters too.
        info.setReturnValue(attachedWhistles != hotSprings$whistlesBefore || attachedEngines != hotSprings$enginesBefore);
    }

    /** Create forgets the engines here, but not the whistles, which would leave a tank a boiler for good. */
    @Inject(method = "clear", at = @At("TAIL"))
    private void hotSprings$clear(CallbackInfo info) {
        attachedWhistles = Math.max(0, attachedWhistles - hotSprings$heaters);
        hotSprings$heaters = 0;
    }

    @Inject(method = "write", at = @At("RETURN"))
    private void hotSprings$write(CallbackInfoReturnable<CompoundTag> info) {
        if (hotSprings$heaters > 0) {
            info.getReturnValue().putInt(HEATERS, hotSprings$heaters);
        }
    }

    @Inject(method = "read", at = @At("HEAD"))
    private void hotSprings$read(CompoundTag tag, int boilerSize, CallbackInfo info) {
        hotSprings$heaters = tag.getInt(HEATERS);
    }

    /** What the heaters have to work with, under Create's own lines about the boiler. */
    @Inject(method = "addToGoggleTooltip", at = @At("RETURN"))
    private void hotSprings$tooltip(List<Component> tooltip, boolean sneaking, int boilerSize, CallbackInfoReturnable<Boolean> info) {
        if (hotSprings$heaters > 0 && info.getReturnValue()) {
            BathHeaterBlockEntity.waterLine(tooltip, hotSprings$water(), boilerSize);
        }
    }

    @Override
    public int hotSprings$heaters() {
        return hotSprings$heaters;
    }

    @Override
    public FluidStack hotSprings$water() {
        return hotSprings$tank == null ? FluidStack.EMPTY : hotSprings$tank.getTankInventory().getFluid();
    }

    @Override
    public int hotSprings$add(FluidStack water, boolean brimming, boolean simulate) {
        if (hotSprings$tank == null || !PipedWater.fitsBath(water)) {
            return 0;
        }
        var held = hotSprings$water();
        var inventory = hotSprings$tank.getTankInventory();
        int most = brimming ? inventory.getCapacity() : Math.min(inventory.getCapacity(), SteamSource.capacity(hotSprings$tank.getTotalTankSize()));
        int amount = Math.min(water.getAmount(), most - held.getAmount());
        if (amount <= 0 || !held.isEmpty() && !PipedWater.fitsBath(held)) {
            return 0;
        }
        if (!simulate && !(hotSprings$tank instanceof CreativeFluidTankBlockEntity)) {
            hotSprings$set(PipedWater.blend(held, water.copyWithAmount(amount)));
        }
        return amount;
    }

    @Override
    public FluidStack hotSprings$take(int amount) {
        var held = hotSprings$water();
        int taken = Math.min(amount, held.getAmount());
        if (taken <= 0) {
            return FluidStack.EMPTY;
        }
        var out = held.copyWithAmount(taken);
        if (!(hotSprings$tank instanceof CreativeFluidTankBlockEntity)) {
            hotSprings$set(held.copyWithAmount(held.getAmount() - taken));
        }
        return out;
    }

    /**
     * Water runs through every tick, and Create would tell every block round the tank each time. A boiler sends its data every few ticks
     * anyway, so only what a comparator can read is passed on at once.
     */
    @Unique
    private void hotSprings$set(FluidStack water) {
        var inventory = hotSprings$tank.getTankInventory();
        var held = inventory.getFluid();
        if (held.isEmpty() || water.isEmpty() || held.getFluid() != water.getFluid()
            || held.getAmount() * 15L / inventory.getCapacity() != water.getAmount() * 15L / inventory.getCapacity()) {
            inventory.setFluid(water);
            return;
        }
        held.setAmount(water.getAmount());
        hotSprings$copy(HSComponents.SPRING.get(), water, held);
        hotSprings$copy(HSComponents.TEMPERATURE_K.get(), water, held);
        hotSprings$copy(HSComponents.TREATMENT.get(), water, held);
        hotSprings$tank.setChanged();
    }

    @Unique
    private static <T> void hotSprings$copy(DataComponentType<T> component, FluidStack from, FluidStack to) {
        to.set(component, from.get(component));
    }

    @Override
    public double hotSprings$free(int tankBlocks) {
        if (!PipedWater.fitsBath(hotSprings$water())) {
            return 0;
        }
        if (activeHeat == 0) {
            return passiveHeat && attachedEngines == 0 ? .125 : 0;
        }
        return Math.max(0, Math.min(activeHeat, Math.max(1, getMaxHeatLevelForBoilerSize(tankBlocks))) - attachedEngines);
    }

    @Override
    public double hotSprings$draw(int tankBlocks, long now, double wanted) {
        if (now != hotSprings$tick) {
            double free = hotSprings$free(tankBlocks);
            hotSprings$spare = now == hotSprings$tick + 1 ? Math.min(free, hotSprings$left + hotSprings$spare) : 0;
            hotSprings$left = free;
            hotSprings$waiting = Math.max(1, hotSprings$heaters);
            hotSprings$tick = now;
        }
        double share = hotSprings$left / Math.max(1, hotSprings$waiting);
        double taken = Math.min(share, Math.max(0, wanted));
        hotSprings$left -= taken;
        double more = Math.min(hotSprings$spare, Math.max(0, wanted) - taken);
        hotSprings$spare -= more;
        hotSprings$waiting--;
        return taken + more;
    }
}
