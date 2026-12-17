package io.github.pirut.microcosm.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EntityRenderDispatcher.class)
public interface DispatcherAccess {
    @Accessor("shouldRenderShadow")
    boolean microcosm$renderShadow();
}
