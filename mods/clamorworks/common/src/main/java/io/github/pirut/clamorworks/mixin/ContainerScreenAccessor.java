package io.github.pirut.clamorworks.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The slot under the pointer, on any container's screen. NeoForge has a getter for it, Fabric has none. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccessor {
    @Nullable
    @Accessor("hoveredSlot")
    Slot clamorworks$hoveredSlot();
}
