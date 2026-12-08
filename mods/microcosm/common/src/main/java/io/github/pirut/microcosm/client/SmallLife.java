package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.entity.animal.Salmon;
import net.minecraft.world.entity.animal.TropicalFish;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The small world is lived in. Shoals of fish swim in its seas and bees drift over its meadows by day, each the size
 * it would be to someone who belongs down there: a cod half a small block long. They are part of the scenery, as the
 * small trees are: each player's game makes its own round its player, with the game's own models, and nothing of them
 * is on the server. They keep to the water, or to the air over the ground, of the small world as it is, dug and built.
 */
public final class SmallLife {
    private SmallLife() {}

    private static final int FISH = 36, BEES = 10;
    /** How far from the player, in small blocks, they are made, and how far before they are let go. */
    private static final double NEAR = 14, REACH = 110, GONE = 170;
    private static final double SMALL = 1.0 / MicroSpace.SCALE;

    private static final class Animal {
        final Entity entity;
        final boolean swims;
        /** Where it is and was a tick ago, in small blocks. */
        double x, y, z, oldX, oldY, oldZ;
        float yaw, oldYaw, turn, pitch, oldPitch;
        double speed, climb;
        int age, life;
        /** The way it turns when something is in its way. */
        final float away;

        Animal(Entity entity, boolean swims, RandomSource random) {
            this.entity = entity;
            this.swims = swims;
            away = random.nextBoolean() ? 1 : -1;
            life = 1200 + random.nextInt(2400);
        }
    }

    private static final List<Animal> ANIMALS = new ArrayList<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static ClientLevel world;
    private static boolean broken;
    private static int fish, bees;

    /** How many fish and bees there are, for tests. */
    public static int[] counts() { return new int[] {fish, bees}; }

    /** Where the fish nearest a point of the normal world is, in blocks; null when there is none. For tests. */
    public static @Nullable double[] fishNear(double x, double y, double z) {
        Animal best = null;
        double least = Double.MAX_VALUE;
        for (Animal animal : ANIMALS) {
            if (!animal.swims) continue;
            double dx = animal.x * SMALL - x, dy = animal.y * SMALL - y, dz = animal.z * SMALL - z, far = dx * dx + dy * dy + dz * dz;
            if (far < least) {
                least = far;
                best = animal;
            }
        }
        return best == null ? null : new double[] {best.x * SMALL, best.y * SMALL, best.z * SMALL};
    }

    /** Run once a client tick. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (broken || level == null || mc.player == null || !SmallCubes.drawing()) {
            if (!ANIMALS.isEmpty()) clear();
            return;
        }
        MicroTerrain terrain = InPlace.terrain(level);
        if (terrain == null || level != world) {
            clear();
            world = level;
            if (terrain == null) return;
        }
        if (mc.isPaused()) return;
        double scale = MicroSpace.SCALE, px = mc.player.getX() * scale, py = mc.player.getEyeY() * scale, pz = mc.player.getZ() * scale;
        try {
            for (int tries = 0; tries < 3; tries++) spawn(level, terrain, px, py, pz);
            Iterator<Animal> each = ANIMALS.iterator();
            while (each.hasNext()) {
                Animal animal = each.next();
                double dx = animal.x - px, dy = animal.y - py, dz = animal.z - pz;
                if (++animal.age > animal.life || dx * dx + dy * dy + dz * dz > GONE * GONE) {
                    each.remove();
                    if (animal.swims) fish--; else bees--;
                    continue;
                }
                move(level, terrain, animal, px, py, pz);
            }
        } catch (RuntimeException failure) {
            broken = true;
            clear();
            Microcosm.LOGGER.warn("The small world's animals cannot be kept here; leaving them out", failure);
        }
    }

    private static void clear() {
        ANIMALS.clear();
        fish = bees = 0;
    }

    private static boolean water(ClientLevel level, MicroTerrain terrain, double x, double y, double z) {
        BlockState state = InPlace.block(level, terrain, Mth.floor(x), Mth.floor(y), Mth.floor(z));
        return state != null && state.getFluidState().is(FluidTags.WATER);
    }

    private static boolean air(ClientLevel level, MicroTerrain terrain, double x, double y, double z) {
        BlockState state = InPlace.block(level, terrain, Mth.floor(x), Mth.floor(y), Mth.floor(z));
        return state != null && state.isAir();
    }

    /** How many small blocks of air are under a place before ground or water, up to {@code most}; {@code most + 1} for none found. */
    private static int over(ClientLevel level, MicroTerrain terrain, double x, double y, double z, int most) {
        for (int down = 1; down <= most; down++) if (!air(level, terrain, x, y - down, z)) return down - 1;
        return most + 1;
    }

    /** Tries one spot near the player: a shoal where it is deep water, a bee where it is open air a little over the ground by day. */
    private static void spawn(ClientLevel level, MicroTerrain terrain, double px, double py, double pz) {
        double angle = RANDOM.nextDouble() * Math.PI * 2, far = NEAR + RANDOM.nextDouble() * (REACH - NEAR);
        double x = px + Math.cos(angle) * far, z = pz + Math.sin(angle) * far, y = py + (RANDOM.nextDouble() - 0.6) * 44;
        if (io.github.pirut.microcosm.Extras.FISH.on() && fish < FISH && water(level, terrain, x, y, z) && water(level, terrain, x, y + 2, z) && water(level, terrain, x, y - 1, z)) {
            int kind = RANDOM.nextInt(5), variant = RANDOM.nextInt(6) | RANDOM.nextInt(2) << 8 | RANDOM.nextInt(15) << 16 | RANDOM.nextInt(15) << 24;
            float yaw = RANDOM.nextFloat() * 360;
            int shoal = 3 + RANDOM.nextInt(5);
            for (int i = 0; i < shoal && fish < FISH; i++) {
                double fx = x + (RANDOM.nextDouble() - 0.5) * 5, fy = y + (RANDOM.nextDouble() - 0.5) * 2.5, fz = z + (RANDOM.nextDouble() - 0.5) * 5;
                if (!water(level, terrain, fx, fy, fz) || !water(level, terrain, fx, fy + 1, fz)) continue;
                Entity made = fish(level, kind, variant);
                if (made == null) return;
                Animal animal = new Animal(made, true, RANDOM);
                animal.x = animal.oldX = fx;
                animal.y = animal.oldY = fy;
                animal.z = animal.oldZ = fz;
                animal.yaw = animal.oldYaw = yaw + (RANDOM.nextFloat() - 0.5F) * 30;
                animal.speed = 0.035 + RANDOM.nextDouble() * 0.03;
                ANIMALS.add(animal);
                fish++;
            }
            return;
        }
        long time = level.getDayTime() % 24000;
        if (io.github.pirut.microcosm.Extras.BEES.on() && bees < BEES && time < 12000 && !level.isRaining() && air(level, terrain, x, y, z)) {
            int up = over(level, terrain, x, y, z, 8);
            // Over ground, not over the sea.
            if (up < 1 || up > 8 || water(level, terrain, x, y - up - 1, z)) return;
            Entity made;
            try {
                made = new Bee(EntityType.BEE, level);
            } catch (RuntimeException failure) {
                return;
            }
            Animal animal = new Animal(made, false, RANDOM);
            animal.x = animal.oldX = x;
            animal.y = animal.oldY = y;
            animal.z = animal.oldZ = z;
            animal.yaw = animal.oldYaw = RANDOM.nextFloat() * 360;
            animal.speed = 0.05 + RANDOM.nextDouble() * 0.04;
            ANIMALS.add(animal);
            bees++;
        }
    }

    private static @Nullable Entity fish(ClientLevel level, int kind, int variant) {
        try {
            // Fish out of the game's water lie flapping on their sides: these are in the small world's.
            if (kind == 0) return new Salmon(EntityType.SALMON, level) {
                @Override public boolean isInWater() { return true; }
            };
            if (kind <= 2) return new Cod(EntityType.COD, level) {
                @Override public boolean isInWater() { return true; }
            };
            TropicalFish tropical = new TropicalFish(EntityType.TROPICAL_FISH, level) {
                @Override public boolean isInWater() { return true; }
            };
            try {
                CompoundTag looks = new CompoundTag();
                looks.putInt("Variant", variant);
                tropical.readAdditionalSaveData(looks);
            } catch (RuntimeException failure) {
                // The plain one, then.
            }
            return tropical;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static void move(ClientLevel level, MicroTerrain terrain, Animal animal, double px, double py, double pz) {
        animal.oldX = animal.x;
        animal.oldY = animal.y;
        animal.oldZ = animal.z;
        animal.oldYaw = animal.yaw;
        animal.oldPitch = animal.pitch;
        animal.turn = animal.turn * 0.92F + (RANDOM.nextFloat() - 0.5F) * (animal.swims ? 1.6F : 5.0F);
        // They shy from a small player who comes close.
        double dx = animal.x - px, dy = animal.y - py, dz = animal.z - pz, near = dx * dx + dy * dy + dz * dz;
        double speed = animal.speed;
        if (animal.swims && near < 16) {
            float flee = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
            animal.yaw += Mth.wrapDegrees(flee - animal.yaw) * 0.3F;
            speed *= 2.6;
        }
        animal.yaw += animal.turn;
        animal.climb = animal.climb * 0.9 + (RANDOM.nextDouble() - 0.5) * (animal.swims ? 0.006 : 0.02);
        double sin = Mth.sin(animal.yaw * Mth.DEG_TO_RAD), cos = Mth.cos(animal.yaw * Mth.DEG_TO_RAD);
        double x = animal.x - sin * speed, z = animal.z + cos * speed, y = animal.y + animal.climb;
        // What lies a little ahead decides, so they turn before they are at the wall.
        double aheadX = animal.x - sin * 1.2, aheadZ = animal.z + cos * 1.2;
        boolean free;
        if (animal.swims) {
            free = water(level, terrain, aheadX, y, aheadZ) && water(level, terrain, x, y, z);
            if (!water(level, terrain, x, y + 1.2, z)) animal.climb = -0.02;
            else if (!water(level, terrain, x, y - 0.8, z)) animal.climb = 0.02;
        } else {
            free = air(level, terrain, aheadX, y, aheadZ) && air(level, terrain, x, y, z) && air(level, terrain, x, y + 0.7, z);
            int up = over(level, terrain, x, y, z, 7);
            if (up < 2) animal.climb = 0.03;
            else if (up > 5) animal.climb = -0.03;
        }
        if (free) {
            animal.x = x;
            animal.y = y;
            animal.z = z;
        } else {
            animal.turn = 0;
            animal.yaw += animal.away * (25 + RANDOM.nextFloat() * 30);
            // Somewhere there is no way on from: gone, and another turns up elsewhere.
            if (animal.swims ? !water(level, terrain, animal.x, animal.y, animal.z) : !air(level, terrain, animal.x, animal.y, animal.z)) animal.age = animal.life;
        }
        animal.pitch = (float) Mth.clamp(-animal.climb / Math.max(speed, 0.01) * 40, -35, 35);
        Entity entity = animal.entity;
        entity.tickCount++;
        entity.setPos(animal.x * SMALL, animal.y * SMALL, animal.z * SMALL);
        entity.xo = entity.xOld = animal.oldX * SMALL;
        entity.yo = entity.yOld = animal.oldY * SMALL;
        entity.zo = entity.zOld = animal.oldZ * SMALL;
        entity.setYRot(animal.yaw);
        entity.yRotO = animal.oldYaw;
        entity.setXRot(animal.pitch);
        entity.xRotO = animal.oldPitch;
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = living.yHeadRot = animal.yaw;
            living.yBodyRotO = living.yHeadRotO = animal.oldYaw;
            living.walkAnimation.update(1.0F, 0.4F);
        }
    }

    /**
     * Draws them. Before the small world's own cubes, so that the water, drawn last of those, is over the fish under it.
     */
    static void render(PoseStack pose, Vec3 eye, MultiBufferSource.BufferSource buffers, EntityRenderDispatcher dispatcher, float partialTick) {
        if (broken || ANIMALS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != world) return;
        dispatcher.setRenderShadow(false);
        try {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (Animal animal : ANIMALS) {
                double x = Mth.lerp(partialTick, animal.oldX, animal.x) * SMALL, y = Mth.lerp(partialTick, animal.oldY, animal.y) * SMALL,
                        z = Mth.lerp(partialTick, animal.oldZ, animal.z) * SMALL;
                if (Depths.beyond(x - eye.x - SMALL, y - eye.y - SMALL, z - eye.z - SMALL, 2 * SMALL)) continue;
                int light = LevelRenderer.getLightColor(mc.level, at.set(Mth.floor(x), Mth.floor(y), Mth.floor(z)));
                pose.pushPose();
                pose.translate(x - eye.x, y - eye.y, z - eye.z);
                pose.scale((float) SMALL, (float) SMALL, (float) SMALL);
                dispatcher.render(animal.entity, 0, 0, 0, Mth.rotLerp(partialTick, animal.oldYaw, animal.yaw), partialTick, pose, buffers, light);
                pose.popPose();
            }
            buffers.endBatch();
        } catch (RuntimeException failure) {
            broken = true;
            Microcosm.LOGGER.warn("The small world's animals cannot be drawn here; leaving them out", failure);
            try {
                buffers.endBatch();
            } catch (RuntimeException ignored) {
                // Whatever was half drawn is dropped.
            }
        } finally {
            dispatcher.setRenderShadow(true);
        }
    }
}
