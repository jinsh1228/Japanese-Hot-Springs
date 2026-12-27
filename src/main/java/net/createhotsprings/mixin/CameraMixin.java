package net.createhotsprings.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.createhotsprings.bath.PoolCover;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Ordinary water that has run into a natural pool has no fog of its own there. */
@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    @Final
    private BlockPos.MutableBlockPos blockPosition;

    @ModifyReturnValue(method = "getFluidInCamera", at = @At("RETURN"))
    private FogType clearInPools(FogType fluid) {
        return fluid == FogType.WATER && PoolCover.covers(blockPosition) ? FogType.NONE : fluid;
    }
}
