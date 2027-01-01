package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.BigBlock;
import java.util.EnumSet;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** What a Skarn does, most urgent first: fight whoever it is angry at, wreck works within reach, march on. */
final class SkarnGoals {
    /** Walking somewhere, noticing when it isn't getting anywhere, and breaking through what is in the way. */
    private abstract static class Walk extends Goal {
        final SkarnEntity mob;
        private int repath, checkIn;
        int stuck;
        private double lastX, lastZ;

        Walk(SkarnEntity mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            repath = 0;
            stuck = 0;
            checkIn = 20;
            lastX = mob.getX();
            lastZ = mob.getZ();
        }

        @Override
        public void stop() {
            mob.getNavigation().stop();
        }

        /** One tick of walking to a place. */
        void walk(double x, double y, double z, double speed) {
            if (mob.striking()) {
                checkIn = 20;
                lastX = mob.getX();
                lastZ = mob.getZ();
                return;
            }
            if (mob.ploughs()) {
                mob.getMoveControl().setWantedPosition(x, mob.getY(), z, speed);
                mob.getLookControl().setLookAt(x, mob.getEyeY(), z);
            } else if (--repath <= 0) {
                repath = 16 + mob.getRandom().nextInt(10);
                if (!mob.getNavigation().moveTo(x, y, z, speed)) stuck++;
            }
            if (--checkIn > 0) return;
            checkIn = 20;
            double dx = mob.getX() - lastX, dz = mob.getZ() - lastZ;
            lastX = mob.getX();
            lastZ = mob.getZ();
            if (dx * dx + dz * dz > 0.5) {
                stuck = 0;
                return;
            }
            stuck++;
            if (!mob.ploughs() && stuck < 2) return;
            if (mob.readyToStrike() && mob.level() instanceof ServerLevel level && BlockWounds.allowed(level)) {
                BlockPos wall = mob.inTheWay(x, z);
                if (wall != null) {
                    mob.beginStrike(wall);
                    return;
                }
            }
            if (stuck >= 4) {
                // Caught on a corner: a step to one side, then try again
                double a = mob.getRandom().nextDouble() * Mth.TWO_PI;
                mob.getNavigation().moveTo(mob.getX() + Math.cos(a) * 4, mob.getY(), mob.getZ() + Math.sin(a) * 4, speed);
                mob.getJumpControl().jump();
                repath = 30;
            }
        }
    }

    /** Against a creature: get close, strike, step back into it. */
    static final class Fight extends Walk {
        Fight(SkarnEntity mob) {
            super(mob);
        }

        @Override
        public boolean canUse() {
            LivingEntity t = mob.getTarget();
            return t != null && t.isAlive() && mob.canAttack(t);
        }

        @Override
        public boolean canContinueToUse() {
            return canUse() || mob.striking();
        }

        @Override
        public void tick() {
            LivingEntity t = mob.getTarget();
            if (t == null) return;
            mob.getLookControl().setLookAt(t, 30, 30);
            boolean sees = mob.getSensing().hasLineOfSight(t);
            if (mob.readyToStrike() && sees && mob.inReach(t.getBoundingBox())) {
                mob.beginStrike(null);
                return;
            }
            if (sees && SkarnEntity.gap(mob.getBoundingBox(), t.getBoundingBox()) <= mob.closeTo()) {
                if (!mob.striking()) mob.getNavigation().stop();
                return;
            }
            walk(t.getX(), t.getY(), t.getZ(), 1.15);
        }
    }

    /** Against what players built: the nearest machine, belt, post, turret or wall. */
    static final class Wreck extends Walk {
        @Nullable
        private BlockPos aim;
        private int lookIn, patience;

        Wreck(SkarnEntity mob) {
            super(mob);
        }

        @Override
        public boolean canUse() {
            if (--lookIn > 0) return false;
            lookIn = reducedTickDelay(30 + mob.getRandom().nextInt(20));
            if (!(mob.level() instanceof ServerLevel level) || !BlockWounds.allowed(level)) return false;
            aim = find(level);
            return aim != null;
        }

        @Override
        public boolean canContinueToUse() {
            if (mob.striking()) return true;
            return aim != null && patience > 0 && BlockWounds.isWorks(mob.level(), aim, mob.level().getBlockState(aim));
        }

        @Override
        public void start() {
            super.start();
            patience = 400;
        }

        @Override
        public void stop() {
            super.stop();
            // Straight on to the next one if this fell; a pause if it couldn't be reached
            lookIn = patience > 0 ? 0 : reducedTickDelay(160);
            aim = null;
        }

        @Override
        public void tick() {
            patience--;
            if (aim == null || mob.striking()) return;
            AABB box = new AABB(aim);
            if (mob.inReach(box)) {
                mob.getNavigation().stop();
                mob.face(box.getCenter(), 20);
                if (mob.readyToStrike()) {
                    patience = 400;
                    mob.beginStrike(aim);
                }
                return;
            }
            walk(aim.getX() + 0.5, aim.getY(), aim.getZ() + 0.5, 1);
        }

        @Nullable
        private BlockPos find(ServerLevel level) {
            int r = switch (mob.kind()) {
                case CHIPPER, RAM -> 7;
                case LOBBER -> 13;
                case MONOLITH -> 10;
            };
            BlockPos at = mob.blockPosition(), best = null;
            double bestScore = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, -3, -r), at.offset(r, 4, r))) {
                BlockState s = level.getBlockState(p);
                if (s.isAir() || !BlockWounds.isWorks(level, p, s)) continue;
                double score = Math.sqrt(p.distSqr(at)) + mob.getRandom().nextDouble() * 2;
                // A turret shoots back; a wall is only worth it if there is nothing behind it
                if (s.getBlock() instanceof TurretBlock || level.getBlockState(BigBlock.resolve(level, p)).getBlock() instanceof TurretBlock) score -= 6;
                else if (s.getBlock() instanceof BulwarkBlock) score += 7;
                if (score >= bestScore) continue;
                bestScore = score;
                best = p.immutable();
            }
            return best;
        }
    }

    /** Towards the noise, in stretches short enough for a path to be found. */
    static final class March extends Walk {
        private static final int STRETCH = 16, THERE = 5;

        March(SkarnEntity mob) {
            super(mob);
        }

        @Override
        public boolean canUse() {
            return mob.march() != null;
        }

        @Override
        public void tick() {
            BlockPos to = mob.march();
            if (to == null) return;
            double dx = to.getX() + 0.5 - mob.getX(), dz = to.getZ() + 0.5 - mob.getZ(), d = Math.sqrt(dx * dx + dz * dz);
            if (d < THERE + mob.getBbWidth()) {
                mob.arrived();
                return;
            }
            double x = mob.getX() + dx, y = to.getY(), z = mob.getZ() + dz;
            if (d > STRETCH) {
                x = mob.getX() + dx / d * STRETCH;
                z = mob.getZ() + dz / d * STRETCH;
                int bx = Mth.floor(x), bz = Mth.floor(z);
                if (!mob.level().hasChunk(bx >> 4, bz >> 4)) return;
                y = mob.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            }
            walk(x, y, z, 1);
        }
    }

    private SkarnGoals() {}
}
