package net.createhotsprings.compat;

import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import net.createhotsprings.bath.BathSpoutBlockEntity;
import net.createhotsprings.bath.BathWater;
import net.createhotsprings.boiler.BathHeaterBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Heat from Create, read only when Create is installed: a blaze burner, or a bath heater on a boiler. */
public final class CreateHeat {
    private CreateHeat() { }

    /** Joules that the block at {@code pos} gives a bath above it in {@code ticks}. A heater stops at the temperature it is set to. */
    public static double warm(Level level, BlockPos pos, BathWater water, int ticks) {
        if (level.getBlockEntity(pos) instanceof BathHeaterBlockEntity heater) {
            return heater.warm(water.heatCapacity() * (heater.celsius() + 273.15 - water.kelvin()));
        }
        return burner(level.getBlockState(pos)) * ticks;
    }

    /** Whether the block at {@code pos} is hot enough to warm the stones of a stone bath: a burner alight or a heater whose boiler has steam. */
    public static boolean hot(Level level, BlockPos pos) {
        return burner(level.getBlockState(pos)) > 0 || level.getBlockEntity(pos) instanceof BathHeaterBlockEntity heater && heater.steaming();
    }

    /** Joules a tick of a kindled or seething blaze burner. */
    public static double burner(BlockState state) {
        if (!(state.getBlock() instanceof BlazeBurnerBlock)) {
            return 0;
        }
        return switch (state.getValue(BlazeBurnerBlock.HEAT_LEVEL)) {
            case KINDLED -> BathSpoutBlockEntity.BURNER_JOULES_PER_TICK;
            case SEETHING -> 2 * BathSpoutBlockEntity.BURNER_JOULES_PER_TICK;
            default -> 0;
        };
    }
}
