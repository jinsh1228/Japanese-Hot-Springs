package net.createhotsprings.boiler;

import java.util.EnumMap;
import java.util.Map;

import com.mojang.serialization.MapCodec;

import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.fluids.tank.FluidTankBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The bath heater (湯沸かし器): set on any side of one of Create's fluid tanks, it makes a boiler of the tank, as a steam engine does, and warms the
 * water that runs through its pipe with the steam. The pipe runs straight through it, along the tank, and a wrench turns it.
 */
public class BathHeaterBlock extends DirectionalBlock implements IWrenchable, IBE<BathHeaterBlockEntity> {
    public static final MapCodec<BathHeaterBlock> CODEC = simpleCodec(BathHeaterBlock::new);
    /** Quarter turns of the pipe about the axis away from the tank. */
    public static final IntegerProperty TURN = IntegerProperty.create("turn", 0, 3);
    private static final VoxelShape STANDING = Shapes.or(Block.box(2, 0, 2, 14, 2, 14), Block.box(0, 3, 3, 16, 14, 13));
    private static final Map<BlockState, VoxelShape> SHAPES = new java.util.concurrent.ConcurrentHashMap<>();

    public BathHeaterBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(TURN, 0));
    }

    @Override
    protected MapCodec<? extends DirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, TURN);
    }

    /** The side the heated water leaves on. The cold water comes in on the opposite one. */
    public static Direction outlet(BlockState state) {
        // Standing on the tank, the turns go round east, south, west and north.
        var standing = Direction.from2DDataValue((state.getValue(TURN) + 3) % 4);
        return tilt(state.getValue(FACING), standing);
    }

    /** Where a direction of the upright block points once it is tilted to face {@code facing}, by the same turns as its block state. */
    private static Direction tilt(Direction facing, Direction side) {
        if (facing == Direction.UP) {
            return side;
        }
        if (facing == Direction.DOWN) {
            // Half a turn about the east-west axis.
            return side.getAxis() == Direction.Axis.X ? side : side.getOpposite();
        }
        // A quarter turn about it: up goes to the north, north down, down to the south and south up. Then round to the side.
        var laid = switch (side) {
            case UP -> Direction.NORTH;
            case NORTH -> Direction.DOWN;
            case DOWN -> Direction.SOUTH;
            case SOUTH -> Direction.UP;
            default -> side;
        };
        return switch (facing) {
            case EAST -> laid.getAxis().isVertical() ? laid : laid.getClockWise();
            case SOUTH -> laid.getAxis().isVertical() ? laid : laid.getOpposite();
            case WEST -> laid.getAxis().isVertical() ? laid : laid.getCounterClockWise();
            default -> laid;
        };
    }

    /** The state on the {@code facing} side of a tank whose outlet points to {@code outlet}, which must lie along the tank. */
    public BlockState facing(Direction facing, Direction outlet) {
        var state = defaultBlockState().setValue(FACING, facing);
        for (int turn = 0; turn < 4; turn++) {
            if (outlet(state.setValue(TURN, turn)) == outlet) {
                return state.setValue(TURN, turn);
            }
        }
        return state;
    }

    /** On the side of a tank the water runs to the right of whoever places it; on top or below, away from them. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var side = context.getClickedFace();
        if (!tank(context.getLevel(), context.getClickedPos(), side)) {
            side = null;
            for (var next : Direction.values()) {
                if (tank(context.getLevel(), context.getClickedPos(), next)) {
                    side = next;
                    break;
                }
            }
            if (side == null) {
                return null;
            }
        }
        return facing(side, side.getAxis().isVertical() ? context.getHorizontalDirection() : side.getCounterClockWise());
    }

    private static boolean tank(LevelReader level, BlockPos pos, Direction facing) {
        return level.getBlockState(pos.relative(facing.getOpposite())).getBlock() instanceof FluidTankBlock;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return tank(level, pos, state.getValue(FACING));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        FluidTankBlock.updateBoilerState(state, level, pos.relative(state.getValue(FACING).getOpposite()));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        IBE.onRemove(state, level, pos, next);
        FluidTankBlock.updateBoilerState(state, level, pos.relative(state.getValue(FACING).getOpposite()));
    }

    /** A wrench turns the pipe a quarter; it stays on its tank. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        if (!level.isClientSide) {
            level.setBlockAndUpdate(pos, state.cycle(TURN));
            level.invalidateCapabilities(pos);
            IWrenchable.playRotateSound(level, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return facing(rotation.rotate(state.getValue(FACING)), rotation.rotate(outlet(state)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return facing(mirror.mirror(state.getValue(FACING)), mirror.mirror(outlet(state)));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.computeIfAbsent(state, BathHeaterBlock::shape);
    }

    private static VoxelShape shape(BlockState state) {
        var out = Shapes.empty();
        var up = state.getValue(FACING);
        var east = outlet(state);
        for (var box : STANDING.toAabbs()) {
            var low = new double[] {box.minX - .5, box.minY - .5, box.minZ - .5};
            var high = new double[] {box.maxX - .5, box.maxY - .5, box.maxZ - .5};
            // Both boxes are the same to the front and the back, so the third axis needs no sign.
            var third = Direction.Axis.values()[3 - up.getAxis().ordinal() - east.getAxis().ordinal()];
            var from = new EnumMap<Direction.Axis, Double>(Direction.Axis.class);
            var to = new EnumMap<Direction.Axis, Double>(Direction.Axis.class);
            put(from, to, east.getAxis(), east.getAxisDirection().getStep(), low[0], high[0]);
            put(from, to, up.getAxis(), up.getAxisDirection().getStep(), low[1], high[1]);
            put(from, to, third, 1, low[2], high[2]);
            out = Shapes.or(out, Shapes.box(from.get(Direction.Axis.X), from.get(Direction.Axis.Y), from.get(Direction.Axis.Z),
                to.get(Direction.Axis.X), to.get(Direction.Axis.Y), to.get(Direction.Axis.Z)));
        }
        return out;
    }

    private static void put(Map<Direction.Axis, Double> from, Map<Direction.Axis, Double> to, Direction.Axis axis, int step, double low, double high) {
        from.put(axis, .5 + (step > 0 ? low : -high));
        to.put(axis, .5 + (step > 0 ? high : -low));
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    /** A wisp of steam from the relief valve while it works. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!(level.getBlockEntity(pos) instanceof BathHeaterBlockEntity heater) || heater.power() <= 0 || random.nextInt(3) != 0) {
            return;
        }
        var up = state.getValue(FACING);
        level.addParticle(ParticleTypes.CLOUD, pos.getX() + .5 + up.getStepX() * .4 + (random.nextDouble() - .5) * .3,
            pos.getY() + .5 + up.getStepY() * .4 + (random.nextDouble() - .5) * .3, pos.getZ() + .5 + up.getStepZ() * .4 + (random.nextDouble() - .5) * .3,
            up.getStepX() * .03, .03 + up.getStepY() * .02, up.getStepZ() * .03);
    }

    @Override
    public Class<BathHeaterBlockEntity> getBlockEntityClass() {
        return BathHeaterBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends BathHeaterBlockEntity> getBlockEntityType() {
        return BathHeaters.ENTITY.get();
    }
}
