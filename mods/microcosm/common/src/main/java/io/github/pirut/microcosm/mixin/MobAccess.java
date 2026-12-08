package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A mob's two lists of things to do, so a small mob can be given small things to do. */
@Mixin(Mob.class)
public interface MobAccess {
    @Accessor("goalSelector")
    GoalSelector microcosm$goals();

    @Accessor("targetSelector")
    GoalSelector microcosm$targets();
}
