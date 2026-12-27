package net.createhotsprings.mixin.create;

import com.simibubi.create.content.fluids.FluidNetwork;
import com.simibubi.create.content.fluids.FluidTransportBehaviour;
import com.simibubi.create.content.fluids.PipeConnection;
import net.createhotsprings.flow.PipedWater;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Bath water runs on through Create's pipes while its heat and minerals drift. Other fluids are compared as before. */
@Mixin(value = {FluidNetwork.class, FluidTransportBehaviour.class, PipeConnection.class}, remap = false)
public abstract class SteadyFlowMixin {
    @Redirect(method = {"tick", "manageFlows"}, at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/fluids/FluidStack;isSameFluidSameComponents(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/FluidStack;)Z"))
    private boolean hotSprings$flowsOn(FluidStack one, FluidStack other) {
        return PipedWater.flowsOn(one, other);
    }
}
