package io.github.pirut.axismundi.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.portal.PortalShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A found portal shape's lowest portal block and height, for Axis Mundi's whole-frame band check. */
@Mixin(PortalShape.class)
public interface PortalShapeAccess {
    @Accessor("bottomLeft")
    BlockPos axismundi$bottomLeft();

    @Accessor("height")
    int axismundi$height();
}
