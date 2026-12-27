package net.createhotsprings.decor;

import java.util.Map;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A sliding door (障子・襖・格子戸・引き戸). It is a door in every other way, but its leaf slides into the block beside it: into the wall,
 * or past the next leaf. Shut leaves all stand in one plane, the middle of the block, as the windows do. An open leaf leaves that plane for
 * the groove beside it. That groove is on the same side in space for every leaf of a row, whichever way each faces (north of a row running
 * east and west, east of one running north and south), so that open leaves line up.
 */
public class SlidingDoorBlock extends DoorBlock {
    public static final MapCodec<SlidingDoorBlock> SLIDING_CODEC = simpleCodec(SlidingDoorBlock::new);
    private static final Map<Direction, VoxelShape> SHUT = Shapes16.turned(box(0, 0, 7, 16, 16, 9));
    private static final Map<Direction, VoxelShape> FRONT_OPEN_LEFT = Shapes16.turned(box(0, 0, 5, 2, 16, 7));
    private static final Map<Direction, VoxelShape> FRONT_OPEN_RIGHT = Shapes16.turned(box(14, 0, 5, 16, 16, 7));
    private static final Map<Direction, VoxelShape> REAR_OPEN_LEFT = Shapes16.turned(box(0, 0, 9, 2, 16, 11));
    private static final Map<Direction, VoxelShape> REAR_OPEN_RIGHT = Shapes16.turned(box(14, 0, 9, 16, 16, 11));

    public SlidingDoorBlock(Properties properties) {
        super(BlockSetType.BAMBOO, properties);
    }

    @Override
    public MapCodec<? extends DoorBlock> codec() {
        return SLIDING_CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var facing = state.getValue(FACING);
        if (!state.getValue(OPEN)) {
            return SHUT.get(facing);
        }
        // A leaf turned half way round has its groove behind it, which is the same side in space as the groove before an unturned one.
        boolean rear = facing == Direction.SOUTH || facing == Direction.WEST;
        var shapes = state.getValue(HINGE) == DoorHingeSide.LEFT ? rear ? REAR_OPEN_LEFT : FRONT_OPEN_LEFT
            : rear ? REAR_OPEN_RIGHT : FRONT_OPEN_RIGHT;
        return shapes.get(facing);
    }
}
