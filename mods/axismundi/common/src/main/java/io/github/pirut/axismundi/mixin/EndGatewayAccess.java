package io.github.pirut.axismundi.mixin;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An End gateway's stored exit, read by Axis Mundi's End-band gateway travel. */
@Mixin(TheEndGatewayBlockEntity.class)
public interface EndGatewayAccess {
    @Accessor("exitPortal")
    @Nullable
    BlockPos axismundi$exitPortal();

    @Accessor("exactTeleport")
    boolean axismundi$exactTeleport();
}
