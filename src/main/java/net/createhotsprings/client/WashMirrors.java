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
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/** Capture the reflected room outside Iris by coplanar mirror clusters, then let Ray light it in the next frame. */
final class WashMirrors {
    static final float WIDTH = 6 / 16f;
    static final float HEIGHT = 5 / 16f;
    private static final double MAX_DISTANCE = 56.0;
    private static final double FADE_START = 48.0;
    private static final double DEW_PARTICLE_RANGE_SQR = 16.0 * 16.0;
    private static final int MAX_CLUSTERS = 12;
    private static final int MAX_W = 640;
    private static final int MAX_H = 200;
    private static final float FAR_DEPTH = 64f;
    private static final Vector3f UP = new Vector3f(0, 1, 0);
    private static final List<Mirror> VISIBLE = new ArrayList<>();
    private static final List<Cluster> CLUSTERS = new ArrayList<>();
    private static final List<MirrorDew> DUE_DEWS = new ArrayList<>();
    private static final TextureTarget[] VIEWS = new TextureTarget[MAX_CLUSTERS];
    private static final Comparator<Mirror> PLANE_ORDER = Comparator
        .comparingInt((Mirror m) -> m.facing().ordinal())
        .thenComparingInt(Mirror::planeCoord)
        .thenComparingDouble(Mirror::u)
        .thenComparingDouble(Mirror::v);
    private static final RenderType GLASS = RenderType.create("hot_spring_mirror", DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS, 4096,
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
    private static ShaderInstance film;
    private static MirrorRoom room;
    private static Vec3 captured;
    private static TextureTarget image;
    private static long lastSeen;
    private static ByteBufferBuilder vertices;
    private static MultiBufferSource.BufferSource players;

    private WashMirrors() { }

    private static final class Cluster {
        final List<Mirror> mirrors = new ArrayList<>();
        Vec3 normal;
        Vec3 right;
        Vec3 anchor;
        float anchorU;
        float anchorV;
        float uMin;
        float uMax;
        float vMin;
        float vMax;
        float dMin;
        int vw;
        int vh;
        int slot;

        void start(Mirror first, float dist) {
            mirrors.clear();
            mirrors.add(first);
            normal = first.normal();
            right = first.right();
            anchor = first.centre();
            anchorU = first.u();
            anchorV = first.v();
            uMin = first.u() - WIDTH;
            uMax = first.u() + WIDTH;
            vMin = first.v() - HEIGHT;
            vMax = first.v() + HEIGHT;
            dMin = dist;
        }

        boolean canAdd(Mirror next, Mirror prev, float dist) {
            if (next.facing() != prev.facing() || next.planeCoord() != prev.planeCoord()) {
                return false;
            }
            if (next.u() - prev.u() > 4.5f || Math.abs(next.v() - prev.v()) > 2.5f) {
                return false;
            }
            float newDMin = Math.min(dMin, dist);
            float newUMin = Math.min(uMin, next.u() - WIDTH);
            float newUMax = Math.max(uMax, next.u() + WIDTH);
            float newVMin = Math.min(vMin, next.v() - HEIGHT);
            float newVMax = Math.max(vMax, next.v() + HEIGHT);
            float maxSpanU = newDMin < 1.3f ? 1.0f : Math.min(26.0f, Math.max(3.75f, newDMin * 0.95f));
            float maxSpanV = newDMin < 1.3f ? 1.0f : Math.min(6.0f, Math.max(2.0f, newDMin * 0.6f));
            return newUMax - newUMin <= maxSpanU && newVMax - newVMin <= maxSpanV;
        }

        void add(Mirror next, float dist) {
            mirrors.add(next);
            uMin = Math.min(uMin, next.u() - WIDTH);
            uMax = Math.max(uMax, next.u() + WIDTH);
            vMin = Math.min(vMin, next.v() - HEIGHT);
            vMax = Math.max(vMax, next.v() + HEIGHT);
            dMin = Math.min(dMin, dist);
        }

        Vec3 centre() {
            float midU = (uMin + uMax) * 0.5f;
            float midV = (vMin + vMax) * 0.5f;
            return anchor.add(right.scale(midU - anchorU)).add(0, midV - anchorV, 0);
        }
    }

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
            event.registerShader(new ShaderInstance(event.getResourceProvider(), CreateHotSprings.id("mirror_film"), DefaultVertexFormat.POSITION_TEX),
                made -> film = made);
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
        double maxDistSqr = MAX_DISTANCE * MAX_DISTANCE;
        for (var mirror : room.nearby(mc.level, eye)) {
            if (eye.distanceToSqr(mirror.centre()) <= maxDistSqr && eye.subtract(mirror.centre()).dot(mirror.normal()) > .05
                    && event.getFrustum().isVisible(mirror.box()) && !MirrorRoom.occluded(mc.level, eye, mirror)) {
                VISIBLE.add(mirror);
            }
        }
        if (VISIBLE.isEmpty()) {
            CLUSTERS.clear();
            if (image != null && Math.abs(mc.level.getGameTime() - lastSeen) > 100) {
                clear();
            }
            return;
        }
        buildClusters(eye, mc.getWindow().getHeight(), event.getProjectionMatrix());
        if (CLUSTERS.isEmpty()) {
            return;
        }
        room.prepare();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long gameTime = mc.level.getGameTime();
        DUE_DEWS.clear();
        for (int ci = 0; ci < CLUSTERS.size(); ci++) {
            var cluster = CLUSTERS.get(ci);
            for (int mi = 0; mi < cluster.mirrors.size(); mi++) {
                var mirror = cluster.mirrors.get(mi);
                var dew = mirror.dew();
                if (dew.due(gameTime)) {
                    dew.begin(mirror);
                    if (eye.distanceToSqr(mirror.centre()) <= DEW_PARTICLE_RANGE_SQR) {
                        DUE_DEWS.add(dew);
                    }
                }
            }
        }
        if (!DUE_DEWS.isEmpty()) {
            SteamLayer.sampleDew(DUE_DEWS, partial);
        }

        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var stack = RenderSystem.getModelViewStack();
        int texture = RenderSystem.getShaderTexture(0);
        int second = RenderSystem.getShaderTexture(1);
        var shader = RenderSystem.getShader();
        float[] color = RenderSystem.getShaderColor().clone();
        int[] buildBudget = {4};
        long buildDeadline = MirrorRoom.buildDeadline();
        stack.pushMatrix();
        try {
            if (image == null) {
                image = new TextureTarget(MAX_W, MAX_H, true, Minecraft.ON_OSX);
                image.setFilterMode(GL11.GL_LINEAR);
                vertices = new ByteBufferBuilder(65536);
                players = MultiBufferSource.immediate(vertices);
            }
            lastSeen = gameTime;
            for (int i = 0; i < CLUSTERS.size(); i++) {
                var cluster = CLUSTERS.get(i);
                cluster.slot = i;
                if (VIEWS[i] == null) {
                    VIEWS[i] = new TextureTarget(MAX_W * 4, MAX_H, false, Minecraft.ON_OSX);
                    VIEWS[i].setFilterMode(GL11.GL_LINEAR);
                }
                reflect(mc, eye, cluster, partial, gameTime, VIEWS[i], buildBudget, buildDeadline, i == 0 ? DUE_DEWS : null);
            }
            captured = eye;
        } finally {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            RenderSystem.clearColor(0, 0, 0, 0);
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

    private static void buildClusters(Vec3 eye, int screenHeight, Matrix4f mainProjection) {
        VISIBLE.sort(PLANE_ORDER);
        CLUSTERS.clear();
        Cluster current = null;
        Mirror prev = null;
        for (int i = 0; i < VISIBLE.size(); i++) {
            var mirror = VISIBLE.get(i);
            float dist = (float) eye.distanceTo(mirror.centre());
            if (current != null && current.canAdd(mirror, prev, dist)) {
                current.add(mirror, dist);
            } else {
                current = new Cluster();
                current.start(mirror, dist);
                CLUSTERS.add(current);
            }
            prev = mirror;
        }
        if (CLUSTERS.size() > MAX_CLUSTERS) {
            CLUSTERS.sort(Comparator.comparingDouble(c -> c.dMin));
            CLUSTERS.subList(MAX_CLUSTERS, CLUSTERS.size()).clear();
        }
        float projY = Math.max(1f, Math.abs(mainProjection.m11()));
        for (int i = 0; i < CLUSTERS.size(); i++) {
            var cluster = CLUSTERS.get(i);
            float pxPerBlock = Math.min(320f, screenHeight * 0.5f * projY / Math.max(cluster.dMin, 0.45f));
            float spanU = cluster.uMax - cluster.uMin;
            float spanV = cluster.vMax - cluster.vMin;
            cluster.vw = Mth.clamp(Math.round(spanU * pxPerBlock), 32, MAX_W);
            cluster.vh = Mth.clamp(Math.round(spanV * pxPerBlock), 32, MAX_H);
        }
    }

    private static void reflect(Minecraft mc, Vec3 eye, Cluster cluster, float partial, long gameTime, TextureTarget target,
            int[] buildBudget, long buildDeadline, List<MirrorDew> plumeDews) {
        // The near plane is the mirror plane itself, shared by every mirror in the cluster.
        Vec3 normal = cluster.normal;
        Vec3 right = cluster.right;
        float depth = (float) eye.subtract(cluster.anchor).dot(normal);
        float eu = (float) eye.dot(right);
        float ev = (float) eye.y;
        Vec3 origin = room.origin();
        Vec3 from = eye.subtract(origin).subtract(normal.scale(2 * depth));
        var view = new Matrix4f().setLookAt(from.toVector3f(), from.add(normal).toVector3f(), UP);
        var projection = new Matrix4f().setFrustum(cluster.uMin - eu, cluster.uMax - eu, cluster.vMin - ev, cluster.vMax - ev,
            depth, depth + FAR_DEPTH);
        int vw = cluster.vw;
        int vh = cluster.vh;

        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.getModelViewStack().set(view);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1, 1, 1, 1);

        image.bindWrite(false);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(0, 0, vw, vh);
        RenderSystem.viewport(0, 0, vw, vh);
        RenderSystem.clearColor(0, 0, 0, 0);
        RenderSystem.clearDepth(1.0);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        var transform = projection.mul(view, new Matrix4f());
        CLIP.set(transform, false);
        room.draw(view, projection, CLIP, material, buildBudget, buildDeadline);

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

        CAMERA.aim(from.add(origin), cluster.centre());
        var puffs = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        CLIP.set(view.set(transform).translate((float) from.x, (float) from.y, (float) from.z), false);
        SteamLayer.reflect(puffs, CAMERA, CLIP, partial);
        room.plumes(puffs, CAMERA, CLIP, pose, partial, plumeDews);
        var data = puffs.build();

        // Material, geometry, per-mirror condensation and suspended steam share the four quarters of the cluster texture.
        target.bindWrite(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShaderTexture(0, image.getColorTextureId());
        RenderSystem.setShaderTexture(1, image.getDepthTextureId());
        RenderSystem.setShader(() -> pack);
        pack.getUniform("InverseView").set(transform.invert());
        pack.getUniform("ViewSize").set((float) vw, (float) vh);

        // Part 0: albedo with ambient occlusion.
        GL11.glScissor(0, 0, vw, vh);
        RenderSystem.viewport(0, 0, vw, vh);
        drawFullQuad();

        // Part 1: octahedral normal and reflection distance.
        GL11.glScissor(MAX_W, 0, vw, vh);
        RenderSystem.viewport(MAX_W, 0, vw, vh);
        drawFullQuad();

        // Part 2: per-mirror condensation film and droplets (only where moisture > 0).
        GL11.glScissor(2 * MAX_W, 0, vw, vh);
        RenderSystem.viewport(2 * MAX_W, 0, vw, vh);
        RenderSystem.clearColor(0.5f, 0.5f, 0f, 0f);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        float spanU = cluster.uMax - cluster.uMin;
        float spanV = cluster.vMax - cluster.vMin;
        float padU = Math.min(1f / vw, 0.1f / spanU);
        float padV = Math.min(1f / vh, 0.1f / spanV);
        boolean filmBound = false;
        for (int i = 0; i < cluster.mirrors.size(); i++) {
            var mirror = cluster.mirrors.get(i);
            var dew = mirror.dew();
            if (dew.prepare(gameTime, partial) <= 0.001f) {
                continue;
            }
            if (!filmBound) {
                RenderSystem.setShader(() -> film);
                filmBound = true;
            }
            dew.apply(film, gameTime, partial);
            float nu0 = ((mirror.u() - WIDTH) - cluster.uMin) / spanU;
            float nu1 = ((mirror.u() + WIDTH) - cluster.uMin) / spanU;
            float nv0 = ((mirror.v() - HEIGHT) - cluster.vMin) / spanV;
            float nv1 = ((mirror.v() + HEIGHT) - cluster.vMin) / spanV;
            float x0 = (nu0 - padU) * 2f - 1f;
            float x1 = (nu1 + padU) * 2f - 1f;
            float y0 = (nv0 - padV) * 2f - 1f;
            float y1 = (nv1 + padV) * 2f - 1f;
            float du = Math.max(nu1 - nu0, 1e-4f);
            float dv = Math.max(nv1 - nv0, 1e-4f);
            float su0 = -padU / du;
            float su1 = 1f + padU / du;
            float sv0 = -padV / dv;
            float sv1 = 1f + padV / dv;
            var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            quad.addVertex(x0, y0, 0).setUv(su0, sv0);
            quad.addVertex(x1, y0, 0).setUv(su1, sv0);
            quad.addVertex(x1, y1, 0).setUv(su1, sv1);
            quad.addVertex(x0, y1, 0).setUv(su0, sv1);
            BufferUploader.drawWithShader(quad.buildOrThrow());
        }

        // Part 3: reflected steam layer.
        GL11.glScissor(3 * MAX_W, 0, vw, vh);
        RenderSystem.viewport(3 * MAX_W, 0, vw, vh);
        RenderSystem.clearColor(0f, 0f, 0f, 0f);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        if (data != null) {
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            Vapour.select();
            RenderSystem.setShaderTexture(1, image.getDepthTextureId());
            steam.getUniform("NearDepth").set(depth);
            RenderSystem.setShader(() -> steam);
            BufferUploader.drawWithShader(data);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
        RenderSystem.enableDepthTest();
    }

    private static void drawFullQuad() {
        var corners = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        corners.addVertex(-1, -1, 0);
        corners.addVertex(1, -1, 0);
        corners.addVertex(1, 1, 0);
        corners.addVertex(-1, 1, 0);
        BufferUploader.drawWithShader(corners.buildOrThrow());
    }

    static void draw() {
        var mc = Minecraft.getInstance();
        if (captured == null || CLUSTERS.isEmpty() || !RayWater.loaded() || !ShaderPacks.rayOverlay() || mc.level == null) {
            return;
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        if (captured.distanceToSqr(eye) > .25) {
            return;
        }
        int texture = RenderSystem.getShaderTexture(0);
        // Reconstruct the ray from the eye that captured the room, even while walking.
        Vec3 shift = eye.subtract(captured).scale(254);
        int sr = Mth.clamp(128 + (int) Math.round(shift.x), 0, 255);
        int sg = Mth.clamp(128 + (int) Math.round(shift.y), 0, 255);
        int sb = Mth.clamp(128 + (int) Math.round(shift.z), 0, 255);
        GLASS.setupRenderState();
        ShaderWater.overlay(true);
        try {
            for (int ci = 0; ci < CLUSTERS.size(); ci++) {
                var cluster = CLUSTERS.get(ci);
                var view = VIEWS[cluster.slot];
                if (view == null || cluster.mirrors.isEmpty()) {
                    continue;
                }
                RenderSystem.setShaderTexture(0, view.getColorTextureId());
                var out = Tesselator.getInstance().begin(GLASS.mode(), GLASS.format());
                ShaderPacks.markWater(out, true, RayWater.SILVER);
                float spanU = cluster.uMax - cluster.uMin;
                float spanV = cluster.vMax - cluster.vMin;
                float scaleU = (float) cluster.vw / MAX_W;
                float scaleV = (float) cluster.vh / MAX_H;
                for (int mi = 0; mi < cluster.mirrors.size(); mi++) {
                    Mirror mirror = cluster.mirrors.get(mi);
                    double dist = eye.distanceTo(mirror.centre());
                    int alpha = dist <= FADE_START ? 255
                        : Mth.clamp((int) Math.round(255.0 * (1.0 - (dist - FADE_START) / (MAX_DISTANCE - FADE_START))), 0, 255);
                    if (alpha <= 0) {
                        continue;
                    }
                    int colour = FastColor.ARGB32.color(alpha, sr, sg, sb);
                    int light = LevelRenderer.getLightColor(mc.level, mirror.pos().relative(mirror.facing()));
                    Vec3 centre = mirror.centre().subtract(eye).add(mirror.normal().scale(.003));
                    Vec3 left = centre.subtract(mirror.right().scale(WIDTH));
                    Vec3 right = centre.add(mirror.right().scale(WIDTH));
                    float u0 = ((mirror.u() - WIDTH) - cluster.uMin) / spanU * scaleU;
                    float u1 = ((mirror.u() + WIDTH) - cluster.uMin) / spanU * scaleU;
                    float v0 = ((mirror.v() - HEIGHT) - cluster.vMin) / spanV * scaleV;
                    float v1 = ((mirror.v() + HEIGHT) - cluster.vMin) / spanV * scaleV;
                    corner(out, right, -HEIGHT, u1, v0, light, colour, mirror.normal());
                    corner(out, left, -HEIGHT, u0, v0, light, colour, mirror.normal());
                    corner(out, left, HEIGHT, u0, v1, light, colour, mirror.normal());
                    corner(out, right, HEIGHT, u1, v1, light, colour, mirror.normal());
                }
                var built = out.build();
                if (built != null) {
                    BufferUploader.drawWithShader(built);
                }
            }
        } finally {
            ShaderWater.overlay(false);
            GLASS.clearRenderState();
            RenderSystem.setShaderTexture(0, texture);
        }
    }

    private static void corner(BufferBuilder out, Vec3 edge, float dy, float u, float v, int light, int colour, Vec3 normal) {
        out.addVertex((float) edge.x, (float) edge.y + dy, (float) edge.z).setColor(colour).setUv(u, v).setLight(light)
            .setNormal((float) normal.x, 0, (float) normal.z);
    }

    static void clear() {
        captured = null;
        CLUSTERS.clear();
        DUE_DEWS.clear();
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
