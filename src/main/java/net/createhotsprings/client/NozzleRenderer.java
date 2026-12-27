package net.createhotsprings.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.flow.ChannelEffects;
import net.createhotsprings.flow.ChannelEntity;
import net.createhotsprings.flow.NozzleBlock;
import net.createhotsprings.flow.NozzleEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The thin stream of a shower spout: the arc of a flume's waterfall, narrowed to a few pixels, from the pipe's open front down to the water. */
public final class NozzleRenderer implements BlockEntityRenderer<NozzleEntity> {
    private static final ResourceLocation FLOW = ResourceLocation.withDefaultNamespace("block/water_flow");
    private static final ResourceLocation CASCADE = CreateHotSprings.id("block/thermal_cascade");
    /** The height of the water in the channel, and half the width of the stream. */
    public static final float AXIS = .3f;
    public static final float HALF_WIDTH = .14f;

    private static final NozzleBlock.Kind ROCK = NozzleBlock.Kind.ROCK;
    private static final float ROCK_DEPTH = ROCK.waterY() - 2 / 16f;
    private static final RockRow[] ROCK_SURFACE = {
        new RockRow(16, 16, ROCK.inletY(), ROCK.channelHalf(), 0),
        ledge(7.5f, 2, 0),
        ledge(6.5f, 1.88f, .04f),
        ledge(5.5f, 1.3f, .10f),
        ledge(4.25f, .25f, .24f),
        lip(0), lip(.33f), lip(.67f), lip(1)
    };

    private final Mesh rock = new Mesh();
    private final int[] colors = new int[ROCK_SURFACE.length];
    private TextureAtlasSprite rockSprite;

    public NozzleRenderer(BlockEntityRendererProvider.Context context) { }

    private record RockRow(float left, float right, float y, float half, float foam) {
        void vertex(Mesh mesh, TextureAtlasSprite sprite, int row, boolean east, float nx, float ny, float nz) {
            float z = east ? right : left;
            mesh.addVertex(east ? half : -half, y, (z - 8) / 16).setColor(0xff000000 | row)
                .setUv(sprite.getU(east ? .5f : 0), sprite.getV((16 - z) / 32)).setNormal(nx, ny, nz);
        }

        ChannelRenderer.Section side(float z) {
            return new ChannelRenderer.Section(0, y, (z - 8) / 16, half, ROCK_DEPTH / 2, 0);
        }
    }

    // The right stone reaches two pixels farther out, so that side tips over a little later.
    private static RockRow ledge(float left, float rise, float foam) {
        return new RockRow(left, left - 2, ROCK.waterY() + rise / 16, ROCK.channelHalf(), foam);
    }

    private static RockRow lip(float t) {
        float half = Mth.lerp(t * t * (2 - t), ROCK.channelHalf(), ROCK.streamHalf());
        return new RockRow(3 * (1 - t), 1 - t, ROCK.waterY(), half, .10f * (1 - t));
    }

    private void shapeRockWater(TextureAtlasSprite flow) {
        rock.clear();
        var pose = new PoseStack().last();
        for (int i = 1; i < ROCK_SURFACE.length; i++) {
            var a = ROCK_SURFACE[i - 1];
            var b = ROCK_SURFACE[i];
            float slope = (a.y() - b.y()) * 16 / (a.left() - b.left());
            float across = slope * (a.left() - a.right()) / (32 * a.half());
            float ny = 1 / Mth.sqrt(1 + slope * slope + across * across);
            float nx = -across * ny;
            float nz = -slope * ny;
            a.vertex(rock, flow, i - 1, false, nx, ny, nz);
            a.vertex(rock, flow, i - 1, true, nx, ny, nz);
            b.vertex(rock, flow, i, true, nx, ny, nz);
            b.vertex(rock, flow, i, false, nx, ny, nz);
            if (a.y() == ROCK.waterY()) {
                int start = 0xff000000 | (i - 1);
                int end = 0xff000000 | i;
                ChannelRenderer.strip(pose, rock, flow, 0, start, end, a.side(a.left()), b.side(b.left()), -1, -2, -1, 0,
                    (16 - a.left()) / 32, (16 - b.left()) / 32);
                ChannelRenderer.strip(pose, rock, flow, 0, start, end, a.side(a.right()), b.side(b.right()), 1, 0, 1, -2,
                    (16 - a.right()) / 32, (16 - b.right()) / 32);
            }
        }
    }

    private void rockWater(PoseStack.Pose p, VertexConsumer out, TextureAtlasSprite flow, int light, int surface) {
        if (rockSprite != flow) {
            shapeRockWater(flow);
            rockSprite = flow;
        }
        if (colors[0] != surface) {
            for (int i = 0; i < colors.length; i++) {
                colors[i] = FastColor.ARGB32.lerp(ROCK_SURFACE[i].foam(), surface, 0xfff4fafc);
            }
        }
        rock.draw(p, out, light, colors);
    }

    @Override
    public void render(NozzleEntity nozzle, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        MineralFilm.nozzle(nozzle, pose, buffers, light);
        if (nozzle.flow() <= 0 || nozzle.getLevel() == null) {
            return;
        }
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        float bottom = nozzle.bottom() - nozzle.getBlockPos().getY();
        float time = (nozzle.getLevel().getGameTime() % 2000 + partial) / 20f;
        pose.pushPose();
        pose.translate(.5, 0, .5);
        // Local -Z is the way the pipe points, as it is for a flume.
        pose.mulPose(Axis.YP.rotationDegrees(180 - nozzle.facing().toYRot() - (nozzle.kind().diagonal() ? 45 : 0)));
        // The water in the open channel, seen from above, running out through the cut front into the arc.
        var flow = atlas.apply(FLOW);
        var out = ShaderWater.surface(nozzle.getLevel(), buffers);
        var kind = nozzle.kind();
        float y = kind.waterY();
        float half = kind.channelHalf();
        int color = nozzle.waterColor();
        float depth = switch (kind) {
            case LOG -> y - 4 / 16f;
            case ROCK -> ROCK_DEPTH;
            case MASU -> y - 5 / 16f;
            default -> 0;
        };
        int surface = depth > 0 ? color | 0xff000000 : color;
        var p = pose.last();
        float back = .5f;
        if (kind == NozzleBlock.Kind.MASU) {
            // The pool spans the box. Only the middle eight pixels run on through the notch.
            back = -4 / 16f;
            float edge = 6 / 16f;
            out.addVertex(p, -edge, y, .5f).setColor(surface).setUv(flow.getU(0), flow.getV(0)).setLight(light).setNormal(p, 0, 1, 0);
            out.addVertex(p, edge, y, .5f).setColor(surface).setUv(flow.getU(.5f), flow.getV(0)).setLight(light).setNormal(p, 0, 1, 0);
            out.addVertex(p, edge, y, back).setColor(surface).setUv(flow.getU(.5f), flow.getV(.5f)).setLight(light).setNormal(p, 0, 1, 0);
            out.addVertex(p, -edge, y, back).setColor(surface).setUv(flow.getU(0), flow.getV(.5f)).setLight(light).setNormal(p, 0, 1, 0);
        } else if (kind == ROCK) {
            half = kind.streamHalf();
            rockWater(p, out, flow, light, surface);
        } else if (kind == NozzleBlock.Kind.SEAT) {
            // Down the back of the seat in a thin film, out of the slot along its top.
            back = 3 / 16f;
            float z = back - .012f;
            float top = 15 / 16f;
            float down = -time * .9f % 1;
            float v0 = down < 0 ? down + 1 : down;
            float length = (top - y) / 2;
            v0 = v0 / 2;
            out.addVertex(p, half, top, z).setColor(color).setUv(flow.getU(0), flow.getV(v0)).setLight(light).setNormal(p, 0, 0, -1);
            out.addVertex(p, half, y, z).setColor(color).setUv(flow.getU(0), flow.getV(v0 + length)).setLight(light).setNormal(p, 0, 0, -1);
            out.addVertex(p, -half, y, z).setColor(color).setUv(flow.getU(.5f), flow.getV(v0 + length)).setLight(light).setNormal(p, 0, 0, -1);
            out.addVertex(p, -half, top, z).setColor(color).setUv(flow.getU(.5f), flow.getV(v0)).setLight(light).setNormal(p, 0, 0, -1);
        }
        // The sprite runs by itself, down the way its v grows.
        int flowing = Math.max(2, nozzle.flow() / 3);
        float reach = ChannelEntity.fallReach(flowing, y - bottom, 0);
        float landing = kind.landingHalf(reach);
        float brink = (back + .5f) / 2;
        FallLip lip = null;
        if (!kind.diagonal()) {
            if (kind != ROCK) {
                out.addVertex(p, -half, y, back).setColor(surface).setUv(flow.getU(0), flow.getV(0)).setLight(light).setNormal(p, 0, 1, 0);
                out.addVertex(p, half, y, back).setColor(surface).setUv(flow.getU(.5f), flow.getV(0)).setLight(light).setNormal(p, 0, 1, 0);
                out.addVertex(p, half, y, -.5f).setColor(surface).setUv(flow.getU(.5f), flow.getV(brink)).setLight(light).setNormal(p, 0, 1, 0);
                out.addVertex(p, -half, y, -.5f).setColor(surface).setUv(flow.getU(0), flow.getV(brink)).setLight(light).setNormal(p, 0, 1, 0);
            }
            float flare = kind == ROCK ? landing / half - 1 : 0;
            lip = new FallLip(flow, new FallLip.Skin(.25f, brink, .25f / half, 0, 0, .5f), surface, light, depth, flare);
        }
        var front = nozzle.facing();
        // Of a stream that runs between two sides the little that misses a flume is not worth a cut.
        var flume = kind.diagonal() ? null : nozzle.caught(y);
        ChannelRenderer.cascade(pose.last(), ShaderWater.falling(nozzle.getLevel(), buffers), atlas.apply(CASCADE), light,
            color, y, bottom, 0, depth > 0 ? half : kind.streamHalf(), flowing, lip, flume, FallTear.out(nozzle.getLevel(), buffers, flume));
        pose.popPose();
        float away = flume == null ? .5f + reach : flume.strike(.5f + reach);
        var turned = front.getClockWise();
        float dx = kind.diagonal() ? (front.getStepX() + turned.getStepX()) * Mth.SQRT_OF_TWO / 2 : front.getStepX();
        float dz = kind.diagonal() ? (front.getStepZ() + turned.getStepZ()) * Mth.SQRT_OF_TWO / 2 : front.getStepZ();
        var at = nozzle.getBlockPos();
        JetFoot.land(nozzle, 0, new Vec3(at.getX() + .5 + dx * away, nozzle.bottom(), at.getZ() + .5 + dz * away), dx, dz, landing,
            ChannelEffects.jetForce(y - bottom, nozzle.flow(), landing), pose, buffers);
        if (flume != null) {
            ChannelRenderer.spills(nozzle.getLevel(), at, nozzle, 0, flume, front, y, bottom, reach, landing, nozzle.flow(), pose, buffers);
        }
    }

    @Override
    public boolean shouldRenderOffScreen(NozzleEntity nozzle) {
        return nozzle.flow() > 0;
    }

    @Override
    public AABB getRenderBoundingBox(NozzleEntity nozzle) {
        var pos = nozzle.getBlockPos();
        int drop = Math.max(0, nozzle.fall());
        return new AABB(pos.getX() - 2, pos.getY() - Math.max(drop + 1, nozzle.beside()), pos.getZ() - 2, pos.getX() + 3, pos.getY() + 1, pos.getZ() + 3);
    }
}
