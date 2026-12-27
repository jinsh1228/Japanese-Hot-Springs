package net.createhotsprings.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.createhotsprings.bath.BathWaterColor;
import net.createhotsprings.bath.SpringVentBlock;
import net.createhotsprings.registry.HSDecor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A single mesh of the room, shared by all the mirrors in sight. */
final class MirrorRoom {
    private static final int REACH = 12;
    private static final int HEIGHT = 8;
    private static final Direction[] SIDES = Direction.values();
    private static final ResourceLocation STILL = ResourceLocation.withDefaultNamespace("block/water_still");

    record Mirror(Vec3 centre, Vec3 normal, Vec3 right, AABB box, IndoorSteam.MirrorMist mist) { }

    private ClientLevel level;
    private BlockPos origin;
    private int generation;
    private int stamp;
    private final List<Mirror> mirrors = new ArrayList<>();
    private VertexBuffer blocks;
    private VertexBuffer liquids;
    private VertexBuffer baths;
    private AABB bounds;
    private long nextBuild;
    private long nextLook;
    private List<Surface> surfaces = List.of();
    private boolean built;

    private record Surface(Overflow.Pool pool, int colour) { }

    List<Mirror> nearby(ClientLevel world, Vec3 eye) {
        int now = ClientBlocks.generation();
        boolean moved = world != level || !origin.closerToCenterThan(eye, 4);
        if (!moved && now == generation) {
            return mirrors;
        }
        generation = now;
        if (moved) {
            level = world;
            origin = BlockPos.containing(eye);
            bounds = new AABB(origin).inflate(REACH, HEIGHT, REACH);
            nextBuild = Long.MIN_VALUE;
            surfaces = List.of();
        }
        int x = origin.getX();
        int y = origin.getY();
        int z = origin.getZ();
        int changed = ClientBlocks.areaStamp(x - REACH - 1, y - REACH - 1, z - REACH - 1, x + REACH + 1, y + REACH + 1, z + REACH + 1);
        if (!moved && changed == stamp) {
            return mirrors;
        }
        stamp = changed;
        built = false;
        mirrors.clear();
        var mirror = HSDecor.get("wash_mirror");
        for (int cx = (x - REACH) >> 4; cx <= (x + REACH) >> 4; cx++) {
            for (int cz = (z - REACH) >> 4; cz <= (z + REACH) >> 4; cz++) {
                var chunk = world.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null) {
                    chunk.findBlocks(state -> state.is(mirror), (pos, state) -> {
                        if (pos.distSqr(origin) <= REACH * REACH) {
                            Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                            Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
                            Vec3 centre = Vec3.atCenterOf(pos).add(0, .0625, 0).subtract(normal.scale(.4375));
                            mirrors.add(new Mirror(centre, normal, new Vec3(-normal.z, 0, normal.x), new AABB(pos),
                                new IndoorSteam.MirrorMist(pos.relative(facing))));
                        }
                    });
                }
            }
        }
        return mirrors;
    }

    Vec3 origin() {
        return Vec3.atLowerCornerOf(origin);
    }

    boolean contains(Vec3 point) {
        return bounds.contains(point);
    }

    void prepare() {
        long now = level.getGameTime();
        if (!built) {
            if (now < nextBuild) {
                return;
            }
            build();
            nextBuild = now + 4;
        }
        if (!built || now >= nextLook) {
            var water = new ArrayList<Surface>();
            for (var pool : Overflow.pools(level, null, origin.offset(-REACH, 0, -REACH), origin.offset(REACH, 0, REACH))) {
                if (!pool.bath().riverbed() && bounds.intersects(pool.shape().bounds())) {
                    int colour = pool.shape().muddy() ? 0xED967E69 : BathWaterColor.of(pool.bath().water());
                    if (pool.bath().origin() == SpringVentBlock.Origin.SEA_CAVE) {
                        colour = BathWaterColor.grotto(colour);
                    }
                    water.add(new Surface(pool, colour));
                }
            }
            if (!built || !water.equals(surfaces)) {
                surfaces = water;
                fillBaths();
            }
            nextLook = now + 10;
            built = true;
        }
    }

    void draw(Matrix4f view, Matrix4f projection, ShaderInstance shader) {
        draw(blocks, RenderType.cutout(), view, projection, shader);
    }

    void water(Matrix4f view, Matrix4f projection) {
        if (liquids == null && baths == null) {
            return;
        }
        // Keep the light levels of the floor under the water in the alpha channel.
        RenderSystem.colorMask(true, true, true, false);
        try {
            draw(liquids, RenderType.translucent(), view, projection, null);
            draw(baths, RenderType.translucent(), view, projection, null);
        } finally {
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private static void draw(VertexBuffer mesh, RenderType type, Matrix4f view, Matrix4f projection, ShaderInstance shader) {
        if (mesh == null) {
            return;
        }
        type.setupRenderState();
        mesh.bind();
        mesh.drawWithShader(view, projection, shader == null ? RenderSystem.getShader() : shader);
        VertexBuffer.unbind();
        type.clearRenderState();
    }

    private static VertexBuffer upload(VertexBuffer buffer, BufferBuilder out) {
        var data = out.build();
        if (data == null) {
            if (buffer != null) {
                buffer.close();
            }
            return null;
        }
        if (buffer == null) {
            buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        }
        buffer.bind();
        buffer.upload(data);
        VertexBuffer.unbind();
        return buffer;
    }

    private void build() {
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var pose = new PoseStack();
        var random = RandomSource.create();
        ModelBlockRenderer.enableCaching();
        try (var vertices = new ByteBufferBuilder(262144); var fluid = new ByteBufferBuilder(65536)) {
            var out = new BufferBuilder(vertices, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var wet = new BufferBuilder(fluid, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var lamp = new VertexConsumerWrapper(out) {
                @Override
                public VertexConsumer setUv2(int block, int sky) {
                    return parent.setUv2(block + 256, sky);
                }
            };
            var offset = new BlockPos.MutableBlockPos();
            var shifted = new VertexConsumerWrapper(wet) {
                @Override
                public VertexConsumer addVertex(float x, float y, float z) {
                    return parent.addVertex(x + offset.getX(), y + offset.getY(), z + offset.getZ());
                }
            };
            var neighbour = new BlockPos.MutableBlockPos();
            var from = origin.offset(-REACH, -HEIGHT, -REACH);
            var to = origin.offset(REACH, HEIGHT, REACH);
            var chunks = level.getChunkSource();
            for (int cx = from.getX() >> 4; cx <= to.getX() >> 4; cx++) {
                for (int cz = from.getZ() >> 4; cz <= to.getZ() >> 4; cz++) {
                    var chunk = chunks.getChunkNow(cx, cz);
                    if (chunk == null) {
                        continue;
                    }
                    offset.set((cx << 4) - origin.getX(), 0, (cz << 4) - origin.getZ());
                    var at = chunk.getPos();
                    for (var pos : BlockPos.betweenClosed(Math.max(from.getX(), at.getMinBlockX()), from.getY(), Math.max(from.getZ(), at.getMinBlockZ()),
                            Math.min(to.getX(), at.getMaxBlockX()), to.getY(), Math.min(to.getZ(), at.getMaxBlockZ()))) {
                        var state = chunk.getBlockState(pos);
                        if (!state.getFluidState().isEmpty()) {
                            // The liquid renderer emits vertices relative to the chunk section.
                            offset.setY((pos.getY() & ~15) - origin.getY());
                            renderer.renderLiquid(pos, level, shifted, state, state.getFluidState());
                        }
                        if (state.getRenderShape() != RenderShape.MODEL || state.isSolidRender(level, pos) && enclosed(pos, neighbour)) {
                            continue;
                        }
                        var data = level.getModelDataManager().getAt(pos);
                        data = renderer.getBlockModel(state).getModelData(level, pos, state, data);
                        pose.pushPose();
                        pose.translate(pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ());
                        var target = state.getLightEmission(level, pos) > 0 ? lamp : out;
                        renderer.renderBatched(state, pos, level, pose, target, true, random, data, null);
                        pose.popPose();
                    }
                }
            }
            blocks = upload(blocks, out);
            liquids = upload(liquids, wet);
        } finally {
            ModelBlockRenderer.clearCache();
        }
    }

    private boolean enclosed(BlockPos pos, BlockPos.MutableBlockPos neighbour) {
        for (var side : SIDES) {
            neighbour.setWithOffset(pos, side);
            if (!level.getBlockState(neighbour).isSolidRender(level, neighbour)) {
                return false;
            }
        }
        return true;
    }

    private void fillBaths() {
        if (surfaces.isEmpty()) {
            if (baths != null) {
                baths.close();
                baths = null;
            }
            return;
        }
        var sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(STILL);
        var up = new Vector3f(0, 1, 0);
        var matrix = new Matrix4f();
        try (var vertices = new ByteBufferBuilder(65536)) {
            var out = new BufferBuilder(vertices, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            for (var surface : surfaces) {
                var pool = surface.pool();
                float y = (float) (pool.top() - origin.getY()) - .002f;
                for (var column : pool.shape().columns()) {
                    int x = column.getX() - origin.getX();
                    int z = column.getZ() - origin.getZ();
                    if (Math.abs(x) > REACH || Math.abs(z) > REACH || pool.top() <= pool.shape().bottomY(column) || pool.bath().covered(column)) {
                        continue;
                    }
                    int light = LevelRenderer.getLightColor(level, column.atY((int) Math.floor(pool.top())));
                    int tint = surface.colour();
                    Mesh.vertex(matrix, out, x, y, z, tint, sprite.getU0(), sprite.getV0(), light, up);
                    Mesh.vertex(matrix, out, x, y, z + 1, tint, sprite.getU0(), sprite.getV1(), light, up);
                    Mesh.vertex(matrix, out, x + 1, y, z + 1, tint, sprite.getU1(), sprite.getV1(), light, up);
                    Mesh.vertex(matrix, out, x + 1, y, z, tint, sprite.getU1(), sprite.getV0(), light, up);
                }
            }
            baths = upload(baths, out);
        }
    }

    void close() {
        if (blocks != null) {
            blocks.close();
        }
        if (liquids != null) {
            liquids.close();
        }
        if (baths != null) {
            baths.close();
        }
    }
}
