package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.core.Fluid;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** Anything that other mods' pipes can fill or empty. Our own pipes don't ask for this: they go by {@code logistics.FluidGrid}. */
public interface FluidPort {
    /** One tank as it is seen from outside. {@code fluid} is null while it is empty and not meant for anything. */
    record Content(@Nullable Fluid fluid, int amount, int capacity) {}

    List<Content> contents();

    /** Puts up to {@code n} in; returns how much went in, or with {@code simulate} would. */
    int fill(Fluid f, int n, boolean simulate);

    /** Takes up to {@code n} out; returns how much came. */
    int drain(Fluid f, int n, boolean simulate);
}
