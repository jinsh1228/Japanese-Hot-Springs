package net.createhotsprings.client;

import java.util.List;

import net.createhotsprings.bath.RimSpoutBlock;
import net.createhotsprings.block.Cladding;
import net.createhotsprings.registry.HSBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Draws the rim block of a spout as the block it was given the look of. Its copper mouth is drawn by {@link SpoutMouth}. */
final class SpoutLookModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<ModelData> WITHIN = new ModelProperty<>();

    private SpoutLookModel(BakedModel original) {
        super(original);
    }

    static void register(IEventBus bus) {
        bus.addListener((ModelEvent.ModifyBakingResult event) -> {
            for (var state : HSBlocks.BATH_SPOUT.get().getStateDefinition().getPossibleStates()) {
                event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state), (key, model) -> new SpoutLookModel(model));
            }
        });
        bus.addListener((RegisterColorHandlersEvent.Block event) -> event.register((state, level, pos, index) -> {
            var look = level == null || pos == null ? null : RimSpoutBlock.look(level, pos);
            return look == null ? -1 : event.getBlockColors().getColor(look, level, pos, index);
        }, HSBlocks.BATH_SPOUT.get()));
    }

    private static BakedModel of(BlockState look) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(look);
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        var look = data.get(Cladding.MATERIAL);
        if (look == null) {
            // Ponder and other worlds that are only drawn hand over no data of the block entity.
            look = RimSpoutBlock.look(level, pos);
        }
        return look == null ? data : data.derive().with(Cladding.MATERIAL, look)
            .with(WITHIN, of(look).getModelData(level, pos, look, ModelData.EMPTY)).build();
    }

    private static ModelData within(ModelData data) {
        var within = data.get(WITHIN);
        return within == null ? ModelData.EMPTY : within;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType type) {
        var look = data.get(Cladding.MATERIAL);
        if (look == null) {
            return originalModel.getQuads(state, side, random, data, type);
        }
        return of(look).getQuads(look, side, random, within(data), type);
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
        var look = data.get(Cladding.MATERIAL);
        return look == null ? originalModel.getRenderTypes(state, random, data) : of(look).getRenderTypes(look, random, within(data));
    }

    @Override
    public TextureAtlasSprite getParticleIcon(ModelData data) {
        var look = data.get(Cladding.MATERIAL);
        return look == null ? originalModel.getParticleIcon(data) : of(look).getParticleIcon(within(data));
    }
}
