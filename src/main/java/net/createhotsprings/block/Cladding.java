package net.createhotsprings.block;

import net.createhotsprings.registry.HSDecor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Which blocks another may take the look of, like a copycat: the filled-in pipe and the bath spout share the rule. */
public final class Cladding {
    /** The block whose look the model takes on. */
    public static final ModelProperty<BlockState> MATERIAL = new ModelProperty<>();

    private Cladding() { }

    /**
     * The state a block takes when set in place with {@code stack}, or null when it cannot be: only blocks that fill their whole cube and hold no
     * data can, and the boulder of an open-air bath.
     */
    @Nullable
    public static BlockState accepted(ItemStack stack, UseOnContext context) {
        if (!(stack.getItem() instanceof BlockItem item) || item.getBlock() instanceof EntityBlock) {
            return null;
        }
        var state = item.getBlock().getStateForPlacement(new BlockPlaceContext(context));
        return fills(state, context.getLevel(), context.getClickedPos()) ? state : null;
    }

    private static boolean fills(@Nullable BlockState state, BlockGetter level, BlockPos pos) {
        return state != null && !state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty()
            && (Block.isShapeFullBlock(state.getShape(level, pos)) && Block.isShapeFullBlock(state.getCollisionShape(level, pos))
                || state.is(HSDecor.get("bath_boulder")));
    }

    /** Whether nothing behind the block can be seen. */
    public static boolean solid(BlockState state) {
        return state.canOcclude() && Block.isShapeFullBlock(state.getOcclusionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }
}
