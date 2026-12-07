package io.github.pirut.chunks3.mixin;

import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The entry portal and vanilla's relative placement, owned by Entity in 1.20.1. Mixin 0.8.5 (Forge 47) takes only
 * accessors and invokers in an accessor interface, so the portal placement built from them is in
 * {@link io.github.pirut.chunks3.portal.NetherPortalInfo}.
 */
@Mixin(Entity.class)
public interface NetherPortalAccess {
    @Accessor("portalEntrancePos") BlockPos chunks3$entrance();
    @Accessor("isInsidePortal") boolean chunks3$insidePortal();
    @Invoker("getRelativePortalPosition") Vec3 chunks3$relative(Direction.Axis axis, BlockUtil.FoundRectangle portal);
}
