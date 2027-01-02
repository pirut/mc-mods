package io.github.pirut.clamorworks.access;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Ways;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/** Which of the game's fluids is which of ours. Water and lava are the game's own; the others are registered for other mods' pipes and for recipe viewers. */
public final class GameFluids {
    /** What fills a bucket, and so 1000 of what other mods count in. */
    public static final int BUCKET = Ways.DRUM;
    private static final Map<Fluid, Reg<PipedFluid>> OURS = new EnumMap<>(Fluid.class);

    public static void init() {
        for (Fluid f : Fluid.values()) if (vanilla(f) == null) OURS.put(f, Reg.of(Registries.FLUID, f.id(), () -> Platform.get().fluid(f)));
    }

    @Nullable
    private static net.minecraft.world.level.material.Fluid vanilla(Fluid f) {
        return f == Fluid.WATER ? Fluids.WATER : f == Fluid.LAVA ? Fluids.LAVA : null;
    }

    public static net.minecraft.world.level.material.Fluid of(Fluid f) {
        net.minecraft.world.level.material.Fluid game = vanilla(f);
        return game != null ? game : OURS.get(f).get();
    }

    /** Null for what our pipes can't carry. */
    @Nullable
    public static Fluid ours(net.minecraft.world.level.material.Fluid game) {
        if (game instanceof PipedFluid p) return p.ours;
        net.minecraft.world.level.material.Fluid still = game instanceof FlowingFluid f ? f.getSource() : game;
        return still == Fluids.WATER ? Fluid.WATER : still == Fluids.LAVA ? Fluid.LAVA : null;
    }

    /** All that had to be registered, by what they are. */
    public static Map<Fluid, Reg<PipedFluid>> registered() {
        return Collections.unmodifiableMap(OURS);
    }

    private GameFluids() {}
}
