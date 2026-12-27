package net.createhotsprings.flow;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Lets water run out of a fitting straight into the one its mouth touches, a filter into a heater or a heater into a spout. Pipes only move
 * water under a pump's pressure, and that ends at every fitting that holds water.
 */
public final class Handover {
    private BlockCapabilityCache<IFluidHandler, Direction> next;
    private Direction side;

    /** Pours up to {@code max} millibuckets of {@code held} into what lies on that side of {@code pos}, and returns how much went. */
    public int pour(ServerLevel level, BlockPos pos, Direction to, FluidStack held, int max) {
        if (next == null || side != to) {
            side = to;
            next = BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK, level, pos.relative(to), to.getOpposite());
        }
        var handler = next.getCapability();
        return handler == null || held.isEmpty() ? 0
            : handler.fill(held.copyWithAmount(Math.min(max, held.getAmount())), IFluidHandler.FluidAction.EXECUTE);
    }
}
