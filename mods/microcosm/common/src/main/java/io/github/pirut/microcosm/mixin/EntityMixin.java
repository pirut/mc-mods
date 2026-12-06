package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The small world's ground and trees are solid to anyone small enough to stand on them; small runners raise no giant dust. */
@Mixin(Entity.class)
abstract class EntityMixin {
    @Redirect(method = "collide", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<VoxelShape> microcosm$smallWorld(Level level, Entity entity, AABB box) {
        return InPlace.shapes(entity, box, level.getEntityCollisions(entity, box));
    }

    /**
     * No sprint dust from a small player: the game kicks up bits of the normal block underfoot at their full size, each
     * many small blocks wide, so running would fill the screen with flashes of dirt or stone.
     */
    @Inject(method = "canSpawnSprintParticle", at = @At("HEAD"), cancellable = true)
    private void microcosm$noGiantDust(CallbackInfoReturnable<Boolean> info) {
        if ((Object) this instanceof net.minecraft.world.entity.LivingEntity living && living.getScale() <= InPlace.WALKS) info.setReturnValue(false);
    }
}
