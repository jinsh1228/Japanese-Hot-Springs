package net.createhotsprings.client;

import net.createhotsprings.bath.PoolCover;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Has the ordinary water that runs through a natural pool left out of the picture: see {@link PoolCover}. */
final class CoveredWater {
    private CoveredWater() { }

    static void register() {
        PoolCover.shown = level -> level == Minecraft.getInstance().level;
        PoolCover.changed = CoveredWater::changed;
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ClientLevel level && level == Minecraft.getInstance().level) {
                PoolCover.clear();
            }
        });
        NeoForge.EVENT_BUS.addListener(CoveredWater::overlay);
    }

    /** Has the sections built again in which there is ordinary water to be left out or shown again. */
    private static void changed(Level level, ChunkPos at, int bottom, int top) {
        var chunk = level.getChunkSource().getChunkNow(at.x, at.z);
        if (chunk == null) {
            return;
        }
        for (int y = SectionPos.blockToSectionCoord(bottom); y <= SectionPos.blockToSectionCoord(top); y++) {
            int index = chunk.getSectionIndexFromSectionY(y);
            if (index >= 0 && index < chunk.getSectionsCount() && chunk.getSection(index).maybeHas(state -> state.is(Blocks.WATER))) {
                Minecraft.getInstance().levelRenderer.setSectionDirty(at.x, y, at.z);
            }
        }
    }

    /** With the eye in such water the view is that from the water of the pool. */
    private static void overlay(RenderBlockScreenEffectEvent event) {
        if (event.getOverlayType() == RenderBlockScreenEffectEvent.OverlayType.WATER
                && PoolCover.covers(Minecraft.getInstance().gameRenderer.getMainCamera().getBlockPosition())) {
            event.setCanceled(true);
        }
    }
}
