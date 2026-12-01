package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes {@code axismundi:world}'s {@link DerivedLevelData#setSpawn} write through to the wrapped
 * overworld {@link ServerLevelData} instead of silently dropping updates, so {@code /setworldspawn}
 * and mod calls to {@code ServerLevel.setDefaultSpawnPos} / {@code WritableLevelData.setSpawn}
 * persist to {@code level.dat} and update compasses, first login, and respawn.
 */
@Mixin(DerivedLevelData.class)
abstract class AxisDerivedLevelDataMixin {
    @Shadow @Final private ServerLevelData wrapped;

    @Inject(method = "setSpawn", at = @At("HEAD"))
    private void axismundi$forwardAxisSetSpawn(BlockPos spawnPoint, float spawnAngle, CallbackInfo ci) {
        if (AxisWorlds.isAxisLevelData((DerivedLevelData) (Object) this)) {
            this.wrapped.setSpawn(spawnPoint, spawnAngle);
        }
    }
}
