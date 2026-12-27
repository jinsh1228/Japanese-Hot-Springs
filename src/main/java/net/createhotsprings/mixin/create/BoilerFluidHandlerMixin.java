package net.createhotsprings.mixin.create;

import com.simibubi.create.content.fluids.tank.BoilerData;
import net.createhotsprings.boiler.SteamSource;
import net.createhotsprings.flow.PipedWater;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A boiler with a bath heater on it keeps the bath water, spring water or plain water pumped in. Any other boiler works as Create made it. */
@Mixin(value = BoilerData.BoilerFluidHandler.class, remap = false)
public abstract class BoilerFluidHandlerMixin {
    @Shadow
    @Final
    BoilerData this$0;

    @Inject(method = "isFluidValid", at = @At("HEAD"), cancellable = true)
    private void hotSprings$valid(int tank, FluidStack stack, CallbackInfoReturnable<Boolean> info) {
        if (((SteamSource) this$0).hotSprings$heaters() > 0) {
            info.setReturnValue(PipedWater.fitsBath(stack));
        }
    }

    @Inject(method = "fill", at = @At("HEAD"), cancellable = true)
    private void hotSprings$fill(FluidStack stack, IFluidHandler.FluidAction action, CallbackInfoReturnable<Integer> info) {
        var boiler = (SteamSource) this$0;
        if (boiler.hotSprings$heaters() > 0) {
            info.setReturnValue(boiler.hotSprings$add(stack, false, action.simulate()));
        }
    }
}
