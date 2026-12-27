package net.createhotsprings.flow;

import net.createhotsprings.bath.BathWater;
import net.createhotsprings.registry.HSComponents;
import net.neoforged.neoforge.fluids.FluidStack;

/** Water of a bath on its way through pipes and machines. Its heat, dirt and minerals drift all the time, yet it stays the same water. */
public final class PipedWater {
    private PipedWater() { }

    /**
     * Whether a pipe need not start its flow anew when {@code one} becomes {@code other}. Create compares every component, so that it would
     * break off a circulation each time the bath cools by a tenth of a degree. What is carried keeps its own components either way.
     */
    public static boolean flowsOn(FluidStack one, FluidStack other) {
        if (FluidStack.isSameFluidSameComponents(one, other)) {
            return true;
        }
        return !one.isEmpty() && !other.isEmpty() && one.getFluid() == other.getFluid()
            && PipeStream.carries(one) && PipeStream.carries(other);
    }

    /** Whether the stack is water one can bathe in: of a spring, of a bath or plain. Disinfectant only goes into a bath in drops. */
    public static boolean fitsBath(FluidStack stack) {
        return BathWater.Incoming.of(stack).filter(incoming -> !incoming.disinfectant()).isPresent();
    }

    private static boolean bathed(FluidStack stack) {
        return stack.has(HSComponents.TREATMENT.get());
    }

    /**
     * {@code held} with {@code more} stirred in, or an empty stack when the two do not mix. Water that never was in a bath does not count as
     * circulated afterwards.
     */
    public static FluidStack blend(FluidStack held, FluidStack more) {
        if (held.isEmpty()) {
            return more.copy();
        }
        if (FluidStack.isSameFluidSameComponents(held, more)) {
            return held.copyWithAmount(held.getAmount() + more.getAmount());
        }
        var before = BathWater.Incoming.of(held);
        var incoming = BathWater.Incoming.of(more);
        if (before.isEmpty() || incoming.isEmpty() || before.get().disinfectant() || incoming.get().disinfectant()) {
            return FluidStack.EMPTY;
        }
        int total = held.getAmount() + more.getAmount();
        var blend = new BathWater();
        blend.add(before.get(), held.getAmount(), total);
        blend.add(incoming.get(), more.getAmount(), total);
        var out = blend.stack(total);
        if (!bathed(held) && !bathed(more) && before.get().spring().isPresent() == incoming.get().spring().isPresent()) {
            out.remove(HSComponents.TREATMENT.get());
        }
        return out;
    }
}
