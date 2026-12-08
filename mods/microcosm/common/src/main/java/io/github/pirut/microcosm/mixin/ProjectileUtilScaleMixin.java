package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.Sized;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The game lets a flying thing strike anything within a third of a block of its path. For a small arrow that is
 * thirty-eight small blocks to every side: it struck whatever stood anywhere near. The margin is as small as the thing.
 */
@Mixin(ProjectileUtil.class)
abstract class ProjectileUtilScaleMixin {
    @ModifyVariable(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
            + "Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static float microcosm$smallMargin(float margin, Level level, Entity projectile, Vec3 from, Vec3 to, AABB box, Predicate<Entity> filter, float same) {
        float size = Sized.of(projectile);
        return size < 0.999F ? margin * size : margin;
    }
}
