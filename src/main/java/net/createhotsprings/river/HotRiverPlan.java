package net.createhotsprings.river;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.function.IntBinaryOperator;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.createhotsprings.bath.BathWater;
import net.createhotsprings.spring.SpringData;
import net.createhotsprings.spring.SpringRegion;
import net.createhotsprings.worldgen.AlpinePool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;

/**
 * The hot rivers of one square of the world, worked out from the seed and the undecorated terrain alone. A river leaves a lake or a mountain
 * spring, follows the slope down to the sea, a river, another hot river or a hollow, falls where the ground drops and cools as it goes.
 * Nothing here reads or writes a block: every chunk later builds its own columns of the same plan.
 */
public final class HotRiverPlan {
    /** Of the eight points round the end of a river in the sea, so many lie in water too. */
    private static final int WATER_AROUND = 2;
    /** Distance between the points a route is searched on. */
    private static final int STEP = 8;
    /** No route comes closer to the edge of the square, so that its banks stay inside. */
    private static final int MARGIN = 20;
    /** How far the shaped banks reach beyond the water. */
    private static final int BANK = 8;
    /** Rock is laid at most this far under a bed that crosses a cave or a ravine. */
    static final int MAX_FOOTING = 8;
    private static final double COMFORTABLE_KELVIN = 313.15;
    /** Warm ground water keeps the lower course from cooling all the way to the air (33 °C). */
    private static final double LEAST_KELVIN = 306.15;
    /** A level reach is split after this many blocks, so that its temperature falls by steps too small to feel. */
    private static final int LONGEST_REACH = 12;
    /** A block of fall cools the water as much as this many blocks of course. */
    private static final double FALL_COOLING = 3;
    public static final int LAKE_FLOW = 30;
    /** So many points of a course below a fall belong to the pool that it scours. */
    private static final int PLUNGE = 6;
    /** Width of the rim round the water. */
    private static final double LIP = 1.45;
    /** A town spreads this far from its middle. */
    private static final int TOWN_REACH = 104;
    /** No hollow is filled so close to the middle of a town. */
    private static final int TOWN_MIDDLE = 72;
    /** The most the ground may rise and fall under a town by a river. */
    public static final int TOWN_RELIEF = 110;
    /** Blocks round the water of a hollow that are looked after. */
    private static final int HOLLOW_RIM = 3;
    /** A river that runs on fills at most so many hollows. */
    private static final int MOST_PARTS = 4;
    /** The most a river that runs on may cut into rising ground. */
    private static final int MOST_CUT = 7;
    private static final int DEEPEST_CUT = 28;
    /** The radius of a lake that shut-in water washes out, and how high the ground it takes away may stand over it. */
    private static final int WIDEST = 17;
    private static final int WASHED = 9;
    /** The search learns of the waters of the next square this far before its edge. */
    private static final int NEIGHBOURHOOD = 32;
    /** Ground this much higher than the water behind it makes a hollow worth filling. */
    private static final int LEAST_RIM = 3;
    /** Nodes of the coarse look at the ground a town would cover. */
    private static final int TOWN_STEP = 32;

    /**
     * Where a river rises: a lake that overflows, or a spring that fills a basin of its own. The water of a {@code bound} one may only end
     * where the square's rivers are meant to. A {@code continued} one is the end of another river, from which the water runs on.
     */
    public record Head(BlockPos centre, Optional<AlpinePool.Site> lake, SpringData water, double kelvin, int flow, SpringRegion region,
        boolean bound, boolean continued) {
        public Head(BlockPos centre, Optional<AlpinePool.Site> lake, SpringData water, double kelvin, int flow, SpringRegion region, boolean bound) {
            this(centre, lake, water, kelvin, flow, region, bound, false);
        }

        public Head(BlockPos centre, Optional<AlpinePool.Site> lake, SpringData water, double kelvin, int flow, SpringRegion region) {
            this(centre, lake, water, kelvin, flow, region, false);
        }

        int level() {
            return centre.getY();
        }

        /** Whether a spring fills a basin of its own here. */
        public boolean spring() {
            return lake.isEmpty() && !continued;
        }
    }

    /** A stretch of a river with the same water. */
    public record Reach(double kelvin, int flow, SpringData water) { }

    public enum Kind { WATER, BANK, BASIN, VENT }

    /**
     * One column. {@code floor} is the highest solid block of a water column and the least height of a bank; {@code cut} is the greatest
     * height of a bank; {@code surface} is the highest block of the pool or reach; {@code top} is the highest block of the water falling
     * into it; rock reaches down to {@code foot}. A {@code hollow} one lies in a hollow that the river has filled.
     */
    public record Column(int x, int z, Kind kind, int floor, int cut, int surface, int top, int foot, int direction, int amount, int reach,
        double edge, SpringRegion region, boolean beside, int feeds, boolean hollow) {
        public boolean falls() {
            return top > surface;
        }

        /** Whether the column is part of the rim that holds the water. */
        public boolean lip() {
            return kind == Kind.BANK && (edge <= LIP || beside);
        }
    }

    /**
     * What became of a head: its course, for tests and for the search of a river. {@code sea} tells that it ends in open water: the sea, a river
     * or a lake; {@code hollow} that it ends in a hollow it has filled.
     */
    public record River(Head head, List<BlockPos> course, List<Integer> reaches, int joins, int joinsAt, boolean sea, boolean hollow) {
        public int highestFall() {
            int highest = 0;
            for (int i = 1; i < course.size(); i++) {
                highest = Math.max(highest, course.get(i - 1).getY() - course.get(i).getY());
            }
            return highest;
        }
    }

    private final int minX;
    private final int minZ;
    private final int size;
    private final long seed;
    private final int seaLevel;
    /** Asked while the plan is worked out, and let go with all it has kept once that is done. */
    private IntBinaryOperator terrain;
    private java.util.function.ToDoubleBiFunction<Integer, Integer> air;
    private Places closed = (x, z) -> false;
    private Places goal = (x, z) -> true;
    private Places wet = (x, z) -> true;
    private final Map<Long, Boolean> waters = new HashMap<>();
    private final Long2IntOpenHashMap heights = new Long2IntOpenHashMap();
    private final List<AlpinePool.Site> lakes = new ArrayList<>();
    private final List<Course> courses = new ArrayList<>();
    private final List<Reach> reaches = new ArrayList<>();
    private final Map<Long, List<Column>> chunks = new HashMap<>();
    private final Map<Long, BlockPos> basins = new HashMap<>();
    private List<River> rivers = List.of();
    private BlockPos town;
    private Surroundings surroundings;
    private final java.util.Set<Long> entered = new java.util.HashSet<>();
    private final java.util.Set<HotRiverPlan> known = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private int squareSize;
    /** The course whose hollows are being filled. */
    private Course filling;
    /** Whether that is done by washing out the ground, where only {@link #higher} water of the same river is kept clear of. */
    private boolean washing;
    /** Places the route of a continued river came past that lie lower than all round them. */
    private final List<Integer> bottoms = new ArrayList<>();

    /** Tells some columns from the others. */
    public interface Places {
        boolean test(int x, int z);
    }

    /** A river while it is worked out. */
    private static final class Course {
        Head head;
        double[] xs;
        double[] zs;
        int[] levels;
        double[] radii;
        int[] deepened;
        int[] reach;
        double[] kelvin;
        int joins = -1;
        int joinsAt;
        /** The course it joins. */
        Course main;
        /** The lake it runs into, if it does. */
        AlpinePool.Site into;
        boolean sea;
        int flow;
        double endKelvin;
        SpringData endWater;
        int endFlow;
        /** The hollows it fills on its way, from the first to the last. */
        List<HollowLake> hollows = new ArrayList<>();
        /** For every point the hollow it lies in, counted from one. */
        int[] held;
        /** Whether it was laid out by another plan, and only stands here to be joined or kept clear of. */
        boolean foreign;
        /** The course from whose end it runs on, or null. */
        Course source;

        int length() {
            return xs.length;
        }

        private double[] bounds;

        /** West, north, east and south of its middle line. */
        private double[] bounds() {
            if (bounds == null) {
                bounds = new double[] { Arrays.stream(xs).min().orElse(0), Arrays.stream(zs).min().orElse(0), Arrays.stream(xs).max().orElse(0),
                    Arrays.stream(zs).max().orElse(0) };
            }
            return bounds;
        }

        Course copy() {
            var copy = new Course();
            copy.head = head;
            copy.xs = xs;
            copy.zs = zs;
            copy.levels = levels;
            copy.radii = radii;
            copy.deepened = deepened;
            copy.reach = reach;
            copy.kelvin = kelvin;
            copy.joins = joins;
            copy.joinsAt = joinsAt;
            copy.into = into;
            copy.sea = sea;
            copy.flow = flow;
            copy.endKelvin = endKelvin;
            copy.endWater = endWater;
            copy.endFlow = endFlow;
            copy.hollows = hollows;
            copy.held = held;
            return copy;
        }

        /** Whether the water sinks away at its end instead of running into other water. */
        boolean loose() {
            return joins < 0 && !sea;
        }

        HollowLake end() {
            return held[length() - 1] > 0 ? hollows.get(held[length() - 1] - 1) : null;
        }
    }

    /** The waters of the squares round one, which a river that leaves its square runs into or round. */
    public interface Surroundings {
        /** The plans whose rivers may run in a square, counted in squares. Those that the river does not know of must know of the river. */
        List<HotRiverPlan> rivers(int squareX, int squareZ);

        List<AlpinePool.Site> lakes(int squareX, int squareZ);
    }

    private HotRiverPlan(long seed, int minX, int minZ, int size, IntBinaryOperator terrain, int seaLevel,
        java.util.function.ToDoubleBiFunction<Integer, Integer> air) {
        this.seed = seed;
        this.minX = minX;
        this.minZ = minZ;
        this.size = size;
        this.terrain = terrain;
        this.seaLevel = seaLevel;
        this.air = air;
        heights.defaultReturnValue(Integer.MIN_VALUE);
    }

    /**
     * Works out the rivers of a square. {@code terrain} gives the highest block of a column, {@code air} the temperature the water cools to.
     * Lakes in {@code lakes} are obstacles even when no river leaves them.
     */
    public static HotRiverPlan survey(long seed, int minX, int minZ, int size, IntBinaryOperator terrain, int seaLevel,
        java.util.function.ToDoubleBiFunction<Integer, Integer> air, List<AlpinePool.Site> lakes, List<Head> heads) {
        return survey(seed, minX, minZ, size, terrain, seaLevel, air, lakes, heads, (x, z) -> false, (x, z) -> true);
    }

    /** The same with ground no route may enter, and the ground where the water of bound heads has to end. */
    public static HotRiverPlan survey(long seed, int minX, int minZ, int size, IntBinaryOperator terrain, int seaLevel,
        java.util.function.ToDoubleBiFunction<Integer, Integer> air, List<AlpinePool.Site> lakes, List<Head> heads, Places closed, Places goal) {
        return survey(seed, minX, minZ, size, terrain, seaLevel, air, lakes, heads, closed, goal, (x, z) -> true);
    }

    /** The same where ground below the sea may be the dry mouth of a cave: {@code wet} tells whether water stands there. */
    public static HotRiverPlan survey(long seed, int minX, int minZ, int size, IntBinaryOperator terrain, int seaLevel,
        java.util.function.ToDoubleBiFunction<Integer, Integer> air, List<AlpinePool.Site> lakes, List<Head> heads, Places closed, Places goal, Places wet) {
        var plan = new HotRiverPlan(seed, minX, minZ, size, terrain, seaLevel, air);
        plan.closed = closed;
        plan.goal = goal;
        plan.wet = wet;
        plan.lakes.addAll(lakes);
        boolean settled = false;
        for (var head : heads) {
            // Springs further down may run into the river of a lake, so its falls through the town are settled before them.
            if (!settled && head.spring()) {
                plan.settle();
                settled = true;
            }
            plan.route(head);
        }
        if (!settled) {
            plan.settle();
        }
        plan.cool();
        plan.lay();
        plan.finish();
        return plan;
    }

    /** Only the courses the water would take, to try out places for a lake. */
    static List<River> courses(long seed, int minX, int minZ, int size, IntBinaryOperator terrain, int seaLevel, List<AlpinePool.Site> lakes,
        List<Head> heads, Places closed, Places goal) {
        var plan = new HotRiverPlan(seed, minX, minZ, size, terrain, seaLevel, (x, z) -> LEAST_KELVIN);
        plan.closed = closed;
        plan.goal = goal;
        plan.lakes.addAll(lakes);
        for (var head : heads) {
            plan.route(head);
        }
        plan.finish();
        return plan.rivers;
    }

    /** A hollow that a river has filled: a place in the middle of its course through it, at the height of the surface. */
    public record Hollow(BlockPos place, int water, int depth) { }

    public List<Hollow> hollows() {
        var list = new ArrayList<Hollow>();
        for (var course : courses) {
            for (int i = 0; i < course.hollows.size(); i++) {
                var lake = course.hollows.get(i);
                int at = middle(course, i + 1);
                list.add(new Hollow(new BlockPos(Mth.floor(course.xs[at]), lake.level(), Mth.floor(course.zs[at])), lake.bed().size(),
                    lake.level() - lake.bed().values().intStream().min().orElse(lake.level())));
            }
        }
        return list;
    }

    /** Whether a river ends here in nothing but a pool. */
    public boolean loose() {
        return courses.stream().anyMatch(Course::loose);
    }

    /**
     * The rivers that run on where those of a square end for want of a place to run to: over its edge and up to {@code reach} blocks beyond, down
     * to the sea, another river or a lake, or into a hollow that they fill, and out of it again where its rim is low enough.
     */
    public static Optional<HotRiverPlan> onward(HotRiverPlan base, int reach, IntBinaryOperator terrain,
        java.util.function.ToDoubleBiFunction<Integer, Integer> air, Surroundings surroundings, Places closed, Places wet) {
        if (!base.loose()) {
            return Optional.empty();
        }
        var plan = new HotRiverPlan(base.seed, base.minX - reach, base.minZ - reach, base.size + 2 * reach, terrain, base.seaLevel, air);
        plan.closed = closed;
        plan.wet = wet;
        plan.surroundings = surroundings;
        plan.squareSize = base.size;
        plan.enter(base.minX + base.size / 2, base.minZ + base.size / 2);
        var open = new java.util.ArrayDeque<Course>();
        plan.courses.stream().filter(course -> course.loose() && base.courses.contains(course.source)).forEach(open::add);
        for (int round = 0; round < MOST_PARTS * base.courses.size() && !open.isEmpty(); round++) {
            var last = open.poll();
            var end = new BlockPos(Mth.floor(last.xs[last.length() - 1]), last.levels[last.length() - 1], Mth.floor(last.zs[last.length() - 1]));
            int before = plan.courses.size();
            var head = new Head(end, Optional.empty(), last.endWater, last.endKelvin, last.endFlow, last.head.region(), false, true);
            plan.route(head, last, MOST_CUT);
            if (plan.courses.size() == before && last.end() == null) {
                // Shut in where the ground holds no lake either, it has worn a gorge.
                plan.route(head, last, DEEPEST_CUT);
                if (plan.courses.size() == before) {
                    plan.widen(head, last);
                }
            }
            if (plan.courses.size() > before) {
                var next = plan.courses.getLast();
                // What the next part starts with has to be known before it starts.
                plan.cool(next);
                if (next.loose()) {
                    open.add(next);
                }
            }
        }
        plan.courses.removeIf(course -> course.foreign);
        if (plan.courses.isEmpty()) {
            return Optional.empty();
        }
        plan.reaches.clear();
        plan.renumber();
        plan.cool();
        plan.finish();
        return Optional.of(plan);
    }

    /** The rivers of a square together with those that come in from round it, laid out in one piece. The order of the plans is the same for every square. */
    public static HotRiverPlan together(HotRiverPlan base, List<HotRiverPlan> plans) {
        var plan = new HotRiverPlan(base.seed, base.minX, base.minZ, base.size, null, base.seaLevel, null);
        plan.lakes.addAll(base.lakes);
        plan.town = base.town;
        plan.squareSize = base.size;
        boolean any = false;
        for (var part : plans) {
            int courses = plan.courses.size();
            int reaches = plan.reaches.size();
            if (part != base && part.courses.stream().noneMatch(plan::passes)) {
                continue;
            }
            any |= part != base;
            for (var course : part.courses) {
                var copy = course.copy();
                copy.joins = course.joins < 0 ? -1 : course.joins + courses;
                copy.reach = Arrays.stream(course.reach).map(reach -> reach + reaches).toArray();
                plan.courses.add(copy);
            }
            plan.reaches.addAll(part.reaches);
        }
        if (!any) {
            return base;
        }
        plan.lay();
        plan.finish();
        return plan;
    }

    /** Water that is shut in on all sides has washed out the floor of its valley: the river ends in a lake at the height it came down to. */
    private void widen(Head head, Course last) {
        int level = head.level();
        int x = head.centre().getX();
        int z = head.centre().getZ();
        HollowLake lake = null;
        // The river may have ended at the foot of a wall, with the floor to one side.
        for (int side = 0; side < 9; side++) {
            double angle = side * Math.PI / 4;
            int aside = side == 0 ? 0 : WIDEST * 2 / 3;
            var found = wash(last, x, level, z, x + (int) Math.round(aside * Math.cos(angle)), z + (int) Math.round(aside * Math.sin(angle)));
            if (found != null && (lake == null || found.bed().size() > lake.bed().size() * 5 / 4)) {
                lake = found;
            }
        }
        if (lake == null) {
            return;
        }
        var course = new Course();
        course.head = head;
        course.flow = head.flow();
        course.source = last;
        course.xs = new double[] { x + 0.5, x + 0.5 };
        course.zs = new double[] { z + 0.5, z + 0.5 };
        course.levels = new int[] { level, level };
        course.radii = new double[] { 1, 1 };
        course.deepened = new int[2];
        course.held = new int[] { 1, 1 };
        course.hollows.add(lake);
        courses.add(course);
    }

    /** The lake that water at a place washes out round a middle, as far as the ground allows it. */
    private HollowLake wash(Course last, int x, int level, int z, int middleX, int middleZ) {
        var beds = new Long2IntOpenHashMap();
        filling = last;
        washing = true;
        for (int atX = middleX - WIDEST; atX <= middleX + WIDEST; atX++) {
            for (int atZ = middleZ - WIDEST; atZ <= middleZ + WIDEST; atZ++) {
                double shore = WIDEST * (0.65 + 0.35 * wander(3 * atX, 3 * atZ)) - Math.hypot(atX - middleX, atZ - middleZ);
                boolean pool = Math.hypot(atX - x, atZ - z) < 3;
                if (shore <= 0 && !pool) {
                    continue;
                }
                int ground = ground(atX, atZ);
                if (!pool && (ground < level - 2 || ground > level + WASHED || higher(last, atX, atZ)) || keepsDry(atX, atZ)) {
                    continue;
                }
                beds.put(ChunkPos.asLong(atX, atZ), Math.min(ground, level - 1 - (int) Math.clamp(shore / 2.5, 0, 3)));
            }
        }
        filling = null;
        washing = false;
        return HollowLake.over(level, beds, x, z);
    }

    /** Whether a river comes by above the water it ends in, so close that a lake there would swallow it. */
    private boolean higher(Course last, int x, int z) {
        for (var part : courses) {
            if (!drains(part, last) || !within(part, x, z, 9)) {
                continue;
            }
            for (int i = 0; i < part.length(); i++) {
                if (part.levels[i] > last.levels[last.length() - 1] && Math.hypot(part.xs[i] - x, part.zs[i] - z) < part.radii[i] + 3) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether water or a bank of a course lies in the square. */
    private boolean passes(Course course) {
        for (int i = 0; i < course.length(); i++) {
            if (near(course.xs[i], course.zs[i], 16)) {
                return true;
            }
        }
        return course.hollows.stream().anyMatch(hollow -> hollow.maxX() >= minX - 4 && hollow.minX() < minX + size + 4 && hollow.maxZ() >= minZ - 4
            && hollow.minZ() < minZ + size + 4);
    }

    private boolean near(double x, double z, int around) {
        return x >= minX - around && z >= minZ - around && x < minX + size + around && z < minZ + size + around;
    }

    /** After courses of others were taken out: which course a tributary joins, or none where it joins one of those. */
    private void renumber() {
        for (var course : courses) {
            course.joins = course.main == null ? -1 : courses.indexOf(course.main);
            course.sea |= course.main != null && course.joins < 0;
        }
    }

    /** Learns of the waters round a place, square by square, as the search comes to them. */
    private void enter(int x, int z) {
        if (surroundings == null) {
            return;
        }
        for (int squareX = Math.floorDiv(x - NEIGHBOURHOOD, squareSize); squareX <= Math.floorDiv(x + NEIGHBOURHOOD, squareSize); squareX++) {
            for (int squareZ = Math.floorDiv(z - NEIGHBOURHOOD, squareSize); squareZ <= Math.floorDiv(z + NEIGHBOURHOOD, squareSize); squareZ++) {
                if (!entered.add(ChunkPos.asLong(squareX, squareZ))) {
                    continue;
                }
                lakes.addAll(surroundings.lakes(squareX, squareZ));
                for (var plan : surroundings.rivers(squareX, squareZ)) {
                    if (!known.add(plan)) {
                        continue;
                    }
                    int first = courses.size();
                    for (var course : plan.courses) {
                        var copy = course.copy();
                        copy.joins = course.joins < 0 ? -1 : course.joins + first;
                        copy.foreign = true;
                        copy.source = course;
                        courses.add(copy);
                    }
                }
            }
        }
    }

    public List<Column> columns(ChunkPos chunk) {
        return chunks.getOrDefault(chunk.toLong(), List.of());
    }

    public List<Reach> reaches() {
        return reaches;
    }

    public List<River> rivers() {
        return rivers;
    }

    /** The middle of the chunk where a hot spring town would stand by the river of a lake, where the ground has room for one. */
    public Optional<BlockPos> town() {
        return Optional.ofNullable(town);
    }

    /** The vent of the river that rises in this chunk, when a spring and not a lake feeds it. */
    public Optional<BlockPos> basin(ChunkPos chunk) {
        return Optional.ofNullable(basins.get(chunk.toLong()));
    }

    // ---- the ground ----

    /** The ground a river meets: the terrain, or the shore a lake builds round itself. */
    private int ground(int x, int z) {
        long key = ChunkPos.asLong(x, z);
        int height = heights.get(key);
        if (height != Integer.MIN_VALUE) {
            return height;
        }
        enter(x, z);
        height = terrain.applyAsInt(x, z);
        for (var lake : lakes) {
            double distance = lake.distance(x, z);
            if (distance < 12) {
                double blend = Math.clamp((distance - 2) / 10, 0, 1);
                blend = blend * blend * (3 - 2 * blend);
                height = (int) Math.round(lake.centre().getY() + (height - lake.centre().getY()) * blend);
            }
        }
        heights.put(key, height);
        return height;
    }

    private int nodes() {
        return (size - 2 * MARGIN) / STEP + 1;
    }

    private int nodeX(int node) {
        return minX + MARGIN + node % nodes() * STEP;
    }

    private int nodeZ(int node) {
        return minZ + MARGIN + node / nodes() * STEP;
    }

    private int nodeGround(int node) {
        return ground(nodeX(node), nodeZ(node));
    }

    /** 0 to 1, smooth over about three nodes, so that a route wanders where the ground does not decide. */
    private double wander(int x, int z) {
        double scale = 26;
        int cx = Mth.floor(x / scale);
        int cz = Mth.floor(z / scale);
        double fx = Mth.smoothstep(x / scale - cx);
        double fz = Mth.smoothstep(z / scale - cz);
        return Mth.lerp2(fx, fz, roll(cx, cz), roll(cx + 1, cz), roll(cx, cz + 1), roll(cx + 1, cz + 1));
    }

    private double roll(int x, int z) {
        long mixed = (seed ^ ChunkPos.asLong(x, z) * 0x9E3779B97F4A7C15L) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
        return (mixed >>> 40) / (double) (1 << 24);
    }

    // ---- the route ----

    /** {@code turn} decides which place is looked at next: the one with the least cost, or for a river that runs on, rather the lower one. */
    private record Visit(int node, double cost, double turn) { }

    private void route(Head head) {
        route(head, null, 0);
    }

    /** {@code source} is the course at whose end a continued river begins, {@code cut} how far that may cut into rising ground. */
    private void route(Head head, Course source, int cut) {
        int nodes = nodes();
        double[] cost = new double[nodes * nodes];
        double[] walked = new double[nodes * nodes];
        // The lowest ground on the way so far. Water that has been lower than a lake cannot run into it any more.
        int[] sunk = new int[nodes * nodes];
        int[] from = new int[nodes * nodes];
        boolean[] done = new boolean[nodes * nodes];
        Arrays.fill(cost, Double.POSITIVE_INFINITY);
        var queue = new PriorityQueue<Visit>(java.util.Comparator.comparingDouble(Visit::turn).thenComparingInt(Visit::node));
        var lake = head.lake().orElse(null);
        for (int node = 0; node < nodes * nodes; node++) {
            int x = nodeX(node);
            int z = nodeZ(node);
            double distance = lake != null ? lake.distance(x, z)
                : Math.hypot(x - head.centre().getX(), z - head.centre().getZ()) - 3;
            if (source != null && source.end() != null) {
                int[] shore = source.end().water(x, z) ? null : source.end().nearest(x, z, 11);
                distance = shore == null ? Double.POSITIVE_INFINITY : Math.hypot(x - shore[0], z - shore[1]);
            } else if (source != null) {
                distance -= 3;
            }
            if (distance > 11 || source != null && (ground(x, z) > head.level() + cut || blocked(x, z, ground(x, z), source))) {
                continue;
            }
            if (distance < 1.5 || lake != null && lake.vent().distSqr(new BlockPos(x, head.level(), z)) < 18 * 18) {
                continue;
            }
            from[node] = -1;
            sunk[node] = Math.min(head.level(), ground(x, z));
            cost[node] = distance + climb(head.level(), ground(x, z), head.level());
            queue.add(new Visit(node, cost[node], cost[node] + ahead(source, ground(x, z))));
        }
        double budget = lake != null || source != null ? 1500 : 650;
        bottoms.clear();
        int lowest = -1;
        double lowestScore = Double.POSITIVE_INFINITY;
        int end = -1;
        int joins = -1;
        AlpinePool.Site into = null;
        while (!queue.isEmpty()) {
            var visit = queue.poll();
            int node = visit.node();
            if (done[node]) {
                continue;
            }
            if (visit.cost() > budget) {
                if (source != null) {
                    continue;
                }
                break;
            }
            done[node] = true;
            int x = nodeX(node);
            int z = nodeZ(node);
            int height = ground(x, z);
            if (height < seaLevel) {
                if (head.bound() || !openWater(x, z)) {
                    continue;
                }
                end = node;
                break;
            }
            if (from[node] >= 0 && caveBeside(x, z)) {
                continue;
            }
            if (from[node] >= 0) {
                joins = joinable(x, z, height, sunk[node], source);
                if (joins >= 0) {
                    end = node;
                    break;
                }
                if (courses.stream().anyMatch(course -> inHollow(course, x, z) > 0)) {
                    // The shore of water that stands higher.
                    continue;
                }
                into = receiving(head, x, z, sunk[node]);
                if (into != null) {
                    end = node;
                    break;
                }
            }
            if (source != null && walked[node] >= 36 && bottom(x, z, height)) {
                bottoms.add(node);
            }
            double score = Math.max(height, seaLevel) * 9.0 + cost[node] * 0.35;
            if (score < lowestScore && walked[node] >= 36 && (!head.bound() || goal.test(x, z)) && clear(x, z)) {
                lowestScore = score;
                lowest = node;
            }
            int nx = node % nodes;
            int nz = node / nodes;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int tx = nx + dx;
                    int tz = nz + dz;
                    if (dx == 0 && dz == 0 || tx < 0 || tz < 0 || tx >= nodes || tz >= nodes) {
                        continue;
                    }
                    int next = tz * nodes + tx;
                    if (done[next] || blocked(nodeX(next), nodeZ(next), height, source)) {
                        continue;
                    }
                    double length = STEP * (dx != 0 && dz != 0 ? Mth.SQRT_OF_TWO : 1);
                    int target = nodeGround(next);
                    if (source != null && target > head.level() + cut) {
                        continue;
                    }
                    // A stream runs down a slope or along a valley, not along the side of a hill.
                    int left = Math.clamp(nx - dz, 0, nodes - 1) + Math.clamp(nz + dx, 0, nodes - 1) * nodes;
                    int right = Math.clamp(nx + dz, 0, nodes - 1) + Math.clamp(nz - dx, 0, nodes - 1) * nodes;
                    double across = Math.abs(nodeGround(left) - nodeGround(right)) / (2 * length);
                    double weight = length * (0.7 + 0.9 * wander(nodeX(next), nodeZ(next)) + 1.2 * Math.min(1.5, across))
                        + climb(height, target, head.level());
                    double total = visit.cost() + weight;
                    if (total < cost[next]) {
                        cost[next] = total;
                        walked[next] = walked[node] + length;
                        sunk[next] = Math.min(sunk[node], target);
                        from[next] = node;
                        queue.add(new Visit(next, total, total + ahead(source, target)));
                    }
                }
            }
        }
        boolean sea = end >= 0 && joins < 0;
        if (end < 0 && source != null) {
            end = hollow(head, cost);
            if (end < 0) {
                return;
            }
        }
        if (end < 0) {
            if (lowest < 0 || head.level() - nodeGround(lowest) < 6) {
                return;
            }
            end = lowest;
        }
        var path = new ArrayList<double[]>();
        for (int node = end; node >= 0; node = from[node]) {
            path.add(new double[] { nodeX(node), nodeZ(node) });
        }
        Collections.reverse(path);
        if (joins < 0 && source == null && path.size() < 4) {
            return;
        }
        var course = new Course();
        course.head = head;
        course.flow = head.flow();
        course.sea = sea;
        course.joins = joins;
        course.into = into;
        course.source = source;
        course.main = joins >= 0 ? courses.get(joins) : null;
        path.addFirst(source != null ? start(source, path.getFirst()) : outlet(head, path.getFirst()));
        if (joins >= 0) {
            var main = courses.get(joins);
            double[] last = path.getLast();
            int hollow = inHollow(main, (int) last[0], (int) last[1]);
            course.joinsAt = hollow > 0 ? middle(main, hollow) : nearest(main, last[0], last[1]);
            // Meet the larger stream a little further down, at an angle, as streams do.
            course.joinsAt = hollow > 0 ? course.joinsAt : Math.min(main.length() - 1, course.joinsAt + 3);
            path.add(new double[] { main.xs[course.joinsAt], main.zs[course.joinsAt] });
        }
        if (into != null) {
            path.add(inside(into, path.getLast()));
        }
        trace(course, path);
        levels(course);
        courses.add(course);
    }

    /** Whether the sea or a river lies at a place, and not just the flooded mouth of a cave. */
    private boolean openWater(int x, int z) {
        if (!water(x, z)) {
            return false;
        }
        int around = 0;
        for (int dx = -STEP; dx <= STEP; dx += STEP) {
            for (int dz = -STEP; dz <= STEP && around < WATER_AROUND; dz += STEP) {
                around += (dx != 0 || dz != 0) && ground(x + dx, z + dz) < seaLevel && water(x + dx, z + dz) ? 1 : 0;
            }
        }
        return around >= WATER_AROUND;
    }

    /** Whether the ground falls away into a dry cave so close by that the river would run into it. */
    private boolean caveBeside(int x, int z) {
        for (int dx = -STEP; dx <= STEP; dx += STEP) {
            for (int dz = -STEP; dz <= STEP; dz += STEP) {
                if (ground(x + dx, z + dz) < seaLevel && !water(x + dx, z + dz)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Asked only where the ground lies below the sea. */
    private boolean water(int x, int z) {
        return waters.computeIfAbsent(ChunkPos.asLong(x, z), key -> wet.test(x, z));
    }

    /** How much later a river that runs on looks at high ground: it follows the slope down before it tries the way round a hill. */
    private double ahead(Course source, int height) {
        return source == null ? 0 : 4.0 * Math.max(0, height - seaLevel);
    }

    /** Where a river that runs on leaves the water it comes from. */
    private static double[] start(Course source, double[] first) {
        int[] shore = source.end() == null ? null : source.end().nearest((int) first[0], (int) first[1], 11);
        if (shore == null) {
            return new double[] { source.xs[source.length() - 1], source.zs[source.length() - 1] };
        }
        return new double[] { shore[0] + 0.5, shore[1] + 0.5 };
    }

    private boolean bottom(int x, int z, int height) {
        for (int dx = -STEP; dx <= STEP; dx += STEP) {
            for (int dz = -STEP; dz <= STEP; dz += STEP) {
                if (ground(x + dx, z + dz) < height) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The best place on the way for the water to gather in, where it finds no way to other water, or -1. */
    private int hollow(Head head, double[] cost) {
        var order = new ArrayList<>(bottoms);
        order.sort(java.util.Comparator.comparingDouble((Integer node) -> nodeGround(node) * 3.0 + cost[node]).thenComparingInt(node -> node));
        for (int node : order.subList(0, Math.min(12, order.size()))) {
            if (clear(nodeX(node), nodeZ(node)) && fill(nodeX(node), nodeZ(node), head.level() - 1) != null) {
                return node;
            }
        }
        return -1;
    }

    private HollowLake fill(int x, int z, int highest) {
        return HollowLake.fill(x, z, highest, this::ground, this::keepsDry);
    }

    /** Ground that the water of a hollow may not reach. */
    private boolean keepsDry(int x, int z) {
        if (x < minX + BANK || z < minZ + BANK || x >= minX + size - BANK || z >= minZ + size - BANK || ground(x, z) < seaLevel || closed.test(x, z)
            || inTown(x, z)) {
            return true;
        }
        for (var lake : lakes) {
            if (lake.distance(x, z) < 14) {
                return true;
            }
        }
        for (var course : courses) {
            if (course.head.spring() && Math.hypot(course.head.centre().getX() - x, course.head.centre().getZ() - z) < 14
                || course != filling && !(washing && drains(course, filling)) && (inHollow(course, x, z) > 0 || within(course, x, z, 12))) {
                return true;
            }
        }
        return filling != null && Math.hypot(filling.head.centre().getX() - x, filling.head.centre().getZ() - z) < 14;
    }

    /** A river may end in a lake at the edge of its town, but does not flood the ground the town is meant for. */
    private boolean inTown(int x, int z) {
        for (var plan : known) {
            if (plan.town != null && Math.hypot(x - plan.town.getX(), z - plan.town.getZ()) < TOWN_MIDDLE) {
                return true;
            }
        }
        return town != null && Math.hypot(x - town.getX(), z - town.getZ()) < TOWN_MIDDLE;
    }

    private static boolean within(Course course, int x, int z, double reach) {
        if (x < course.bounds()[0] - reach || x > course.bounds()[2] + reach || z < course.bounds()[1] - reach || z > course.bounds()[3] + reach) {
            return false;
        }
        int at = nearest(course, x, z);
        return Math.hypot(course.xs[at] - x, course.zs[at] - z) < reach;
    }

    /** The hollow of a course whose water lies at a place or right beside it, counted from one, or 0. */
    private static int inHollow(Course course, int x, int z) {
        for (int i = 0; i < course.hollows.size(); i++) {
            if (course.hollows.get(i).nearest(x, z, 4) != null) {
                return i + 1;
            }
        }
        return 0;
    }

    private static int middle(Course course, int hollow) {
        int first = 0;
        while (course.held[first] != hollow) {
            first++;
        }
        int last = first;
        while (last + 1 < course.length() && course.held[last + 1] == hollow) {
            last++;
        }
        return (first + last) / 2;
    }

    /** Whether a warm pool at the end of a river would lie clear of every low lake. */
    private boolean clear(int x, int z) {
        for (var lake : lakes) {
            if (lake.kind().low() && lake.distance(x, z) < 18) {
                return false;
            }
        }
        return true;
    }

    /** The low lake whose shore this place lies on, when the water reaches it no lower than the lake. */
    private AlpinePool.Site receiving(Head head, int x, int z, int sunk) {
        for (var lake : lakes) {
            int level = lake.centre().getY();
            double distance = lake.kind().low() && !lake.equals(head.lake().orElse(null)) ? lake.distance(x, z) : Double.POSITIVE_INFINITY;
            if (distance >= 1.5 && distance < 11 && head.level() > level && sunk >= level - 1
                && lake.vent().distSqr(new BlockPos(x, level, z)) >= 14 * 14) {
                return lake;
            }
        }
        return null;
    }

    /** Cutting up through rising ground costs much more than the way round it, and more again above the level the water started from. */
    private static double climb(int from, int to, int origin) {
        return 5.0 * Math.max(0, to - from) + 6.0 * Math.max(0, to - origin);
    }

    /** The river whose bed this place lies on, when its water is no higher than this ground. */
    private int joinable(int x, int z, int height, int sunk, Course source) {
        for (int i = 0; i < courses.size(); i++) {
            var course = courses.get(i);
            // A river that runs on never comes back into the water it came from.
            int highest = source == null ? Integer.MAX_VALUE : source.levels[source.length() - 1] - 1;
            if (source != null && drains(course, source)) {
                continue;
            }
            int hollow = inHollow(course, x, z);
            if (hollow > 0) {
                int level = course.hollows.get(hollow - 1).level();
                if (level <= sunk + 1 && level <= highest) {
                    return i;
                }
                continue;
            }
            if (!within(course, x, z, 7.5)) {
                continue;
            }
            int at = nearest(course, x, z);
            if (at > 8 && course.levels[at] <= Math.min(height + 2, highest)) {
                return i;
            }
        }
        return -1;
    }

    /** Whether the water of a course ends up in another. */
    private boolean drains(Course course, Course into) {
        for (var at = course; at != null; at = at.joins < 0 ? null : courses.get(at.joins)) {
            // A river that runs on is one river in all its parts.
            for (var part = into; part != null; part = part.source) {
                if (at == part) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean blocked(int x, int z, int height, Course source) {
        if (closed.test(x, z)) {
            return true;
        }
        for (var lake : lakes) {
            if (lake.distance(x, z) < 1.5 || lake.kind().low() && Math.hypot(lake.vent().getX() - x, lake.vent().getZ() - z) < 14) {
                return true;
            }
        }
        for (var course : courses) {
            if (course.head.spring() && Math.hypot(course.head.centre().getX() - x, course.head.centre().getZ() - z) < 8) {
                return true;
            }
            boolean own = source != null && drains(course, source);
            if (own && inHollow(course, x, z) > 0) {
                return true;
            }
            if (!within(course, x, z, 7.5)) {
                continue;
            }
            int at = nearest(course, x, z);
            if (own ? course != source || at < course.length() - 16 : course.levels[at] > height + 2) {
                return true;
            }
        }
        return false;
    }

    private static int nearest(Course course, double x, double z) {
        int best = 0;
        double closest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < course.length(); i++) {
            double dx = course.xs[i] - x;
            double dz = course.zs[i] - z;
            if (dx * dx + dz * dz < closest) {
                closest = dx * dx + dz * dz;
                best = i;
            }
        }
        return best;
    }

    /** The first point of a course, just inside the water it leaves. */
    private static double[] outlet(Head head, double[] first) {
        double cx = head.centre().getX();
        double cz = head.centre().getZ();
        double length = Math.hypot(first[0] - cx, first[1] - cz);
        double dx = (first[0] - cx) / length;
        double dz = (first[1] - cz) / length;
        double at = 2.4;
        return head.lake().isPresent() ? inside(head.lake().get(), first) : new double[] { cx + dx * at, cz + dz * at };
    }

    /** The first water of a lake on the way from a place on the shore to its middle. */
    private static double[] inside(AlpinePool.Site lake, double[] shore) {
        double cx = lake.centre().getX();
        double cz = lake.centre().getZ();
        double length = Math.hypot(shore[0] - cx, shore[1] - cz);
        double dx = (shore[0] - cx) / length;
        double dz = (shore[1] - cz) / length;
        double at = length;
        while (at > 0 && lake.distance((int) Math.round(cx + dx * at), (int) Math.round(cz + dz * at)) > -1.5) {
            at -= 0.5;
        }
        return new double[] { cx + dx * at, cz + dz * at };
    }

    /** Rounds the corners of a route, swings it from side to side where the ground is gentle and samples it once per block. */
    private void trace(Course course, List<double[]> path) {
        var points = path;
        for (int round = 0; round < 3; round++) {
            var cut = new ArrayList<double[]>();
            cut.add(points.getFirst());
            for (int i = 0; i + 1 < points.size(); i++) {
                double[] a = points.get(i);
                double[] b = points.get(i + 1);
                if (i > 0) {
                    cut.add(new double[] { a[0] * 0.75 + b[0] * 0.25, a[1] * 0.75 + b[1] * 0.25 });
                }
                if (i + 2 < points.size()) {
                    cut.add(new double[] { a[0] * 0.25 + b[0] * 0.75, a[1] * 0.25 + b[1] * 0.75 });
                }
            }
            cut.add(points.getLast());
            points = cut;
        }
        points = sample(points);
        var random = RandomSource.create(seed ^ course.head.centre().asLong() ^ 0x3C79AC492BA7B653L);
        double phase = random.nextDouble() * Math.PI * 2;
        double second = random.nextDouble() * Math.PI * 2;
        int count = points.size();
        var swung = new ArrayList<double[]>();
        for (int i = 0; i < count; i++) {
            double[] p = points.get(i);
            double[] a = points.get(Math.max(0, i - 4));
            double[] b = points.get(Math.min(count - 1, i + 4));
            double tx = b[0] - a[0];
            double tz = b[1] - a[1];
            double length = Math.max(1e-6, Math.hypot(tx, tz));
            double[] above = points.get(Math.max(0, i - 12));
            double[] below = points.get(Math.min(count - 1, i + 12));
            double slope = Math.abs(groundAt(above) - groundAt(below)) / 24.0;
            double gentle = Math.clamp(1.25 - 2.2 * slope, 0.15, 1);
            double ends = Math.clamp(Math.min(i, count - 1 - i) / 14.0, 0, 1);
            double swing = (5.8 * Math.sin(phase + i * Math.PI * 2 / 47) + 2.2 * Math.sin(second + i * Math.PI * 2 / 19)) * gentle * ends;
            double[] aside = { clampX(p[0] - tz / length * swing), clampZ(p[1] + tx / length * swing) };
            // It does not swing into ground the route kept clear of.
            for (int part = 0; part < 3 && closed.test(Mth.floor(aside[0]), Mth.floor(aside[1])); part++) {
                aside = new double[] { (aside[0] + p[0]) / 2, (aside[1] + p[1]) / 2 };
            }
            swung.add(aside);
        }
        points = sample(swung);
        course.xs = points.stream().mapToDouble(p -> p[0]).toArray();
        course.zs = points.stream().mapToDouble(p -> p[1]).toArray();
    }

    private double clampX(double x) {
        return Math.clamp(x, minX + MARGIN - 4.0, minX + size - MARGIN + 4.0);
    }

    private double clampZ(double z) {
        return Math.clamp(z, minZ + MARGIN - 4.0, minZ + size - MARGIN + 4.0);
    }

    private int groundAt(double[] point) {
        return ground(Mth.floor(point[0]), Mth.floor(point[1]));
    }

    private static List<double[]> sample(List<double[]> points) {
        var result = new ArrayList<double[]>();
        result.add(points.getFirst());
        double carried = 0;
        for (int i = 0; i + 1 < points.size(); i++) {
            double[] a = points.get(i);
            double[] b = points.get(i + 1);
            double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
            double at = 1 - carried;
            while (at <= length) {
                double t = at / length;
                result.add(new double[] { Mth.lerp(t, a[0], b[0]), Mth.lerp(t, a[1], b[1]) });
                at += 1;
            }
            carried = length - (at - 1);
        }
        return result;
    }

    // ---- the town by the river ----

    /** Choose the place where the river of a lake falls furthest past ground that is even enough for a town, and gather its falls there. */
    private void settle() {
        double best = 0;
        Course chosen = null;
        for (var course : courses) {
            // A town by a river belongs to a lake high above it.
            if (course.head.lake().orElseThrow().kind().low()) {
                continue;
            }
            for (int i = 24; i < course.length() - 20; i += 8) {
                int x = (Mth.floor(course.xs[i]) >> 4) * 16 + 8;
                int z = (Mth.floor(course.zs[i]) >> 4) * 16 + 8;
                if (lakes.stream().anyMatch(lake -> lake.distance(x, z) < 36)
                    || courses.stream().flatMap(other -> other.hollows.stream()).anyMatch(hollow -> hollow.from(x, z) < TOWN_MIDDLE)) {
                    continue;
                }
                double score = townScore(course, x, z);
                if (score > best) {
                    best = score;
                    chosen = course;
                    town = new BlockPos(x, course.levels[i], z);
                }
            }
        }
        if (chosen != null) {
            levels(chosen);
        }
    }

    private double townScore(Course course, int x, int z) {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        int wet = 0;
        int nearX = Math.round(x / (float) TOWN_STEP) * TOWN_STEP;
        int nearZ = Math.round(z / (float) TOWN_STEP) * TOWN_STEP;
        for (int dx = -3 * TOWN_STEP; dx <= 3 * TOWN_STEP; dx += TOWN_STEP) {
            for (int dz = -3 * TOWN_STEP; dz <= 3 * TOWN_STEP; dz += TOWN_STEP) {
                int height = ground(nearX + dx, nearZ + dz);
                wet += height < seaLevel ? 1 : 0;
                low = Math.min(low, height);
                high = Math.max(high, height);
            }
        }
        if (wet > 12 || high - low > TOWN_RELIEF) {
            return 0;
        }
        int top = Integer.MIN_VALUE;
        int bottom = Integer.MAX_VALUE;
        for (int i = 0; i < course.length(); i++) {
            if (Math.hypot(course.xs[i] - x, course.zs[i] - z) < 75) {
                top = Math.max(top, course.levels[i]);
                bottom = Math.min(bottom, course.levels[i]);
            }
        }
        // The square of the town needs even ground beside the river.
        int flattest = 99;
        for (int dx = -24; dx <= 24; dx += 8) {
            for (int dz = -24; dz <= 24; dz += 8) {
                int at = nearest(course, x + dx, z + dz);
                if (Math.hypot(course.xs[at] - x - dx, course.zs[at] - z - dz) > 20) {
                    flattest = Math.min(flattest, spread(x + dx, z + dz));
                }
            }
        }
        if (flattest > 22) {
            return 0;
        }
        return 60 + Math.min(45, top - bottom) - 2.2 * flattest - .25 * (high - low) - 1.5 * wet;
    }

    private int spread(int x, int z) {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int dx = -16; dx <= 16; dx += 8) {
            for (int dz = -16; dz <= 16; dz += 8) {
                int height = ground(x + dx, z + dz);
                low = Math.min(low, height);
                high = Math.max(high, height);
            }
        }
        return high - low;
    }

    private boolean inTown(Course course, int i) {
        return town != null && Math.hypot(course.xs[i] - town.getX(), course.zs[i] - town.getZ()) < TOWN_REACH;
    }

    // ---- pools, reaches and falls ----

    private static double radius(int flow) {
        return Math.min(3, 0.85 + 0.3 * Math.sqrt(flow));
    }

    /** Water never rises: the course becomes level stretches, each as low as the ground at its lower end, with a fall between them. */
    private void levels(Course course) {
        int count = course.length();
        var random = RandomSource.create(seed ^ course.head.centre().asLong() ^ 0x61C8864680B583EBL);
        double radius = radius(course.flow);
        int[] ground = new int[count];
        for (int i = 0; i < count; i += 2) {
            double tx = course.xs[Math.min(count - 1, i + 1)] - course.xs[Math.max(0, i - 1)];
            double tz = course.zs[Math.min(count - 1, i + 1)] - course.zs[Math.max(0, i - 1)];
            double length = Math.max(1e-6, Math.hypot(tx, tz));
            double ox = -tz / length * radius;
            double oz = tx / length * radius;
            ground[i] = Math.min(ground(Mth.floor(course.xs[i]), Mth.floor(course.zs[i])),
                Math.min(ground(Mth.floor(course.xs[i] + ox), Mth.floor(course.zs[i] + oz)),
                    ground(Mth.floor(course.xs[i] - ox), Mth.floor(course.zs[i] - oz))));
        }
        for (int i = 1; i < count; i += 2) {
            ground[i] = i + 1 < count ? Math.min(ground[i - 1], ground[i + 1]) : ground[i - 1];
        }
        int least = seaLevel - 1;
        if (course.joins >= 0) {
            least = courses.get(course.joins).levels[course.joinsAt];
        } else if (course.into != null) {
            least = course.into.centre().getY();
        }
        int[] run = new int[count];
        int level = course.head.level();
        for (int i = 0; i < count; i++) {
            if (i >= 4) {
                level = Math.min(level, Math.max(least, ground[i]));
            }
            run[i] = level;
        }
        if (course.joins >= 0) {
            run[count - 1] = least;
        } else if (course.into != null) {
            // The last fall lies before the shore, where the water stands level with the lake.
            for (int i = count - 1; i >= 0 && course.into.distance(Mth.floor(course.xs[i]), Mth.floor(course.zs[i])) < 4; i--) {
                run[i] = least;
            }
        }
        hollows(course, ground, run, least);
        course.levels = new int[count];
        course.radii = new double[count];
        course.deepened = new int[count];
        int start = 0;
        while (start < count) {
            if (course.held[start] > 0) {
                int stop = start;
                while (stop < count && course.held[stop] == course.held[start]) {
                    stop++;
                }
                Arrays.fill(course.levels, start, stop, run[start]);
                start = stop;
                continue;
            }
            if (inTown(course, start)) {
                // Past a town the river gathers the slope into few high falls instead of many low steps.
                int fall = 5 + random.nextInt(4);
                int last = Math.min(count, start + 46);
                int stop = last;
                for (int i = start + 1; i < last; i++) {
                    if (course.held[i] > 0) {
                        last = i;
                        stop = i;
                    }
                }
                for (int i = start + (start == 0 ? 2 : 7); i < last; i++) {
                    // The first stretch lies level with the lake it leaves.
                    if (run[i - 1] - run[i] >= 3 || run[start] - run[i] >= (start == 0 ? 1 : fall)) {
                        stop = i;
                        break;
                    }
                }
                Arrays.fill(course.levels, start, stop, run[stop - 1]);
                start = stop;
                continue;
            }
            int shortest = random.nextInt(4) == 0 ? 9 + random.nextInt(5) : 4 + random.nextInt(4);
            int longest = Math.min(count, start + 14 + random.nextInt(8));
            for (int i = start + 1; i < longest; i++) {
                if (course.held[i] > 0) {
                    longest = i;
                }
            }
            int end = longest;
            for (int i = start + 2; i < longest; i++) {
                int drop = run[i - 1] - run[i];
                if (drop >= 3 || i - start >= shortest && drop >= 1) {
                    end = i;
                    break;
                }
            }
            for (int i = start; i < end; i++) {
                course.levels[i] = run[end - 1];
            }
            start = end;
        }
        for (int i = 0; i < count; i++) {
            course.radii[i] = radius + 0.4 * Math.sin(i * 0.23 + course.head.centre().getX());
        }
        for (int i = 1; i < count; i++) {
            int drop = course.levels[i - 1] - course.levels[i];
            // Falling water scours a plunge pool.
            if (drop >= 3) {
                for (int j = i; j < Math.min(count, i + 5) && course.levels[j] == course.levels[i]; j++) {
                    course.radii[j] = Math.max(course.radii[j], radius + Math.min(1.6, 0.5 + 0.12 * drop));
                    course.deepened[j] = 1;
                }
            }
        }
        if (course.joins < 0 && course.end() == null) {
            // The end widens into a mouth, or into a warm pool where the water sinks away.
            int widening = Math.min(12, count / 3);
            for (int i = count - widening; i < count; i++) {
                if (course.levels[i] == course.levels[count - 1]) {
                    double share = (i - (count - widening)) / (double) widening;
                    course.radii[i] += (course.sea ? 1.2 : 3.2) * Math.sin(Math.PI * Math.min(0.75, share));
                }
            }
        }
    }

    /**
     * Where a course would run along the bottom of a hollow and cut its way out through the rim, the water stands higher: it fills the hollow, up
     * to the rim if it can, and leaves from there. A river that ends in a hollow fills it as well.
     */
    private void hollows(Course course, int[] ground, int[] run, int least) {
        int count = course.length();
        course.held = new int[count];
        course.hollows = new ArrayList<>();
        filling = course;
        int tried = 0;
        int before = -1;
        int from = 8;
        for (int j = from; j <= count && tried < 8; j++) {
            boolean last = j == count;
            if (last ? !course.loose() || course.held[count - 1] > 0 : ground[j] < run[j] + LEAST_RIM || course.held[j] > 0) {
                continue;
            }
            int bottom = Math.min(j, count - 1);
            for (int i = bottom; i >= from && run[i] == run[Math.min(j, count - 1)]; i--) {
                if (ground[i] <= ground[bottom]) {
                    bottom = i;
                }
            }
            if (!last && bottom == before) {
                continue;
            }
            before = bottom;
            tried++;
            // The end of a river is tried where it is; on the way the water stays below what it comes from.
            int x = Mth.floor(course.xs[last ? count - 1 : bottom]);
            int z = Mth.floor(course.zs[last ? count - 1 : bottom]);
            var lake = fill(x, z, course.head.level() - 1);
            if (lake == null || lake.level() < run[bottom] + HollowLake.LEAST_DEPTH) {
                j += 11;
                j = last ? count : Math.min(j, count - 1);
                continue;
            }
            int first = bottom;
            while (first > 0 && run[first - 1] < lake.level()) {
                first--;
            }
            int beyond = bottom;
            for (int i = bottom; i < count; i++) {
                if (lake.water(Mth.floor(course.xs[i]), Mth.floor(course.zs[i]))) {
                    beyond = i;
                }
            }
            if (first < 6 || course.held[first] > 0 || (course.joins >= 0 || course.into != null) && beyond > count - 3) {
                j = last ? count : Math.min(j + 11, count - 1);
                continue;
            }
            course.hollows.add(lake);
            for (int i = first; i < count; i++) {
                if (i <= beyond) {
                    course.held[i] = course.hollows.size();
                    run[i] = lake.level();
                } else {
                    run[i] = i == count - 1 && course.joins >= 0 ? least : Math.min(run[i - 1], Math.max(least, ground[i]));
                }
            }
            if (course.into != null) {
                for (int i = count - 1; i > beyond && course.into.distance(Mth.floor(course.xs[i]), Mth.floor(course.zs[i])) < 4; i--) {
                    run[i] = least;
                }
            }
            from = beyond + 1;
            j = beyond;
        }
        filling = null;
    }

    // ---- heat and mixing ----

    private static BathWater.Incoming incoming(SpringData water, double kelvin) {
        return new BathWater.Incoming(Optional.of(water), kelvin, 0, 0, false, 0, 0, 0, false, 0);
    }

    /**
     * Where a river is meant to have cooled to 40 °C, as a share of its course: a brook well before its mouth, the mass of water from a lake
     * only at the mouth, so that the last stretch of either is a bath.
     */
    private static double comfortableShare(int flow) {
        return Math.min(1, 0.7 + 0.01 * flow);
    }

    /** Later courses run into earlier ones, so the tributaries are finished before the river that takes them in. */
    private void cool() {
        for (int c = courses.size() - 1; c >= 0; c--) {
            cool(courses.get(c));
        }
    }

    private void cool(Course course) {
        int c = courses.indexOf(course);
        int count = course.length();
        double far = 0;
        for (int i = 1; i < count; i++) {
            far += 1 + FALL_COOLING * (course.levels[i - 1] - course.levels[i]);
        }
        double ambient = Math.min(course.head.kelvin() - 8, Math.max(LEAST_KELVIN, (air.applyAsDouble(Mth.floor(course.xs[0]), Mth.floor(course.zs[0]))
            + air.applyAsDouble(Mth.floor(course.xs[count - 1]), Mth.floor(course.zs[count - 1]))) / 2));
        double aim = Math.max(ambient + 3, Math.min(COMFORTABLE_KELVIN, course.head.kelvin() - 4));
        double fade = Math.clamp(comfortableShare(course.head.flow()) * far / Math.log((course.head.kelvin() - ambient) / (aim - ambient)), 25, 1400);
        if (course.head.continued()) {
            // It is a bath already, and stays one for most of the way.
            ambient = Math.min(course.head.kelvin() - 1, Math.max(LEAST_KELVIN, ambient));
            fade = Math.max(25, 1.6 * far);
        } else if (course.joins >= 0) {
            // It need not be a bath by the time it runs into another river, however short it is.
            fade = Math.max(fade, 100 + 10 * course.head.flow());
        }
        course.reach = new int[count];
        course.kelvin = new double[count];
        var water = course.head.water();
        double kelvin = course.head.kelvin();
        int flow = course.flow;
        int start = 0;
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                double step = 1 + FALL_COOLING * (course.levels[i - 1] - course.levels[i]);
                kelvin = ambient + (kelvin - ambient) * Math.exp(-step / fade);
            }
            boolean mixed = false;
            for (int other = c + 1; other < courses.size(); other++) {
                var tributary = courses.get(other);
                if (tributary.joins == c && tributary.joinsAt == i) {
                    if (!mixed) {
                        close(course, start, i, flow, water);
                        start = i;
                        mixed = true;
                    }
                    var mix = new BathWater();
                    mix.add(incoming(water, kelvin), flow * 1000, Integer.MAX_VALUE);
                    mix.add(incoming(tributary.endWater, tributary.endKelvin), tributary.endFlow * 1000, Integer.MAX_VALUE);
                    kelvin = mix.kelvin();
                    water = mix.analysis().orElse(water);
                    // The more water, the slower it cools.
                    fade *= Math.sqrt((flow + tributary.endFlow) / (double) flow);
                    flow += tributary.endFlow;
                    widen(course, i, flow);
                }
            }
            course.kelvin[i] = kelvin;
            if (i > start && (course.levels[i] != course.levels[i - 1] || i - start >= LONGEST_REACH)) {
                close(course, start, i, flow, water);
                start = i;
            }
        }
        close(course, start, count, flow, water);
        course.endKelvin = kelvin;
        course.endWater = water;
        course.endFlow = flow;
    }

    private void close(Course course, int from, int to, int flow, SpringData water) {
        if (from >= to) {
            return;
        }
        Arrays.fill(course.reach, from, to, reaches.size());
        reaches.add(new Reach(course.kelvin[(from + to) / 2], flow, water));
    }

    private static void widen(Course course, int from, int flow) {
        double wider = radius(flow) - radius(course.flow);
        for (int i = from; i < course.length(); i++) {
            course.radii[i] += wider * Math.min(1, (i - from) / 6.0);
        }
        course.flow = flow;
    }

    // ---- columns ----

    private static final class Cell {
        final int x;
        final int z;
        Kind kind;
        double edge;
        int course;
        int index;
        int floor;
        int cut;
        int surface;
        int top;
        int foot;
        boolean hollow;

        Cell(int x, int z) {
            this.x = x;
            this.z = z;
        }

        boolean wet() {
            return kind == Kind.WATER || kind == Kind.BASIN;
        }
    }

    private void lay() {
        var cells = new Long2ObjectOpenHashMap<Cell>();
        for (int c = 0; c < courses.size(); c++) {
            if (courses.get(c).head.spring()) {
                basin(cells, c);
            }
        }
        for (int c = 0; c < courses.size(); c++) {
            for (int i = 0; i < courses.get(c).hollows.size(); i++) {
                hollow(cells, c, i + 1);
            }
        }
        for (int c = 0; c < courses.size(); c++) {
            bed(cells, c);
        }
        // The order of a hash map must not decide anything.
        long[] keys = cells.keySet().toLongArray();
        Arrays.sort(keys);
        var ordered = new ArrayList<Cell>(keys.length);
        for (long key : keys) {
            ordered.add(cells.get(key));
        }
        for (var cell : ordered) {
            if (cell.kind != Kind.VENT) {
                shape(cell);
            }
        }
        var drops = new int[ordered.size()];
        for (int i = 0; i < ordered.size(); i++) {
            drops[i] = higherWater(cells, ordered.get(i));
        }
        for (int i = 0; i < ordered.size(); i++) {
            var cell = ordered.get(i);
            if (cell.kind == Kind.WATER) {
                cell.top = Math.max(cell.surface, drops[i]);
            } else if (cell.kind == Kind.BANK && drops[i] > cell.floor) {
                cell.floor = drops[i];
                cell.cut = Math.max(cell.cut, drops[i]);
            }
        }
        for (var cell : ordered) {
            cell.foot = cell.floor;
            for (var side : Direction.Plane.HORIZONTAL) {
                int x = cell.x + side.getStepX();
                int z = cell.z + side.getStepZ();
                var next = cells.get(ChunkPos.asLong(x, z));
                if (next != null) {
                    cell.foot = Math.min(cell.foot, next.floor);
                }
                for (var lake : lakes) {
                    if (lake.water(x, z)) {
                        cell.foot = Math.min(cell.foot, lake.centre().getY() - lake.depth(x, z));
                    }
                }
            }
            cell.foot = Math.max(cell.foot, cell.floor - 48);
            if (near(cell.x, cell.z, 0)) {
                store(cells, cell);
            }
        }
    }

    private void basin(Long2ObjectOpenHashMap<Cell> cells, int c) {
        var course = courses.get(c);
        var centre = course.head.centre();
        double dx = course.xs[Math.min(6, course.length() - 1)] - centre.getX();
        double dz = course.zs[Math.min(6, course.length() - 1)] - centre.getZ();
        var downhill = Direction.getNearest(dx, 0, dz);
        for (int x = -11; x <= 11; x++) {
            for (int z = -11; z <= 11; z++) {
                double edge = Math.hypot(x, z) - 2.7;
                if (edge > BANK) {
                    continue;
                }
                var cell = new Cell(centre.getX() + x, centre.getZ() + z);
                cell.kind = edge < 0 ? Kind.BASIN : Kind.BANK;
                cell.edge = edge;
                cell.course = c;
                cell.index = 0;
                cell.surface = centre.getY();
                cells.put(ChunkPos.asLong(cell.x, cell.z), cell);
            }
        }
        var vent = centre;
        while (cells.get(ChunkPos.asLong(vent.getX(), vent.getZ())).kind == Kind.BASIN) {
            vent = vent.relative(downhill.getOpposite());
        }
        var cell = cells.get(ChunkPos.asLong(vent.getX(), vent.getZ()));
        cell.kind = Kind.VENT;
        cell.floor = centre.getY();
        cell.cut = centre.getY();
        cell.top = centre.getY();
        basins.put(new ChunkPos(vent).toLong(), vent);
    }

    /** The water of a hollow over the ground as it is, and a rim that holds it where the ground turns out lower than it was surveyed. */
    private void hollow(Long2ObjectOpenHashMap<Cell> cells, int c, int number) {
        var course = courses.get(c);
        var lake = course.hollows.get(number - 1);
        int index = middle(course, number);
        for (int x = lake.minX() - HOLLOW_RIM; x <= lake.maxX() + HOLLOW_RIM; x++) {
            for (int z = lake.minZ() - HOLLOW_RIM; z <= lake.maxZ() + HOLLOW_RIM; z++) {
                if (!near(x, z, 2)) {
                    continue;
                }
                boolean water = lake.water(x, z);
                int[] shore = water ? null : lake.nearest(x, z, HOLLOW_RIM);
                long key = ChunkPos.asLong(x, z);
                var there = cells.get(key);
                if (!water && shore == null || there != null && (there.kind != Kind.BANK || !water)) {
                    continue;
                }
                var cell = new Cell(x, z);
                cell.kind = water ? Kind.WATER : Kind.BANK;
                cell.edge = water ? -1 : Math.max(Math.abs(shore[0] - x), Math.abs(shore[1] - z));
                cell.course = c;
                cell.index = index;
                cell.surface = lake.level();
                cell.hollow = true;
                cell.floor = water ? Math.min(lake.bed().get(key), lake.level() - 1) : lake.level() - (int) (cell.edge - 1);
                cells.put(key, cell);
            }
        }
    }

    private void bed(Long2ObjectOpenHashMap<Cell> cells, int c) {
        var course = courses.get(c);
        int fall = -PLUNGE;
        for (int i = 0; i < course.length(); i++) {
            if (i > 0 && course.levels[i] < course.levels[i - 1]) {
                fall = i;
            }
            double reach = course.radii[i] + BANK;
            int x0 = Mth.floor(course.xs[i] - reach);
            int x1 = Mth.ceil(course.xs[i] + reach);
            int z0 = Mth.floor(course.zs[i] - reach);
            int z1 = Mth.ceil(course.zs[i] + reach);
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    double edge = Math.hypot(x + 0.5 - course.xs[i], z + 0.5 - course.zs[i]) - course.radii[i];
                    if (edge > BANK || i - fall < PLUNGE && above(course, fall, x + 0.5, z + 0.5)) {
                        continue;
                    }
                    if (!near(x, z, 2)) {
                        continue;
                    }
                    long key = ChunkPos.asLong(x, z);
                    var cell = cells.get(key);
                    if (cell == null) {
                        if (lake(x, z) || edge >= 0 && vent(x, z)) {
                            continue;
                        }
                        cell = new Cell(x, z);
                        cell.edge = Double.POSITIVE_INFINITY;
                        cells.put(key, cell);
                    } else if (cell.kind == Kind.BASIN || cell.kind == Kind.VENT || cell.hollow && cell.kind == Kind.WATER || cell.course != c && cell.kind == Kind.WATER) {
                        continue;
                    }
                    if (edge < cell.edge) {
                        cell.hollow = false;
                        cell.edge = edge;
                        cell.kind = edge < 0 ? Kind.WATER : Kind.BANK;
                        cell.course = c;
                        cell.index = i;
                        cell.surface = course.levels[i];
                    }
                }
            }
        }
    }

    /**
     * Whether a place lies upstream of the lip of a fall. The broad pool under it would otherwise eat into both ends of the lip and leave only a
     * narrow tongue of the river to fall.
     */
    private static boolean above(Course course, int fall, double x, double z) {
        int a = Math.max(0, fall - 3);
        int b = Math.min(course.length() - 1, fall + 2);
        double beyondX = x - (course.xs[fall - 1] + course.xs[fall]) / 2;
        double beyondZ = z - (course.zs[fall - 1] + course.zs[fall]) / 2;
        return beyondX * (course.xs[b] - course.xs[a]) + beyondZ * (course.zs[b] - course.zs[a]) < 0;
    }

    private boolean lake(int x, int z) {
        for (var lake : lakes) {
            if (lake.water(x, z)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a column holds the vent of a lake or the rim beside it, which no bank may take the place of. */
    private boolean vent(int x, int z) {
        for (var lake : lakes) {
            if (Math.abs(lake.vent().getX() - x) <= 1 && Math.abs(lake.vent().getZ() - z) <= 1) {
                return true;
            }
        }
        return false;
    }

    private void shape(Cell cell) {
        cell.top = cell.surface;
        if (cell.hollow) {
            // Its shore is the ground itself.
            cell.cut = cell.kind == Kind.WATER ? cell.floor : Integer.MAX_VALUE;
        } else if (cell.kind == Kind.WATER) {
            var course = courses.get(cell.course);
            int depth = 1 + (cell.edge < -0.9 ? course.deepened[cell.index] : 0);
            cell.floor = cell.surface - depth;
            cell.cut = cell.floor;
        } else if (cell.kind == Kind.BASIN) {
            cell.floor = cell.surface - 1;
            cell.cut = cell.floor;
        } else {
            // A lip that holds the water, then banks that fall away or rise to the untouched ground.
            cell.floor = cell.edge <= LIP ? cell.surface : cell.surface - Mth.ceil((cell.edge - LIP) * 1.6);
            cell.cut = cell.surface + (cell.edge <= LIP ? 1 : Mth.ceil((cell.edge - 0.6) * 1.35));
        }
    }

    /** The highest water beside a column, which falls into it or has to be walled in by it. */
    private int higherWater(Long2ObjectOpenHashMap<Cell> cells, Cell cell) {
        int highest = Integer.MIN_VALUE;
        if (cell.kind == Kind.VENT || cell.kind == Kind.BASIN) {
            return highest;
        }
        for (var side : Direction.Plane.HORIZONTAL) {
            int x = cell.x + side.getStepX();
            int z = cell.z + side.getStepZ();
            var next = cells.get(ChunkPos.asLong(x, z));
            if (next != null && next.wet()) {
                highest = Math.max(highest, next.surface);
            }
            for (var lake : lakes) {
                if (lake.water(x, z)) {
                    highest = Math.max(highest, lake.centre().getY());
                }
            }
        }
        return highest;
    }

    private void store(Long2ObjectOpenHashMap<Cell> cells, Cell cell) {
        var course = courses.get(cell.course);
        int direction = HotStreamBlock.STILL;
        int amount = 8;
        if (cell.kind == Kind.WATER) {
            int count = course.length();
            boolean settled = cell.hollow || course.loose() && cell.index > count - 9;
            if (!settled) {
                int a = Math.max(0, cell.index - 2);
                int b = Math.min(count - 1, cell.index + 2);
                double angle = Math.atan2(course.zs[b] - course.zs[a], course.xs[b] - course.xs[a]);
                direction = Math.floorMod((int) Math.round(angle / (Math.PI / 4)), 8);
                // The surface dips toward the lip of the next fall.
                int lip = cell.index;
                while (lip < count - 1 && lip - cell.index < 4 && course.levels[lip + 1] == course.levels[cell.index]) {
                    lip++;
                }
                boolean falls = lip < count - 1 && course.levels[lip + 1] < course.levels[cell.index];
                amount = falls ? lip - cell.index < 1 ? 6 : lip - cell.index < 3 ? 7 : 8 : 8;
            }
        }
        boolean beside = false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                var next = cells.get(ChunkPos.asLong(cell.x + dx, cell.z + dz));
                beside |= next != null && next.kind == Kind.BASIN || lake(cell.x + dx, cell.z + dz);
            }
        }
        // Pools and lakes have no StreamChunk of their own. Remember which
        // edges feed the highest lip even when the upstream column is absent.
        int feeds = 0;
        if (cell.kind == Kind.WATER && cell.top > cell.surface) {
            for (var side : Direction.Plane.HORIZONTAL) {
                int x = cell.x + side.getStepX();
                int z = cell.z + side.getStepZ();
                var next = cells.get(ChunkPos.asLong(x, z));
                if (next != null && next.wet() && next.surface == cell.top
                        || lakes.stream().anyMatch(lake -> lake.centre().getY() == cell.top && lake.water(x, z))) {
                    feeds |= 1 << side.get2DDataValue();
                }
            }
        }
        var column = new Column(cell.x, cell.z, cell.kind, cell.floor, cell.cut, cell.surface, cell.top, cell.foot, direction, amount,
            course.reach[cell.index], cell.edge, course.head.region(), beside, feeds, cell.hollow);
        chunks.computeIfAbsent(new ChunkPos(cell.x >> 4, cell.z >> 4).toLong(), ignored -> new ArrayList<>()).add(column);
    }

    private void finish() {
        var list = new ArrayList<River>();
        for (var course : courses) {
            var points = new ArrayList<BlockPos>();
            for (int i = 0; i < course.length(); i++) {
                points.add(new BlockPos(Mth.floor(course.xs[i]), course.levels[i], Mth.floor(course.zs[i])));
            }
            list.add(new River(course.head, List.copyOf(points), course.reach == null ? List.of() : Arrays.stream(course.reach).boxed().toList(), course.joins, course.joinsAt,
                course.sea, course.held != null && course.end() != null));
        }
        rivers = List.copyOf(list);
        heights.clear();
        terrain = null;
        air = null;
        surroundings = null;
        known.clear();
    }
}
