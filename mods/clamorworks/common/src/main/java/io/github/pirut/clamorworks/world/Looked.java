package io.github.pirut.clamorworks.world;

import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;

/** An entity that gets the label beside the crosshair, as our blocks do: its name comes from the entity. Called on the client only. */
public interface Looked {
    /** What it is for, in one plain line. */
    Component lookWhat();

    /** How it is doing right now, or null. */
    @Nullable
    Component lookNow();
}
