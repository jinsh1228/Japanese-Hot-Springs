package net.createhotsprings.client;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Water builds up at nine points on the glass, independently of the viewer and the reflected image. */
final class MirrorDew {
    private static final int STEP = 5;
    private final BlockPos air;
    private final int seed;
    private final float[] received = new float[9];
    private final float[] previous = new float[9];
    private final float[] wet = new float[9];
    private final float[] shown = new float[9];
    private long sampled = Long.MIN_VALUE;
    private MirrorRoom.Mirror mirror;
    private Vec3 front;
    private float peak;

    MirrorDew(BlockPos pos, Direction facing) {
        air = pos.relative(facing);
        seed = (int) Mth.getSeed(pos);
    }

    boolean due(long now) {
        return now < sampled || now >= sampled + STEP;
    }

    MirrorDew begin(MirrorRoom.Mirror pane) {
        mirror = pane;
        if (front == null) {
            front = pane.centre().add(pane.normal().scale(.01));
        }
        Arrays.fill(received, 0);
        return this;
    }

    boolean near(double x, double y, double z) {
        return mirror.centre().distanceToSqr(x, y, z) <= 6.25;
    }

    void puff(double x, double y, double z, float width, float height, float strength) {
        var centre = mirror.centre();
        double dx = x - centre.x;
        double dy = y - centre.y;
        double dz = z - centre.z;
        double depth = dx * mirror.normal().x + dz * mirror.normal().z;
        double across = dx * mirror.right().x + dz * mirror.right().z;
        double spread = Math.min(1.85, .18 + .85 * width);
        double rise = Math.min(1.85, .18 + .85 * height);
        if (strength <= 0 || depth <= 0 || depth >= spread || Math.abs(across) > spread + WashMirrors.WIDTH || Math.abs(dy) > rise + WashMirrors.HEIGHT) {
            return;
        }
        var mc = Minecraft.getInstance();
        if (mc.level.clip(new ClipContext(front, new Vec3(x, y, z), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                mc.player)).getType() != HitResult.Type.MISS) {
            return;
        }
        for (int row = 0; row < 3; row++) {
            double up = (dy - (row - 1) * WashMirrors.HEIGHT) / rise;
            for (int col = 0; col < 3; col++) {
                double side = across - (col - 1) * WashMirrors.WIDTH;
                float weight = (float) (1 - up * up - (depth * depth + side * side) / (spread * spread));
                if (weight > 0) {
                    received[3 * row + col] += strength * weight * weight;
                }
            }
        }
    }

    float prepare(long now, float partial) {
        if (mirror != null) {
            float room = IndoorSteam.mirrorDensity(air) * SteamLook.density();
            boolean first = sampled == Long.MIN_VALUE || now < sampled;
            float elapsed = first ? STEP : Math.min(200, now - sampled);
            for (int i = 0; i < wet.length; i++) {
                float ambient = Math.min(1, room * (.82f + .13f * (i / 3)));
                float target = ambient + (1 - ambient) * received[i] / (.24f + received[i]);
                previous[i] = first ? ambient : wet[i];
                float rate = target > previous[i] ? .022f : .006f;
                wet[i] = Mth.approach(previous[i], target, rate * elapsed);
            }
            sampled = now;
            mirror = null;
        }
        float step = Mth.clamp((now - sampled + partial) / STEP, 0, 1);
        peak = 0;
        for (int i = 0; i < wet.length; i++) {
            shown[i] = Mth.lerp(step, previous[i], wet[i]);
            peak = Math.max(peak, shown[i]);
        }
        return peak;
    }

    void apply(ShaderInstance shader, long now, float partial) {
        shader.getUniform("Glass").set((float) (seed & 255), (float) ((seed >>> 8) & 255), (now % 163840 + partial) / 20, peak);
        shader.getUniform("Low").set(shown[0], shown[1], shown[2]);
        shader.getUniform("Middle").set(shown[3], shown[4], shown[5]);
        shader.getUniform("High").set(shown[6], shown[7], shown[8]);
    }
}
