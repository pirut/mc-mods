package io.github.pirut.axismundi.mixin.rules;

import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla gives every level but the Overworld an empty custom-spawner list, so {@code axismundi:world} never
 * spawned phantoms. It now runs its own phantom spawner, gated by band in {@link AxisPhantomMixin}.
 */
@Mixin(ServerLevel.class)
abstract class AxisPhantomSpawnerMixin {
    @Unique private PhantomSpawner axismundi$phantoms;

    @Inject(method = "tickCustomSpawners", at = @At("TAIL"))
    private void axismundi$tickPhantoms(boolean spawnEnemies, boolean spawnFriendlies, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (!AxisWorlds.isAxisWorld(self)) return;
        if (axismundi$phantoms == null) axismundi$phantoms = new PhantomSpawner();
        axismundi$phantoms.tick(self, spawnEnemies, spawnFriendlies);
    }
}
