package net.createhotsprings.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;

import net.createhotsprings.client.MirrorRoom.Mirror;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/** A view through the silvered part of a washing place mirror, drawn after Ray has finished the world. */
final class WashMirrors {
    private static final float WIDTH = 6 / 16f;
    private static final float HEIGHT = 5 / 16f;
    private static final int LIMIT = 6;
    private static final Vector3f UP = new Vector3f(0, 1, 0);
    private static final List<Mirror> VISIBLE = new ArrayList<>();
    private static MirrorRoom room;
    private static TextureTarget image;
    private static long lastSeen;
    private static ByteBufferBuilder vertices;
    private static MultiBufferSource.BufferSource players;

    private WashMirrors() { }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        var mc = Minecraft.getInstance();
        if (!ShaderPacks.rayOverlay() || mc.level == null || mc.player == null) {
            clear();
            return;
        }
        if (room == null) {
            room = new MirrorRoom();
        }
        Vec3 eye = event.getCamera().getPosition();
        VISIBLE.clear();
        for (var mirror : room.nearby(mc.level, eye)) {
            if (eye.distanceToSqr(mirror.centre()) <= 64 && eye.subtract(mirror.centre()).dot(mirror.normal()) > .05
                    && event.getFrustum().isVisible(mirror.box())) {
                VISIBLE.add(mirror);
            }
        }
        if (VISIBLE.isEmpty()) {
            if (image != null && Math.abs(mc.level.getGameTime() - lastSeen) > 100) {
                clear();
            }
            return;
        }
        if (VISIBLE.size() > LIMIT) {
            VISIBLE.sort(Comparator.comparingDouble(mirror -> eye.distanceToSqr(mirror.centre())));
        }
        room.prepare();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var stack = RenderSystem.getModelViewStack();
        int texture = RenderSystem.getShaderTexture(0);
        var shader = RenderSystem.getShader();
        float[] color = RenderSystem.getShaderColor().clone();
        stack.pushMatrix();
        try {
            if (image == null) {
                image = new TextureTarget(240, 200, true, Minecraft.ON_OSX);
                image.setFilterMode(GL11.GL_LINEAR);
                lastSeen = Long.MIN_VALUE;
                vertices = new ByteBufferBuilder(65536);
                players = MultiBufferSource.immediate(vertices);
            }
            if (lastSeen != mc.level.getGameTime()) {
                lastSeen = mc.level.getGameTime();
                var sky = mc.level.getSkyColor(eye, partial);
                image.setClearColor((float) sky.x, (float) sky.y, (float) sky.z, 1);
            }
            for (int i = 0; i < Math.min(LIMIT, VISIBLE.size()); i++) {
                var mirror = VISIBLE.get(i);
                reflect(mc, eye, mirror, partial);
                mc.getMainRenderTarget().bindWrite(true);
                stack.set(event.getModelViewMatrix());
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
                glass(mirror, eye);
            }
        } finally {
            mc.getMainRenderTarget().bindWrite(true);
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static void reflect(Minecraft mc, Vec3 eye, Mirror mirror, float partial) {
        // The near plane is the mirror itself, even when the eye is well to one side of it.
        Vec3 offset = eye.subtract(mirror.centre());
        Vec3 normal = mirror.normal();
        float depth = (float) offset.dot(normal);
        float x = (float) offset.dot(mirror.right());
        float y = (float) offset.y;
        Vec3 origin = room.origin();
        Vec3 from = eye.subtract(origin).subtract(normal.scale(2 * depth));
        var view = new Matrix4f().setLookAt(from.toVector3f(), from.add(normal).toVector3f(), UP);
        var projection = new Matrix4f().setFrustum(-WIDTH - x, WIDTH - x, -HEIGHT - y, HEIGHT - y, depth, depth + 32);
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.getModelViewStack().set(view);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        image.clear(Minecraft.ON_OSX);
        image.bindWrite(true);
        room.draw(view, projection);

        var frustum = new Frustum(view, projection);
        frustum.prepare(origin.x, origin.y, origin.z);
        var dispatcher = mc.getEntityRenderDispatcher();
        var pose = new PoseStack();
        for (var player : mc.level.players()) {
            if (player.isSpectator() || player.isInvisibleTo(mc.player) || !room.contains(player.position())
                    || !frustum.isVisible(player.getBoundingBox().inflate(.5))) {
                continue;
            }
            var renderer = dispatcher.getRenderer(player);
            var position = player.getPosition(partial).add(renderer.getRenderOffset(player, partial)).subtract(origin);
            pose.pushPose();
            pose.translate(position.x, position.y, position.z);
            renderer.render(player, Mth.rotLerp(partial, player.yRotO, player.getYRot()), partial, pose, players,
                dispatcher.getPackedLightCoords(player, partial));
            pose.popPose();
        }
        players.endBatch();
        room.water(view, projection);
    }

    private static void glass(Mirror mirror, Vec3 eye) {
        Vec3 centre = mirror.centre().subtract(eye).add(mirror.normal().scale(.003));
        Vec3 left = centre.subtract(mirror.right().scale(WIDTH));
        Vec3 right = centre.add(mirror.right().scale(WIDTH));
        float top = (float) centre.y + HEIGHT;
        float bottom = (float) centre.y - HEIGHT;
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, image.getColorTextureId());
        RenderSystem.setShaderColor(.95f, .98f, 1, .94f);
        var out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        out.addVertex((float) left.x, bottom, (float) left.z).setUv(0, 0);
        out.addVertex((float) right.x, bottom, (float) right.z).setUv(1, 0);
        out.addVertex((float) right.x, top, (float) right.z).setUv(1, 1);
        out.addVertex((float) left.x, top, (float) left.z).setUv(0, 1);
        BufferUploader.drawWithShader(out.buildOrThrow());
    }

    static void clear() {
        if (room != null) {
            room.close();
            room = null;
            VISIBLE.clear();
        }
        if (image != null) {
            image.destroyBuffers();
            image = null;
            vertices.close();
            vertices = null;
            players = null;
        }
    }
}
