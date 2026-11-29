package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.kyanite.deeperdarker.content.blocks.OthersidePortalBlock", remap = false)
public abstract class DeeperDarkerPortalMixin {
    @Unique
    private static final String PIRUTCOMPAT_OTHERSIDE_RETURN = "pirutcompat:otherside_return";

    @Inject(
        method = "getPortalDestination(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/portal/DimensionTransition;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$returnToEarth(
        ServerLevel level,
        Entity entity,
        BlockPos pos,
        CallbackInfoReturnable<DimensionTransition> cir
    ) {
        if (EarthCompat.OTHERSIDE_DIMENSION.equals(level.dimension().location())) {
            DimensionTransition back = EarthCompat.backFromPortal(PIRUTCOMPAT_OTHERSIDE_RETURN, level, entity);
            if (back != null) {
                cir.setReturnValue(back);
            }
        }
    }

    /**
     * The "came from Earth" marker follows the last trip into the Otherside that actually happened: the transition's
     * completion callback (run on the arriving entity, after upstream's own callback) records it for an entry from
     * Earth and clears it for an entry from any other dimension. A travel that is computed but then cancelled
     * changes nothing, and a marker left by a trip that ended some other way cannot send a later Overworld visitor
     * to Earth on the way out.
     */
    @Inject(
        method = "getPortalDestination(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/portal/DimensionTransition;",
        at = @At("RETURN"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$recordEntry(
        ServerLevel level,
        Entity entity,
        BlockPos pos,
        CallbackInfoReturnable<DimensionTransition> cir
    ) {
        DimensionTransition dest = cir.getReturnValue();
        if (dest == null || dest.newLevel() == null
            || !EarthCompat.OTHERSIDE_DIMENSION.equals(dest.newLevel().dimension().location())
            || EarthCompat.OTHERSIDE_DIMENSION.equals(level.dimension().location())) {
            return;
        }
        boolean fromEarth = EarthCompat.isEarth(level);
        BlockPos portal = pos.immutable();
        DimensionTransition.PostDimensionTransition after = dest.postDimensionTransition().then(arrived -> {
            if (fromEarth) {
                EarthCompat.rememberPortalReturn(PIRUTCOMPAT_OTHERSIDE_RETURN, level, arrived, portal);
            } else {
                arrived.getPersistentData().remove(PIRUTCOMPAT_OTHERSIDE_RETURN);
            }
        });
        cir.setReturnValue(new DimensionTransition(dest.newLevel(), dest.pos(), dest.speed(), dest.yRot(), dest.xRot(),
            dest.missingRespawnBlock(), after));
    }

    @WrapOperation(
        method = "getPortalDestination(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/portal/DimensionTransition;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;dimension()Lnet/minecraft/resources/ResourceKey;"),
        require = 0
    )
    private ResourceKey<Level> pirutcompat$treatEarthAsOverworld(
        ServerLevel level,
        Operation<ResourceKey<Level>> original
    ) {
        return EarthCompat.isEarth(level) ? Level.OVERWORLD : original.call(level);
    }
}
