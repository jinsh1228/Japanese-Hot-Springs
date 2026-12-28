package net.createhotsprings.mixin.iris;

import net.createhotsprings.CreateHotSprings;
import net.irisshaders.iris.gl.state.FogMode;
import net.irisshaders.iris.gl.uniform.DynamicUniformHolder;
import net.irisshaders.iris.gl.uniform.UniformUpdateFrequency;
import net.irisshaders.iris.uniforms.CommonUniforms;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.InventoryMenu;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CommonUniforms.class, remap = false)
abstract class PatternGlassMixin {
    @Inject(method = "addDynamicUniforms", at = @At("TAIL"), require = 0)
    private static void hotSprings$glass(DynamicUniformHolder uniforms, FogMode fog, CallbackInfo ci) {
        uniforms.uniform4f(UniformUpdateFrequency.ONCE, "springPatternGlass", () -> {
            var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
            var glass = atlas.apply(CreateHotSprings.id("block/pattern_glass"));
            return new Vector4f(glass.getU0(), glass.getV0(), glass.getU1(), glass.getV1());
        });
    }
}
