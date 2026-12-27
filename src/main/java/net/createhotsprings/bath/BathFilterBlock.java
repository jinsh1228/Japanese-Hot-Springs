package net.createhotsprings.bath;

import com.mojang.serialization.MapCodec;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.registry.HSBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.Tags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The circulation filter (循環ろ過器): a sand filter on the pipe that takes bath water back to the spout. Water goes in at the back and out at
 * the front, which faces whoever placed it. Sneaking with an empty hand backwashes the sand.
 */
public class BathFilterBlock extends BaseEntityBlock {
    public static final MapCodec<BathFilterBlock> CODEC = simpleCodec(BathFilterBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    /** How full of dirt the sand behind the glass looks: clean, stained, from half clogged, nearly choked. */
    public static final IntegerProperty CLOG = IntegerProperty.create("clog", 0, 3);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    private static final VoxelShape ALONG_Z = Shapes.or(Block.box(2, 0, 2, 14, 16, 14), Block.box(4, 4, 0, 12, 12, 16));
    private static final VoxelShape ALONG_X = Shapes.or(Block.box(2, 0, 2, 14, 16, 14), Block.box(0, 4, 4, 16, 12, 12));

    public BathFilterBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(CLOG, 0).setValue(POWERED, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, CLOG, POWERED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
            .setValue(POWERED, context.getLevel().hasNeighborSignal(context.getClickedPos()));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return HSBlockEntities.BATH_FILTER.get().create(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || !CreateHotSprings.hasCreate() ? null
            : createTickerHelper(type, HSBlockEntities.BATH_FILTER.get(), BathFilterBlockEntity::tick);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X ? ALONG_X : ALONG_Z;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    /** A wrench turns it a quarter. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
        BlockHitResult hit) {
        if (!stack.is(Tags.Items.TOOLS_WRENCH)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (!level.isClientSide) {
            level.setBlockAndUpdate(pos, state.setValue(FACING, state.getValue(FACING).getClockWise()));
            level.invalidateCapabilities(pos);
            level.playSound(null, pos, SoundEvents.COPPER_HIT, SoundSource.BLOCKS, 1, 1);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** A comparator reads how clogged the sand is. */
    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof BathFilterBlockEntity filter ? filter.signal() : 0;
    }

    /** A redstone signal backwashes the sand as it comes on. */
    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos neighborPos, boolean moving) {
        super.neighborChanged(state, level, pos, neighbor, neighborPos, moving);
        boolean powered = level.hasNeighborSignal(pos);
        if (level instanceof ServerLevel server && powered != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, powered), 2);
            if (powered && CreateHotSprings.hasCreate() && level.getBlockEntity(pos) instanceof BathFilterBlockEntity filter && filter.clogging() > 0) {
                wash(server, pos, filter);
            }
        }
    }

    private static void wash(ServerLevel level, BlockPos pos, BathFilterBlockEntity filter) {
        filter.backwash();
        level.sendParticles(ParticleTypes.SPLASH, pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5, 20, 0.3, 0.05, 0.3, 0.1);
        level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8f, 0.8f);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!CreateHotSprings.hasCreate() || !player.isShiftKeyDown() || !(level.getBlockEntity(pos) instanceof BathFilterBlockEntity filter)) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel server) {
            wash(server, pos, filter);
            player.displayClientMessage(Component.translatable(CreateHotSprings.MOD_ID + ".bath_filter.backwashed"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
