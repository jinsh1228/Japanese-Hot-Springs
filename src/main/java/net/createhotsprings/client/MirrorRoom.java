package net.createhotsprings.client;

import java.util.ArrayList;
import java.util.Comparator;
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
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** A single mesh of the room, shared by all the mirrors in sight. */
final class MirrorRoom {
    private static final int MIRROR_REACH = 56;
    private static final int TILE = 16;
    static final int RANGE = 56;
    private static final int VERT_RANGE = 24;
    private static final long BUILD_BUDGET_NS = 2_000_000L;
    private static final ResourceLocation STILL = ResourceLocation.withDefaultNamespace("block/water_still");

    record Mirror(BlockPos pos, Direction facing, int planeCoord, float u, float v, Vec3 centre, Vec3 normal, Vec3 right,
            AABB box, MirrorDew dew) { }

    private static final class ChunkMirrors {
        int stamp = Integer.MIN_VALUE;
        List<Mirror> mirrors = List.of();
    }

    private ClientLevel level;
    private BlockPos origin;
    private int generation;
    private final Long2ObjectOpenHashMap<ChunkMirrors> chunks = new Long2ObjectOpenHashMap<>();
    private final List<Mirror> allMirrors = new ArrayList<>();
    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();
    private final List<Tile> visible = new ArrayList<>();
    private final List<Tile> pending = new ArrayList<>();
    private final boolean[] solid = new boolean[TILE * TILE * TILE];
    private final Matrix4f local = new Matrix4f();
    private VertexBuffer baths;
    private AABB bounds;
    private long nextLook;
    private List<Surface> surfaces = List.of();
    private boolean built;

    private record Surface(Overflow.Pool pool, int colour) { }

    List<Mirror> nearby(ClientLevel world, Vec3 eye) {
        int now = ClientBlocks.generation();
        if (world != level) {
            chunks.clear();
            allMirrors.clear();
            for (var tile : tiles.values()) {
                tile.close();
            }
            tiles.clear();
            surfaces = List.of();
            built = false;
        }
        boolean moved = world != level || !origin.closerToCenterThan(eye, 4);
        if (!moved && now == generation) {
            return allMirrors;
        }
        generation = now;
        if (moved) {
            level = world;
            origin = BlockPos.containing(eye);
            bounds = new AABB(origin).inflate(RANGE, VERT_RANGE, RANGE);
            var it = tiles.values().iterator();
            while (it.hasNext()) {
                var tile = it.next();
                if (!tile.near(origin)) {
                    tile.close();
                    it.remove();
                }
            }
            int minCx = (origin.getX() - MIRROR_REACH) >> 4;
            int maxCx = (origin.getX() + MIRROR_REACH) >> 4;
            int minCz = (origin.getZ() - MIRROR_REACH) >> 4;
            int maxCz = (origin.getZ() + MIRROR_REACH) >> 4;
            var cit = chunks.long2ObjectEntrySet().fastIterator();
            while (cit.hasNext()) {
                long key = cit.next().getLongKey();
                int cx = ChunkPos.getX(key);
                int cz = ChunkPos.getZ(key);
                if (cx < minCx - 1 || cx > maxCx + 1 || cz < minCz - 1 || cz > maxCz + 1) {
                    cit.remove();
                }
            }
            surfaces = List.of();
            built = false;
        }
        int x = origin.getX();
        int z = origin.getZ();
        int minCx = (x - MIRROR_REACH) >> 4;
        int maxCx = (x + MIRROR_REACH) >> 4;
        int minCz = (z - MIRROR_REACH) >> 4;
        int maxCz = (z + MIRROR_REACH) >> 4;
        var mirrorBlock = HSDecor.get("wash_mirror");
        allMirrors.clear();
        int reachSqr = MIRROR_REACH * MIRROR_REACH;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                var chunk = world.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                long key = ChunkPos.asLong(cx, cz);
                int cStamp = ClientBlocks.chunkStamp(key);
                var entry = chunks.get(key);
                if (entry == null || entry.stamp != cStamp) {
                    var previous = new Long2ObjectOpenHashMap<Mirror>();
                    if (entry != null) {
                        for (var old : entry.mirrors) {
                            previous.put(old.pos().asLong(), old);
                        }
                    } else {
                        entry = new ChunkMirrors();
                        chunks.put(key, entry);
                    }
                    var found = new ArrayList<Mirror>();
                    chunk.findBlocks(state -> state.is(mirrorBlock), (pos, state) -> {
                        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                        var kept = previous.get(pos.asLong());
                        if (kept != null && kept.facing() == facing) {
                            found.add(kept);
                            return;
                        }
                        BlockPos immutable = pos.immutable();
                        Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
                        Vec3 right = new Vec3(-normal.z, 0, normal.x);
                        Vec3 centre = Vec3.atCenterOf(immutable).add(0, .0625, 0).subtract(normal.scale(.4375));
                        int planeCoord = facing.getAxis() == Direction.Axis.Z ? immutable.getZ() : immutable.getX();
                        float u = (float) centre.dot(right);
                        float v = (float) centre.y;
                        found.add(new Mirror(immutable, facing, planeCoord, u, v, centre, normal, right,
                            new AABB(immutable), new MirrorDew(immutable, facing)));
                    });
                    entry.mirrors = found.isEmpty() ? List.of() : found;
                    entry.stamp = cStamp;
                }
                for (int i = 0; i < entry.mirrors.size(); i++) {
                    var m = entry.mirrors.get(i);
                    if (m.pos().distSqr(origin) <= reachSqr) {
                        allMirrors.add(m);
                    }
                }
            }
        }
        return allMirrors;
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
            for (var pool : Overflow.pools(level, null, origin.offset(-RANGE, 0, -RANGE), origin.offset(RANGE, 0, RANGE))) {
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

    void plumes(VertexConsumer out, Camera camera, FrustumIntersection clip, PoseStack pose, float partial, List<MirrorDew> dews) {
        for (var surface : surfaces) {
            var pool = surface.pool();
            if (pool.shape().columns().size() > 256 && !pool.bath().isRemoved()) {
                var pos = pool.bath().getBlockPos();
                var eye = camera.getPosition();
                pose.pushPose();
                pose.translate(pos.getX() - eye.x, pos.getY() - eye.y, pos.getZ() - eye.z);
                LakeSteam.draw(pool.bath(), pool.top(), partial, pose, camera, out, clip, dews);
                pose.popPose();
            }
        }
    }

    private static final class Tile {
        final BlockPos base;
        VertexBuffer blocks;
        VertexBuffer liquids;
        int generation;
        int stamp = Integer.MIN_VALUE;
        long nextBuild = Long.MIN_VALUE;
        double distSqr;

        Tile(int x, int y, int z) {
            base = new BlockPos(x, y, z);
        }

        boolean near(BlockPos pos) {
            return Math.abs(base.getX() - pos.getX()) <= RANGE + TILE && Math.abs(base.getZ() - pos.getZ()) <= RANGE + TILE
                && Math.abs(base.getY() - pos.getY()) <= VERT_RANGE + TILE;
        }

        void close() {
            if (blocks != null) {
                blocks.close();
                blocks = null;
            }
            if (liquids != null) {
                liquids.close();
                liquids = null;
            }
        }
    }

    // The far wall of a hall can be well outside the player's neighbourhood at an oblique angle.
    void draw(Matrix4f view, Matrix4f projection, FrustumIntersection clip, ShaderInstance shader, int[] buildBudget, long buildDeadline) {
        visible.clear();
        pending.clear();
        long now = level.getGameTime();
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        int minX = (ox - RANGE) & -TILE;
        int maxX = ox + RANGE;
        int minZ = (oz - RANGE) & -TILE;
        int maxZ = oz + RANGE;
        int minY = Math.max(level.getMinBuildHeight(), (oy - VERT_RANGE) & -TILE);
        int maxY = Math.min(level.getMaxBuildHeight() - 1, oy + VERT_RANGE);
        for (int x = minX; x <= maxX; x += TILE) {
            int cx = x >> 4;
            for (int z = minZ; z <= maxZ; z += TILE) {
                var chunk = level.getChunkSource().getChunkNow(cx, z >> 4);
                if (chunk == null) {
                    continue;
                }
                for (int y = minY; y <= maxY; y += TILE) {
                    if (!clip.testAab(x - ox - 1, y - oy - 1, z - oz - 1, x - ox + TILE + 1, y - oy + TILE + 1, z - oz + TILE + 1)) {
                        continue;
                    }
                    int sectionIdx = level.getSectionIndex(y);
                    var section = chunk.getSection(sectionIdx);
                    long key = BlockPos.asLong(x, y, z);
                    if (section.hasOnlyAir()) {
                        var empty = tiles.remove(key);
                        if (empty != null) {
                            empty.close();
                        }
                        continue;
                    }
                    var tile = tiles.get(key);
                    if (tile == null) {
                        tile = new Tile(x, y, z);
                        tiles.put(key, tile);
                    }
                    if (tile.generation != generation && now >= tile.nextBuild) {
                        int changed = ClientBlocks.areaStamp(x - 1, y - 1, z - 1, x + TILE, y + TILE, z + TILE);
                        if (tile.stamp != changed) {
                            double dx = x + 8 - ox;
                            double dy = y + 8 - oy;
                            double dz = z + 8 - oz;
                            tile.distSqr = dx * dx + dy * dy + dz * dz;
                            pending.add(tile);
                        } else {
                            tile.generation = generation;
                        }
                    }
                    if (tile.blocks != null || tile.liquids != null) {
                        visible.add(tile);
                    }
                }
            }
        }
        if (!pending.isEmpty() && buildBudget[0] > 0) {
            if (pending.size() > 1) {
                pending.sort(Comparator.comparingDouble(t -> t.distSqr));
            }
            for (int i = 0; i < pending.size() && buildBudget[0] > 0; i++) {
                if (i > 0 && System.nanoTime() >= buildDeadline) {
                    break;
                }
                var tile = pending.get(i);
                var pos = tile.base;
                int changed = ClientBlocks.areaStamp(pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1,
                    pos.getX() + TILE, pos.getY() + TILE, pos.getZ() + TILE);
                boolean hadMesh = tile.blocks != null || tile.liquids != null;
                build(tile);
                tile.stamp = changed;
                tile.nextBuild = now + 4;
                tile.generation = generation;
                buildBudget[0]--;
                if (!hadMesh && (tile.blocks != null || tile.liquids != null)) {
                    visible.add(tile);
                }
            }
        }
        draw(view, projection, RenderType.cutout(), shader);
    }

    static long buildDeadline() {
        return System.nanoTime() + BUILD_BUDGET_NS;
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
            int ox = origin.getX();
            int oy = origin.getY();
            int oz = origin.getZ();
            for (int i = 0; i < visible.size(); i++) {
                var tile = visible.get(i);
                var mesh = shader == null ? tile.liquids : tile.blocks;
                if (mesh != null) {
                    var pos = tile.base;
                    view.translate(pos.getX() - ox, pos.getY() - oy, pos.getZ() - oz, local);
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
        if (chunk == null || level.isOutsideBuildHeight(base)) {
            tile.close();
            return;
        }
        var section = chunk.getSection(level.getSectionIndex(base.getY()));
        if (section.hasOnlyAir()) {
            tile.close();
            return;
        }
        int bx = base.getX();
        int by = base.getY();
        int bz = base.getZ();
        int minBuildY = level.getMinBuildHeight();
        int maxBuildY = level.getMaxBuildHeight();
        int secIdx = level.getSectionIndex(by);
        var secW = neighborSection(bx - TILE, by, bz);
        var secE = neighborSection(bx + TILE, by, bz);
        var secN = neighborSection(bx, by, bz - TILE);
        var secS = neighborSection(bx, by, bz + TILE);
        var secD = by - TILE >= minBuildY ? chunk.getSection(secIdx - 1) : null;
        var secU = by + TILE < maxBuildY ? chunk.getSection(secIdx + 1) : null;
        var pos = new BlockPos.MutableBlockPos();
        for (int ly = 0; ly < TILE; ly++) {
            int wy = by + ly;
            for (int lz = 0; lz < TILE; lz++) {
                int wz = bz + lz;
                int row = (ly << 8) | (lz << 4);
                for (int lx = 0; lx < TILE; lx++) {
                    var state = section.getBlockState(lx, ly, lz);
                    solid[row | lx] = !state.isAir() && state.canOcclude() && state.isSolidRender(level, pos.set(bx + lx, wy, wz));
                }
            }
        }
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var pose = new PoseStack();
        var random = RandomSource.create();
        ModelBlockRenderer.enableCaching();
        try (var vertices = new ByteBufferBuilder(131072); var fluid = new ByteBufferBuilder(32768)) {
            var out = new BufferBuilder(vertices, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var wet = new BufferBuilder(fluid, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var lamp = new VertexConsumerWrapper(out) {
                @Override
                public VertexConsumer setUv2(int block, int sky) {
                    return parent.setUv2(block + 256, sky);
                }
            };
            var neighbour = new BlockPos.MutableBlockPos();
            boolean hasFluid = false;
            for (int ly = 0; ly < TILE; ly++) {
                int wy = by + ly;
                for (int lz = 0; lz < TILE; lz++) {
                    int wz = bz + lz;
                    int row = (ly << 8) | (lz << 4);
                    for (int lx = 0; lx < TILE; lx++) {
                        var state = section.getBlockState(lx, ly, lz);
                        if (state.isAir()) {
                            continue;
                        }
                        int wx = bx + lx;
                        pos.set(wx, wy, wz);
                        var fluidState = state.getFluidState();
                        if (!fluidState.isEmpty()) {
                            // TILE == 16 aligns with the chunk section, so renderLiquid vertices are already tile-local.
                            renderer.renderLiquid(pos, level, wet, state, fluidState);
                            hasFluid = true;
                        }
                        int idx = row | lx;
                        if (state.getRenderShape() != RenderShape.MODEL || solid[idx]
                                && enclosed(lx, ly, lz, idx, wx, wy, wz, minBuildY, secW, secE, secD, secU, secN, secS, neighbour)) {
                            continue;
                        }
                        var data = level.getModelDataManager().getAt(pos);
                        data = renderer.getBlockModel(state).getModelData(level, pos, state, data);
                        pose.pushPose();
                        pose.translate(lx, ly, lz);
                        var target = state.getLightEmission(level, pos) > 0 ? lamp : out;
                        renderer.renderBatched(state, pos, level, pose, target, true, random, data, null);
                        pose.popPose();
                    }
                }
            }
            tile.blocks = upload(tile.blocks, out);
            if (hasFluid) {
                tile.liquids = upload(tile.liquids, wet);
            } else if (tile.liquids != null) {
                tile.liquids.close();
                tile.liquids = null;
            }
        } finally {
            ModelBlockRenderer.clearCache();
        }
    }

    private LevelChunkSection neighborSection(int x, int y, int z) {
        if (level.isOutsideBuildHeight(y)) {
            return null;
        }
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) {
            return null;
        }
        var section = chunk.getSection(level.getSectionIndex(y));
        return section.hasOnlyAir() ? null : section;
    }

    private boolean isSolidAt(LevelChunkSection section, int lx, int ly, int lz, int wx, int wy, int wz, BlockPos.MutableBlockPos neighbour) {
        if (section == null) {
            return false;
        }
        var state = section.getBlockState(lx, ly, lz);
        return !state.isAir() && state.canOcclude() && state.isSolidRender(level, neighbour.set(wx, wy, wz));
    }

    private boolean enclosed(int lx, int ly, int lz, int idx, int wx, int wy, int wz, int minBuildY,
            LevelChunkSection secW, LevelChunkSection secE, LevelChunkSection secD, LevelChunkSection secU,
            LevelChunkSection secN, LevelChunkSection secS, BlockPos.MutableBlockPos neighbour) {
        if (lx > 0 ? !solid[idx - 1] : !isSolidAt(secW, TILE - 1, ly, lz, wx - 1, wy, wz, neighbour)) {
            return false;
        }
        if (lx < TILE - 1 ? !solid[idx + 1] : !isSolidAt(secE, 0, ly, lz, wx + 1, wy, wz, neighbour)) {
            return false;
        }
        if (ly > 0 ? !solid[idx - 256] : wy > minBuildY && !isSolidAt(secD, lx, TILE - 1, lz, wx, wy - 1, wz, neighbour)) {
            return false;
        }
        if (ly < TILE - 1 ? !solid[idx + 256] : !isSolidAt(secU, lx, 0, lz, wx, wy + 1, wz, neighbour)) {
            return false;
        }
        if (lz > 0 ? !solid[idx - 16] : !isSolidAt(secN, lx, ly, TILE - 1, wx, wy, wz - 1, neighbour)) {
            return false;
        }
        return lz < TILE - 1 ? solid[idx + 16] : isSolidAt(secS, lx, ly, 0, wx, wy, wz + 1, neighbour);
    }

    /** True only when full opaque blocks hide the whole mirror face from the eye. Glass, curtains and stairs pass. */
    static boolean occluded(ClientLevel level, Vec3 eye, Mirror mirror) {
        Vec3 centre = mirror.centre();
        if (eye.distanceToSqr(centre) <= 36) {
            return false;
        }
        Vec3 front = centre.add(mirror.normal().scale(.05));
        if (clearLine(level, eye, front)) {
            return false;
        }
        Vec3 dx = mirror.right().scale(WashMirrors.WIDTH * .85);
        double dy = WashMirrors.HEIGHT * .85;
        return !clearLine(level, eye, front.add(-dx.x, -dy, -dx.z))
            && !clearLine(level, eye, front.add(dx.x, -dy, dx.z))
            && !clearLine(level, eye, front.add(-dx.x, dy, -dx.z))
            && !clearLine(level, eye, front.add(dx.x, dy, dx.z));
    }

    private static boolean clearLine(ClientLevel level, Vec3 from, Vec3 to) {
        int x = Mth.floor(from.x);
        int y = Mth.floor(from.y);
        int z = Mth.floor(from.z);
        int tx = Mth.floor(to.x);
        int ty = Mth.floor(to.y);
        int tz = Mth.floor(to.z);
        if (x == tx && y == ty && z == tz) {
            return true;
        }
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
        int stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0;
        int stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);
        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : ((stepX > 0 ? x + 1 - from.x : from.x - x) * tDeltaX);
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY : ((stepY > 0 ? y + 1 - from.y : from.y - y) * tDeltaY);
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : ((stepZ > 0 ? z + 1 - from.z : from.z - z) * tDeltaZ);
        var cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 96; i++) {
            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    x += stepX;
                    tMaxX += tDeltaX;
                } else {
                    z += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else if (tMaxY < tMaxZ) {
                y += stepY;
                tMaxY += tDeltaY;
            } else {
                z += stepZ;
                tMaxZ += tDeltaZ;
            }
            if (x == tx && y == ty && z == tz) {
                return true;
            }
            cursor.set(x, y, z);
            if (level.getBlockState(cursor).isSolidRender(level, cursor)) {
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
                    if (Math.abs(x) > RANGE || Math.abs(z) > RANGE || pool.top() <= pool.shape().bottomY(column) || pool.bath().covered(column)) {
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
        chunks.clear();
        allMirrors.clear();
        visible.clear();
        pending.clear();
        if (baths != null) {
            baths.close();
            baths = null;
        }
    }
}
