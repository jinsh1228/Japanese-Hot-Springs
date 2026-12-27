package net.createhotsprings.boiler;

import java.util.List;

import net.createhotsprings.CreateHotSprings;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/** Says where the heater goes, since it can only be set on a tank. */
final class BathHeaterItem extends BlockItem {
    BathHeaterItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("block." + CreateHotSprings.MOD_ID + ".bath_heater.tooltip").withStyle(ChatFormatting.GRAY));
    }
}
