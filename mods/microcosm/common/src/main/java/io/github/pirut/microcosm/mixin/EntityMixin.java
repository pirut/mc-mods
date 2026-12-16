package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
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

    @Unique private float microcosm$walked, microcosm$moved;

    @Inject(method = "move", at = @At("HEAD"))
    private void microcosm$beforeMove(net.minecraft.world.entity.MoverType type, net.minecraft.world.phys.Vec3 by, CallbackInfo info) {
        Entity self = (Entity) (Object) this;
        microcosm$walked = self.walkDist;
        microcosm$moved = self.moveDist;
    }

    /**
     * Footsteps and the bob of the view go by how far a player has walked, counted in full-size blocks: a small player
     * would hear a step every hundred small blocks and the view would never bob. Counted in their own size instead.
     */
    @Inject(method = "move", at = @At("RETURN"))
    private void microcosm$smallSteps(net.minecraft.world.entity.MoverType type, net.minecraft.world.phys.Vec3 by, CallbackInfo info) {
        if (!((Object) this instanceof net.minecraft.world.entity.player.Player player)) return;
        float scale = player.getScale();
        if (scale >= 0.999F) return;
        float more = 1.0F / Math.max(scale, 1.0E-3F) - 1.0F;
        player.walkDist += (player.walkDist - microcosm$walked) * more;
        player.moveDist += (player.moveDist - microcosm$moved) * more;
    }
}
