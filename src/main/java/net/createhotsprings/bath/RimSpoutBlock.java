package net.createhotsprings.bath;

import java.util.List;

import com.mojang.serialization.MapCodec;

import net.createhotsprings.block.Cladding;
import net.createhotsprings.registry.HSItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

/**
 * The spout one builds into the rim of a bath: a block of the rim with a copper mouth. Using a full block on it gives the rim the look of that
 * block, like a copycat, and a wrench takes it off again. On the side the mouth is on, the wrench
 * takes off the mouth instead, or sets it back.
 */
public class RimSpoutBlock extends BathSpoutBlock {
    public static final MapCodec<RimSpoutBlock> CODEC = simpleCodec(RimSpoutBlock::new);
    /** Whether it looks like a block one can see past. */
    public static final BooleanProperty CLEAR = BooleanProperty.create("clear");

    public RimSpoutBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(CLEAR, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(CLEAR);
    }

    @Nullable
    public static BlockState look(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof BathSpoutBlockEntity spout ? spout.look() : null;
    }

    public static boolean wrench(ItemStack stack) {
        return stack.is(Tags.Items.TOOLS_WRENCH) || stack.is(HSItems.FLUME_WRENCH.get());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
        BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof BathSpoutBlockEntity spout) {
            if (wrench(stack) && (spout.look() == null || hit.getDirection() == (spout.raised() ? Direction.UP : spout.facing()))) {
                if (!level.isClientSide) {
                    spout.setMouthless(!spout.mouthless());
                    player.displayClientMessage(Component.translatable(getDescriptionId() + (spout.mouthless() ? ".mouth_off" : ".mouth_on")), true);
                    level.playSound(null, pos, SoundEvents.COPPER_HIT, SoundSource.BLOCKS, 1, spout.mouthless() ? .8f : 1.2f);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (wrench(stack)) {
                if (!level.isClientSide) {
                    level.levelEvent(2001, pos, Block.getId(spout.look()));
                    var back = spout.setLook(null, ItemStack.EMPTY);
                    if (!player.hasInfiniteMaterials()) {
                        player.getInventory().placeItemBackInInventory(back);
                    }
                    level.playSound(null, pos, SoundEvents.COPPER_HIT, SoundSource.BLOCKS, 1, 1);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            var material = spout.look() == null ? Cladding.accepted(stack, new UseOnContext(player, hand, hit)) : null;
            if (material != null) {
                if (!level.isClientSide) {
                    spout.setLook(material, stack.copyWithCount(1));
                    stack.consume(1, player);
                    level.playSound(null, pos, material.getSoundType(level, pos, player).getPlaceSound(), SoundSource.BLOCKS, 1, .8f);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getDescriptionId() + ".tooltip").withStyle(ChatFormatting.GRAY));
    }

    /** The spout, and the block whose look it had. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        var drops = super.getDrops(state, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof BathSpoutBlockEntity spout && !spout.lookItem().isEmpty()) {
            drops = new java.util.ArrayList<>(drops);
            drops.add(spout.lookItem().copy());
        }
        return drops;
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(CLEAR) ? Shapes.empty() : Shapes.block();
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(CLEAR) ? Shapes.empty() : Shapes.block();
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(CLEAR);
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(CLEAR) ? 1 : .2f;
    }

    @Override
    public SoundType getSoundType(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
        var look = look(level, pos);
        return look == null ? super.getSoundType(state, level, pos, entity) : look.getSoundType(level, pos, entity);
    }

    @Override
    public float getFriction(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
        var look = look(level, pos);
        return look == null ? super.getFriction(state, level, pos, entity) : look.getFriction(level, pos, entity);
    }

    @Override
    public float getExplosionResistance(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        var look = look(level, pos);
        return Math.max(super.getExplosionResistance(state, level, pos, explosion),
            look == null ? 0 : look.getExplosionResistance(level, pos, explosion));
    }

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        var lights = level.getAuxLightManager(pos);
        return lights == null ? 0 : lights.getLightAt(pos);
    }

    @Override
    public boolean addLandingEffects(BlockState state, ServerLevel level, BlockPos pos, BlockState same, LivingEntity entity, int particles) {
        var look = look(level, pos);
        if (look == null) {
            return false;
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, look), entity.getX(), entity.getY(), entity.getZ(), particles, 0, 0, 0, .15);
        return true;
    }

    /** Connected textures of other mods see the block it looks like. */
    @Override
    public BlockState getAppearance(BlockState state, BlockAndTintGetter level, BlockPos pos, Direction side, @Nullable BlockState query,
        @Nullable BlockPos queryPos) {
        var look = level.getModelData(pos).get(Cladding.MATERIAL);
        return look == null ? state : look;
    }
}
