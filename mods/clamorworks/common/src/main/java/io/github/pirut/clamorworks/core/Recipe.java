package io.github.pirut.clamorworks.core;

import java.util.List;

/**
 * One thing a machine can make. {@code ticks} is at speed 1 (a machine takes ticks / speed).
 * {@code fluidOut} is null when no fluid comes out; {@code tech} is null for what is known from the start.
 */
public record Recipe(String id, Category category, List<Ing> in, List<FluidAmount> fluidIn, List<Ing> out,
                     FluidAmount fluidOut, int ticks, String tech) {
    public Recipe {
        in = List.copyOf(in);
        fluidIn = List.copyOf(fluidIn);
        out = List.copyOf(out);
    }

    /** The item to show for this recipe; null when it only makes a fluid. */
    public String icon() {
        return out.isEmpty() ? null : out.get(0).item();
    }
}
