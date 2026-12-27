package net.createhotsprings.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.createhotsprings.bath.BathWaterColor;
import net.createhotsprings.bath.SpringVentBlock;
import net.createhotsprings.registry.HSDecor;
import net.minecraft.client.Camera;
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
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A single mesh of the room, shared by all the mirrors in sight. */
final class MirrorRoom {
    private static final int REACH = 12;
    private static final int HEIGHT = 8;
    private static final int TILE = 8;
    private static final int RANGE = 32;
    private static final Direction[] SIDES = Direction.values();
    private static final ResourceLocation STILL = ResourceLocation.withDefaultNamespace("block/water_still");

    record Mirror(Vec3 centre, Vec3 normal, Vec3 right, AABB box, MirrorDew dew) { }

    private ClientLevel level;
    private BlockPos origin;
    private int generation;
    private int stamp;
    private Long2ObjectOpenHashMap<Mirror> mirrors = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();
    private final List<Tile> visible = new ArrayList<>();
    private final Matrix4f local = new Matrix4f();
    private VertexBuffer baths;
    private AABB bounds;
    private long nextLook;
    private List<Surface> surfaces = List.of();
    private boolean built;

    private record Surface(Overflow.Pool pool, int colour) { }

    Collection<Mirror> nearby(ClientLevel world, Vec3 eye) {
        int now = ClientBlocks.generation();
        if (world != level) {
            mirrors.clear();
        }
        boolean moved = world != level || !origin.closerToCenterThan(eye, 4);
        if (!moved && now == generation) {
            return mirrors.values();
        }
        generation = now;
        if (moved) {
            level = world;
            origin = BlockPos.containing(eye);
            bounds = new AABB(origin).inflate(REACH, HEIGHT, REACH);
            var it = tiles.values().iterator();
            while (it.hasNext()) {
                var tile = it.next();
                if (!tile.near(origin)) {
                    tile.close();
                    it.remove();
                }
            }
            surfaces = List.of();
        }
        int x = origin.getX();
        int y = origin.getY();
        int z = origin.getZ();
        int changed = ClientBlocks.areaStamp(x - REACH - 1, y - REACH - 1, z - REACH - 1, x + REACH + 1, y + REACH + 1, z + REACH + 1);
        if (!moved && changed == stamp) {
            return mirrors.values();
        }
        stamp = changed;
        built = false;
        var previous = mirrors;
        mirrors = new Long2ObjectOpenHashMap<>();
        var mirror = HSDecor.get("wash_mirror");
        for (int cx = (x - REACH) >> 4; cx <= (x + REACH) >> 4; cx++) {
            for (int cz = (z - REACH) >> 4; cz <= (z + REACH) >> 4; cz++) {
                var chunk = world.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null) {
                    chunk.findBlocks(state -> state.is(mirror), (pos, state) -> {
                        if (pos.distSqr(origin) <= REACH * REACH) {
                            Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                            Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
                            var kept = previous.get(pos.asLong());
                            if (kept != null && kept.normal().equals(normal)) {
                                mirrors.put(pos.asLong(), kept);
                                return;
                            }
                            Vec3 centre = Vec3.atCenterOf(pos).add(0, .0625, 0).subtract(normal.scale(.4375));
                            mirrors.put(pos.asLong(), new Mirror(centre, normal, new Vec3(-normal.z, 0, normal.x), new AABB(pos),
                                new MirrorDew(pos, facing)));
                        }
                    });
                }
            }
        }
        return mirrors.values();
    }

    Vec3 origin() {
        return Vec3.atLowerCornerOf(origin);
    }

    boolean contains(Vec3 point) {
        return bounds.contains(point);
    }

    void prepare() {
        long now = level.getGameTime();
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

    void plumes(VertexConsumer out, Camera camera, FrustumIntersection clip, PoseStack pose, float partial, MirrorDew dew) {
        for (var surface : surfaces) {
            var pool = surface.pool();
            if (pool.shape().columns().size() > 256 && !pool.bath().isRemoved()) {
                var pos = pool.bath().getBlockPos();
                var eye = camera.getPosition();
                pose.pushPose();
                pose.translate(pos.getX() - eye.x, pos.getY() - eye.y, pos.getZ() - eye.z);
                LakeSteam.draw(pool.bath(), pool.top(), partial, pose, camera, out, clip, dew);
                pose.popPose();
            }
        }
    }

    private static final class Tile {
        final BlockPos base;
        VertexBuffer blocks;
        VertexBuffer liquids;
        int generation;
        int stamp = -1;
        long nextBuild = Long.MIN_VALUE;

        Tile(int x, int y, int z) {
            base = new BlockPos(x, y, z);
        }

        boolean near(BlockPos pos) {
            return Math.abs(base.getX() - pos.getX()) <= RANGE + TILE && Math.abs(base.getZ() - pos.getZ()) <= RANGE + TILE
                && Math.abs(base.getY() - pos.getY()) <= RANGE / 2 + TILE;
        }

        void close() {
            if (blocks != null) {
                blocks.close();
            }
            if (liquids != null) {
                liquids.close();
            }
        }
    }

    // The far wall of a hall can be well outside the player's neighbourhood at an oblique angle.
    void draw(Matrix4f view, Matrix4f projection, FrustumIntersection clip, ShaderInstance shader) {
        visible.clear();
        long now = level.getGameTime();
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        for (int x = (ox - RANGE) & -TILE; x <= ox + RANGE; x += TILE) {
            for (int z = (oz - RANGE) & -TILE; z <= oz + RANGE; z += TILE) {
                for (int y = (oy - RANGE / 2) & -TILE; y <= oy + RANGE / 2; y += TILE) {
                    if (!clip.testAab(x - ox - 1, y - oy - 1, z - oz - 1, x - ox + TILE + 1, y - oy + TILE + 1, z - oz + TILE + 1)) {
                        continue;
                    }
                    long key = BlockPos.asLong(x, y, z);
                    var tile = tiles.get(key);
                    if (tile == null) {
                        tile = new Tile(x, y, z);
                        tiles.put(key, tile);
                    }
                    if (tile.generation != generation && now >= tile.nextBuild) {
                        int changed = ClientBlocks.areaStamp(x - 1, y - 1, z - 1, x + TILE, y + TILE, z + TILE);
                        if (tile.stamp != changed) {
                            build(tile);
                            tile.stamp = changed;
                            tile.nextBuild = now + 4;
                        }
                        tile.generation = generation;
                    }
                    if (tile.blocks != null || tile.liquids != null) {
                        visible.add(tile);
                    }
                }
            }
        }
        draw(view, projection, RenderType.cutout(), shader);
    }

    void water(Matrix4f view, Matrix4f projection) {
        // Keep the light levels of the floor under the water in the alpha channel.
        RenderSystem.colorMask(true, true, true, false);
        try {
            draw(view, projection, RenderType.translucent(), null);
        } finally {
            RenderSystem.colorMask(true, true, true, true);
        }
    }

    private void draw(Matrix4f view, Matrix4f projection, RenderType type, ShaderInstance shader) {
        type.setupRenderState();
        try {
            var program = shader == null ? RenderSystem.getShader() : shader;
            for (var tile : visible) {
                var mesh = shader == null ? tile.liquids : tile.blocks;
                if (mesh != null) {
                    var pos = tile.base;
                    view.translate(pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ(), local);
                    mesh.bind();
                    mesh.drawWithShader(local, projection, program);
                }
            }
            if (shader == null && baths != null) {
                baths.bind();
                baths.drawWithShader(view, projection, program);
            }
        } finally {
            VertexBuffer.unbind();
            type.clearRenderState();
        }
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

    private void build(Tile tile) {
        var base = tile.base;
        var chunk = level.getChunkSource().getChunkNow(base.getX() >> 4, base.getZ() >> 4);
        if (chunk == null || level.isOutsideBuildHeight(base) || chunk.getSection(level.getSectionIndex(base.getY())).hasOnlyAir()) {
            tile.close();
            tile.blocks = null;
            tile.liquids = null;
            return;
        }
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var pose = new PoseStack();
        var random = RandomSource.create();
        ModelBlockRenderer.enableCaching();
        try (var vertices = new ByteBufferBuilder(65536); var fluid = new ByteBufferBuilder(16384)) {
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
            offset.set(-(base.getX() & 15), 0, -(base.getZ() & 15));
            for (var pos : BlockPos.betweenClosed(base, base.offset(TILE - 1, TILE - 1, TILE - 1))) {
                var state = chunk.getBlockState(pos);
                if (!state.getFluidState().isEmpty()) {
                    // The liquid renderer emits vertices relative to the chunk section.
                    offset.setY((pos.getY() & ~15) - base.getY());
                    renderer.renderLiquid(pos, level, shifted, state, state.getFluidState());
                }
                if (state.getRenderShape() != RenderShape.MODEL || state.isSolidRender(level, pos) && enclosed(pos, neighbour)) {
                    continue;
                }
                var data = level.getModelDataManager().getAt(pos);
                data = renderer.getBlockModel(state).getModelData(level, pos, state, data);
                pose.pushPose();
                pose.translate(pos.getX() - base.getX(), pos.getY() - base.getY(), pos.getZ() - base.getZ());
                var target = state.getLightEmission(level, pos) > 0 ? lamp : out;
                renderer.renderBatched(state, pos, level, pose, target, true, random, data, null);
                pose.popPose();
            }
            tile.blocks = upload(tile.blocks, out);
            tile.liquids = upload(tile.liquids, wet);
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
        for (var tile : tiles.values()) {
            tile.close();
        }
        tiles.clear();
        visible.clear();
        if (baths != null) {
            baths.close();
        }
    }
}
