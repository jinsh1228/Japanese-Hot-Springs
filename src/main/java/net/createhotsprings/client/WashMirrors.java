package net.createhotsprings.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.client.MirrorRoom.Mirror;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/** Capture the reflected room outside Iris, then let Ray light it alongside the world in the next frame. */
final class WashMirrors {
    private static final float WIDTH = 6 / 16f;
    private static final float HEIGHT = 5 / 16f;
    private static final int LIMIT = 6;
    private static final Vector3f UP = new Vector3f(0, 1, 0);
    private static final List<Mirror> VISIBLE = new ArrayList<>();
    private static final TextureTarget[] VIEWS = new TextureTarget[LIMIT];
    private static final RenderType GLASS = RenderType.create("hot_spring_mirror", DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS, 1024,
        false, false, RenderType.CompositeState.builder()
            .setShaderState(RenderStateShard.RENDERTYPE_TRANSLUCENT_SHADER)
            .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
            .setLightmapState(RenderStateShard.LIGHTMAP)
            .setCullState(RenderStateShard.NO_CULL)
            .setWriteMaskState(RenderStateShard.COLOR_WRITE)
            .createCompositeState(false));
    private static final ReflectedCamera CAMERA = new ReflectedCamera();
    private static final FrustumIntersection CLIP = new FrustumIntersection();
    private static ShaderInstance steam;
    private static ShaderInstance material;
    private static ShaderInstance pack;
    private static MirrorRoom room;
    private static Vec3 captured;
    private static TextureTarget image;
    private static long lastSeen;
    private static ByteBufferBuilder vertices;
    private static MultiBufferSource.BufferSource players;

    private WashMirrors() { }

    private static final class ReflectedCamera extends Camera {
        void aim(Vec3 eye, Vec3 centre) {
            setPosition(eye);
            Vec3 direction = centre.subtract(eye);
            setRotation((float) Mth.atan2(-direction.x, direction.z) * Mth.RAD_TO_DEG,
                (float) -Mth.atan2(direction.y, direction.horizontalDistance()) * Mth.RAD_TO_DEG, 0);
        }
    }

    static void register(RegisterShadersEvent event) {
        clear();
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CreateHotSprings.id("mirror_room"), DefaultVertexFormat.BLOCK),
                made -> material = made);
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CreateHotSprings.id("mirror_view"), DefaultVertexFormat.POSITION),
                made -> pack = made);
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CreateHotSprings.id("mirror_steam"), DefaultVertexFormat.PARTICLE),
                made -> steam = made);
        } catch (IOException e) {
            throw new IllegalStateException("The shaders for the washing place mirror are missing", e);
        }
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        var mc = Minecraft.getInstance();
        if (!RayWater.loaded() || !ShaderPacks.rayOverlay() || mc.level == null || mc.player == null) {
            clear();
            return;
        }
        if (room == null) {
            room = new MirrorRoom();
        }
        Vec3 eye = event.getCamera().getPosition();
        captured = null;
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
        int second = RenderSystem.getShaderTexture(1);
        var shader = RenderSystem.getShader();
        float[] color = RenderSystem.getShaderColor().clone();
        stack.pushMatrix();
        try {
            if (image == null) {
                image = new TextureTarget(240, 200, true, Minecraft.ON_OSX);
                image.setFilterMode(GL11.GL_LINEAR);
                vertices = new ByteBufferBuilder(65536);
                players = MultiBufferSource.immediate(vertices);
            }
            lastSeen = mc.level.getGameTime();
            for (int i = 0; i < Math.min(LIMIT, VISIBLE.size()); i++) {
                if (VIEWS[i] == null) {
                    VIEWS[i] = new TextureTarget(image.width * 4, image.height, false, Minecraft.ON_OSX);
                }
                reflect(mc, eye, VISIBLE.get(i), partial, VIEWS[i]);
            }
            captured = eye;
        } finally {
            mc.getMainRenderTarget().bindWrite(true);
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShaderTexture(1, second);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static void reflect(Minecraft mc, Vec3 eye, Mirror mirror, float partial, TextureTarget target) {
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
        var transform = projection.mul(view, new Matrix4f());
        CLIP.set(transform, false);
        room.draw(view, projection, CLIP, material);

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
                LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
        players.endBatch();
        room.water(view, projection);

        // Material, geometry, condensation and suspended steam share the terrain sampler.
        target.bindWrite(true);
        RenderSystem.disableDepthTest();
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, image.getColorTextureId());
        RenderSystem.setShaderTexture(1, image.getDepthTextureId());
        RenderSystem.setShader(() -> pack);
        pack.getUniform("InverseView").set(transform.invert());
        Vec3 centre = mirror.centre();
        pack.getUniform("Glass").set((float) ((Mth.floor(centre.x) + Mth.floor(centre.z) * 13) & 255),
            (float) (Mth.floor(centre.y) & 255), mirror.mist().amount(partial));
        var corners = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        corners.addVertex(-1, -1, 0);
        corners.addVertex(1, -1, 0);
        corners.addVertex(1, 1, 0);
        corners.addVertex(-1, 1, 0);
        BufferUploader.drawWithShader(corners.buildOrThrow());

        CAMERA.aim(from.add(origin), centre);
        var puffs = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        CLIP.set(projection.mul(view, transform).translate((float) from.x, (float) from.y, (float) from.z), false);
        SteamLayer.reflect(puffs, CAMERA, CLIP, partial);
        room.plumes(puffs, CAMERA, CLIP, pose, partial);
        var data = puffs.build();
        if (data != null) {
            RenderSystem.viewport(3 * image.width, 0, image.width, image.height);
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            Vapour.select();
            RenderSystem.setShader(() -> steam);
            BufferUploader.drawWithShader(data);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
        RenderSystem.enableDepthTest();
    }

    static void draw() {
        var mc = Minecraft.getInstance();
        if (captured == null || !RayWater.loaded() || !ShaderPacks.rayOverlay() || mc.level == null) {
            return;
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        if (captured.distanceToSqr(eye) > .25) {
            return;
        }
        int texture = RenderSystem.getShaderTexture(0);
        int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(eye));
        // Reconstruct the ray from the eye that captured the room, even while walking.
        Vec3 shift = eye.subtract(captured).scale(254);
        int colour = FastColor.ARGB32.color(255, 128 + (int) Math.round(shift.x),
            128 + (int) Math.round(shift.y), 128 + (int) Math.round(shift.z));
        GLASS.setupRenderState();
        ShaderWater.overlay(true);
        try {
            for (int i = 0; i < Math.min(LIMIT, VISIBLE.size()); i++) {
                Mirror mirror = VISIBLE.get(i);
                Vec3 centre = mirror.centre().subtract(eye).add(mirror.normal().scale(.003));
                Vec3 left = centre.subtract(mirror.right().scale(WIDTH));
                Vec3 right = centre.add(mirror.right().scale(WIDTH));
                RenderSystem.setShaderTexture(0, VIEWS[i].getColorTextureId());
                var out = Tesselator.getInstance().begin(GLASS.mode(), GLASS.format());
                ShaderPacks.markWater(out, true, RayWater.SILVER);
                corner(out, right, 1, 0, light, colour, mirror.normal());
                corner(out, left, 0, 0, light, colour, mirror.normal());
                corner(out, left, 0, 1, light, colour, mirror.normal());
                corner(out, right, 1, 1, light, colour, mirror.normal());
                BufferUploader.drawWithShader(out.buildOrThrow());
            }
        } finally {
            ShaderWater.overlay(false);
            GLASS.clearRenderState();
            RenderSystem.setShaderTexture(0, texture);
        }
    }

    private static void corner(BufferBuilder out, Vec3 edge, int u, int v, int light, int colour, Vec3 normal) {
        float y = (float) edge.y + (v == 0 ? -HEIGHT : HEIGHT);
        out.addVertex((float) edge.x, y, (float) edge.z).setColor(colour).setUv(u, v).setLight(light).setNormal((float) normal.x, 0, (float) normal.z);
    }

    static void clear() {
        captured = null;
        if (room != null) {
            room.close();
            room = null;
            VISIBLE.clear();
        }
        if (image != null) {
            for (int i = 0; i < VIEWS.length; i++) {
                if (VIEWS[i] != null) {
                    VIEWS[i].destroyBuffers();
                    VIEWS[i] = null;
                }
            }
            image.destroyBuffers();
            image = null;
            vertices.close();
            vertices = null;
            players = null;
        }
    }
}
