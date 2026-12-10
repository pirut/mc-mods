package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Sized;
import io.github.pirut.microcosm.SmallParticles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While something small has its tick, what it throws up is as small as it is (see {@link SmallParticles}). */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    @Inject(method = "tickNonPassenger", at = @At("HEAD"))
    private void microcosm$smallThingTicks(Entity entity, CallbackInfo info) {
        float size = Sized.of(entity);
        if (size > InPlace.WALKS) {
            SmallParticles.done();
            return;
        }
        AABB box = entity.getBoundingBox();
        SmallParticles.round(size, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    @Inject(method = "tickNonPassenger", at = @At("RETURN"))
    private void microcosm$smallThingTicked(Entity entity, CallbackInfo info) {
        SmallParticles.done();
    }
}
