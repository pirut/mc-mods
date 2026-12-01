package io.github.pirut.axismundi.fabric.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.fabric.ImmersiveShafts;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.PortalShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BaseFireBlock.class)
abstract class AxisFireMixin {
    @Inject(method = "onPlace", at = @At("HEAD"), cancellable = true)
    private void axismundi$lightShaft(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved, CallbackInfo ci) {
        if (!(level instanceof ServerLevel server) || !AxisWorlds.isAxisWorld(level)
                || !FabricLoader.getInstance().isModLoaded("immersive_portals")) return;
        PortalShape.findEmptyPortalShape(level, pos, Direction.Axis.X).ifPresent(shape -> {
            shape.createPortalBlocks();
            ImmersiveShafts.connect(server, pos);
            ci.cancel();
        });
    }
}
