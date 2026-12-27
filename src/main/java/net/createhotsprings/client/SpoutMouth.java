package net.createhotsprings.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * The copper mouth of a bath spout and the water running through it. It stands out of its block, where the light of the block's own model would
 * be that of the walls beside it, so it is drawn here.
 */
final class SpoutMouth {
    private static final ModelResourceLocation RAISED = ModelResourceLocation.standalone(CreateHotSprings.id("block/bath_spout_mouth"));
    private static final ModelResourceLocation LOW = ModelResourceLocation.standalone(CreateHotSprings.id("block/bath_spout_mouth_low"));
    private static final ResourceLocation FLOW = ResourceLocation.withDefaultNamespace("block/water_flow");

    private SpoutMouth() { }

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            event.register(RAISED);
            event.register(LOW);
        });
    }

    static void draw(BathSpoutBlockEntity spout, float partial, PoseStack pose, MultiBufferSource buffers) {
        var level = spout.getLevel();
        var pos = spout.getBlockPos();
        boolean raised = spout.raised();
        var mc = Minecraft.getInstance();
        int light = LevelRenderer.getLightColor(level, raised ? pos.above() : pos.relative(spout.facing()));
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(180 - spout.facing().toYRot()));
        pose.translate(-.5, 0, -.5);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), null,
            mc.getModelManager().getModel(raised ? RAISED : LOW), 1, 1, 1, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        var stream = ShaderPacks.shadows() ? null : spout.spoutStream();
        if (stream != null && !stream.drowned()) {
            var out = ShaderWater.surface(level, buffers);
            var flow = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FLOW);
            float y = raised ? BathSpoutBlockEntity.RAISED_MOUTH : BathSpoutBlockEntity.LOW_MOUTH;
            if (raised) {
                water(pose.last(), out, flow, light, stream.waterColor(), 5, 11, 6, 12, y);
            }
            water(pose.last(), out, flow, light, stream.waterColor(), 6, 10, -4, raised ? 6 : -1, y);
        }
        pose.popPose();
        if (stream != null) {
            float time = (level.getGameTime() % 2000 + partial) / 20f;
            PipeStreams.draw(stream, level, spout, pose, buffers, ShaderWater.falling(level, buffers), light, time);
        }
    }

    /** Still water between two sides, from the back to the front, with the pattern running to the front. In pixels. */
    private static void water(PoseStack.Pose p, VertexConsumer out, TextureAtlasSprite flow, int light, int color, float left, float right,
        float front, float back, float y) {
        float u = (right - left) / 32;
        float v = (back - front) / 32;
        int solid = color | 0x90000000;
        out.addVertex(p, left / 16, y, back / 16).setColor(solid).setUv(flow.getU(0), flow.getV(0)).setLight(light).setNormal(p, 0, 1, 0);
        out.addVertex(p, right / 16, y, back / 16).setColor(solid).setUv(flow.getU(u), flow.getV(0)).setLight(light).setNormal(p, 0, 1, 0);
        out.addVertex(p, right / 16, y, front / 16).setColor(solid).setUv(flow.getU(u), flow.getV(v)).setLight(light).setNormal(p, 0, 1, 0);
        out.addVertex(p, left / 16, y, front / 16).setColor(solid).setUv(flow.getU(0), flow.getV(v)).setLight(light).setNormal(p, 0, 1, 0);
    }
}
