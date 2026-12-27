package net.createhotsprings.boiler;

import java.util.function.Supplier;

import net.createhotsprings.CreateHotSprings;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The bath heater (湯沸かし器). It is made of Create's own classes, so this class may be touched only where Create is installed. */
public final class BathHeaters {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateHotSprings.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateHotSprings.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateHotSprings.MOD_ID);

    public static final DeferredBlock<BathHeaterBlock> BLOCK = BLOCKS.register("bath_heater", () -> new BathHeaterBlock(
        BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(3, 6).sound(SoundType.COPPER).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerItem("bath_heater", properties -> new BathHeaterItem(BLOCK.get(), properties),
        new Item.Properties());
    @SuppressWarnings("DataFlowIssue")
    public static final Supplier<BlockEntityType<BathHeaterBlockEntity>> ENTITY = TYPES.register("bath_heater",
        () -> BlockEntityType.Builder.of(BathHeaterBlockEntity::new, BLOCK.get()).build(null));

    private BathHeaters() { }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener(BathHeaterBlockEntity::registerCapabilities);
    }
}
