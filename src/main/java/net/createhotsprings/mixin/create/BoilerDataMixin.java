package net.createhotsprings.mixin.create;

import com.simibubi.create.content.fluids.tank.BoilerData;
import com.simibubi.create.content.fluids.tank.FluidTankBlock;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import net.createhotsprings.boiler.BathHeaterBlock;
import net.createhotsprings.boiler.SteamSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
 */
@Mixin(value = BoilerData.class, remap = false)
public abstract class BoilerDataMixin implements SteamSource {
    @Shadow
    public int activeHeat;
    @Shadow
    public int attachedEngines;
    @Shadow
    public int attachedWhistles;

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

    @Shadow
    public abstract int getMaxHeatLevelForWaterSupply();

    @Shadow
    public abstract boolean isPassive(int boilerSize);

    @Inject(method = "evaluate", at = @At("HEAD"))
    private void hotSprings$before(FluidTankBlockEntity controller, CallbackInfoReturnable<Boolean> info) {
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

    @Override
    public int hotSprings$heaters() {
        return hotSprings$heaters;
    }

    @Override
    public double hotSprings$free(int tankBlocks) {
        if (isPassive(tankBlocks)) {
            return attachedEngines == 0 ? .125 : 0;
        }
        int heat = Math.min(activeHeat, Math.min(getMaxHeatLevelForWaterSupply(), getMaxHeatLevelForBoilerSize(tankBlocks)));
        return Math.max(0, heat - attachedEngines);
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
