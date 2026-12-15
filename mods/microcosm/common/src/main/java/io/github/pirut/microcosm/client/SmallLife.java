package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.client.WildlifeHabitat.Cell;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.entity.animal.Salmon;
import net.minecraft.world.entity.animal.TropicalFish;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Client-only models, never added to the level. All motion and sampling use small blocks. */
public final class SmallLife {
    private SmallLife() {}

    private static final int FISH = 16, BEES = 6;
    private static final double GONE = 40;
    private static final RandomSource RANDOM = RandomSource.create();
    private static final List<Animal> ANIMALS = new ArrayList<>();
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static Habitat habitat;
    private static boolean broken;
    private static int fish, bees;

    private record Habitat(ClientLevel level, Entity player, Slots.Slot slot, CubeWorld cubes, MicroTerrain terrain)
            implements WildlifeHabitat {
        double unit() { return slot == null ? 1.0 / MicroSpace.SCALE : 1; }

        boolean matches(@Nullable Habitat other) {
            return other != null && player == other.player && equals(other);
        }

        boolean sunlit(Vec3 flower) {
            if (slot == null) {
                double scale = unit();
                return LightTexture.sky(SmallLight.at(level, flower.x * scale, (flower.y + 1) * scale, flower.z * scale)) >= 9;
            }
            POS.set(flower.x, flower.y, flower.z);
            return cubes.isLoaded(POS) && cubes.getBrightness(LightLayer.SKY, POS) >= 9;
        }

        @Override public Cell at(int x, int y, int z) {
            BlockState state;
            if (slot == null) {
                state = InPlace.block(level, terrain, x, y, z);
                if (state == null) return Cell.BLOCKED;
            } else {
                if (Slots.indexAt(x, z) != slot.index() || CubicLevel.at(level, x, z) != cubes
                        || !cubes.isLoaded(POS.set(x, y, z))) return Cell.BLOCKED;
                state = cubes.getBlockState(POS);
            }
            if (state.isAir()) return Cell.AIR;
            // A waterlogged fence or a shallow stream cannot hold a fish.
            if (state.is(Blocks.WATER) && state.getFluidState().isSource()) return Cell.WATER;
            if (state.is(BlockTags.SMALL_FLOWERS) && !state.is(Blocks.WITHER_ROSE)) return Cell.FLOWER;
            if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.MOSS_BLOCK)
                    || state.is(Blocks.MUD) || state.is(Blocks.LILY_PAD) || state.is(Blocks.FERN)) return Cell.GREEN;
            return Cell.BLOCKED;
        }
    }

    private static @Nullable Habitat current(Minecraft mc) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null || player.level() != level || mc.getCameraEntity() != player) return null;
        if (Shrinking.inside(player)) {
            int x = player.getBlockX(), z = player.getBlockZ();
            Slots.Slot slot = Slots.CLIENT.atReal(x, z);
            CubeWorld cubes = CubicLevel.at(level, x, z);
            if (slot == null || cubes == null || !cubes.isLoaded(player.blockPosition())) return null;
            return new Habitat(level, player, slot, cubes, null);
        }
        // Wrapped small-block coordinates need the terrain view nearest the player.
        MicroTerrain terrain = SmallCubes.drawing() ? InPlace.terrain(level, player.getX(), player.getZ()) : null;
        return terrain == null ? null : new Habitat(level, player, null, null, terrain);
    }

    /** TinyLens runs after us on both loaders. Its particles use real blocks only. */
    static @Nullable WildlifeHabitat loaded() {
        return habitat != null && habitat.slot != null ? habitat : null;
    }

    private static final class Animal {
        final Entity entity;
        final boolean swims;
        final int life = 1200 + RANDOM.nextInt(1200);
        final float away = RANDOM.nextBoolean() ? 1 : -1;
        double x, y, z, oldX, oldY, oldZ;
        float yaw, oldYaw, pitch, oldPitch;
        double speed, phase;
        int age, blocked, visit;
        Vec3 flower;

        Animal(Entity entity, boolean swims, double x, double y, double z, float yaw) {
            this.entity = entity;
            entity.tickCount = RANDOM.nextInt(40); // Stagger tail beats within a school.
            this.swims = swims;
            this.x = oldX = x;
            this.y = oldY = y;
            this.z = oldZ = z;
            this.yaw = oldYaw = yaw;
        }
    }

    /** How many fish and bees there are, for tests. */
    public static int[] counts() { return new int[] {fish, bees}; }

    /** Nearest fish in client world coordinates; null when there is none. For tests. */
    public static @Nullable double[] fishNear(double x, double y, double z) {
        if (habitat == null) return null;
        double unit = habitat.unit();
        Animal best = null;
        double least = Double.MAX_VALUE;
        for (Animal animal : ANIMALS) {
            if (!animal.swims) continue;
            double dx = animal.x * unit - x, dy = animal.y * unit - y, dz = animal.z * unit - z, far = dx * dx + dy * dy + dz * dz;
            if (far < least) {
                least = far;
                best = animal;
            }
        }
        return best == null ? null : new double[] {best.x * unit, best.y * unit, best.z * unit};
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        Habitat here = current(mc);
        if (habitat == null && here == null) return;
        if (habitat == null || !habitat.matches(here)) {
            clear();
            habitat = here;
            broken = false;
        }
        if (habitat == null || broken || mc.isPaused()) return;
        boolean swim = Extras.FISH.on();
        boolean fly = Extras.BEES.on() && WildlifeHabitat.daylight(mc.level.getDayTime()) && !mc.level.isRaining();
        double unit = habitat.unit();
        double px = mc.player.getX() / unit, py = mc.player.getEyeY() / unit, pz = mc.player.getZ() / unit;
        try {
            // At most one school and three short flower columns per tick.
            if (swim && fish < FISH) school(px, py, pz);
            for (int i = 0; fly && bees < BEES && i < 3; i++) bee(px, py, pz);
            for (Iterator<Animal> each = ANIMALS.iterator(); each.hasNext();) {
                Animal animal = each.next();
                double dx = animal.x - px, dy = animal.y - py, dz = animal.z - pz;
                double near = dx * dx + dy * dy + dz * dz;
                if (!(animal.swims ? swim : fly) || ++animal.age > animal.life || near > GONE * GONE
                        || !move(animal, dx, dz, near)) {
                    each.remove();
                    if (animal.swims) fish--; else bees--;
                }
            }
        } catch (RuntimeException failure) {
            broken = true;
            clear();
            Microcosm.LOGGER.warn("Could not update the small world's wildlife", failure);
        }
    }

    private static void clear() {
        ANIMALS.clear();
        fish = bees = 0;
    }

    private static void school(double px, double py, double pz) {
        double angle = RANDOM.nextDouble() * Math.PI * 2, far = 5 + RANDOM.nextDouble() * 16;
        double x = px + Math.cos(angle) * far, z = pz + Math.sin(angle) * far, y = py + 2 - RANDOM.nextDouble() * 10;
        if (habitat.at(MicroSpace.wrap(x), Mth.floor(y), MicroSpace.wrap(z)) != Cell.WATER) return;
        int kind = RANDOM.nextInt(5);
        int variant = RANDOM.nextInt(2) | RANDOM.nextInt(6) << 8 | RANDOM.nextInt(15) << 16 | RANDOM.nextInt(15) << 24;
        float yaw = RANDOM.nextFloat() * 360;
        double phase = RANDOM.nextDouble() * Math.PI * 2, speed = 0.04 + RANDOM.nextDouble() * 0.02;
        double sin = Mth.sin(yaw * Mth.DEG_TO_RAD), cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        int size = 3 + RANDOM.nextInt(3);
        for (int i = 0; i < size && fish < FISH; i++) {
            // A loose chevron. Schoolmates share the same rolling turn and pace.
            double back = ((i + 1) / 2) * 1.55, side = ((i + 1) / 2) * (i % 2 == 0 ? 1.0 : -1.0);
            double fx = x + back * sin + side * cos, fz = z - back * cos + side * sin;
            double fy = i == 0 ? y : y + RANDOM.nextDouble() - 0.5;
            if (!habitat.clear(Cell.WATER, fx, fy, fz, 0, 0, 0)) continue;
            Entity made = fish(habitat.level, kind, variant);
            if (made == null) return;
            Animal animal = new Animal(made, true, fx, fy, fz, yaw);
            animal.phase = phase;
            animal.speed = speed;
            ANIMALS.add(animal);
            fish++;
        }
    }

    private static @Nullable Vec3 bloom(double px, double py, double pz, double radius) {
        double angle = RANDOM.nextDouble() * Math.PI * 2;
        double x = Math.floor(px + Math.cos(angle) * radius) + 0.5, z = Math.floor(pz + Math.sin(angle) * radius) + 0.5;
        int h = habitat.flower(MicroSpace.wrap(x), Mth.floor(py), MicroSpace.wrap(z));
        if (h == Integer.MIN_VALUE) return null;
        Vec3 flower = new Vec3(x, h, z);
        for (Animal animal : ANIMALS) if (flower.equals(animal.flower)) return null;
        return habitat.sunlit(flower) ? flower : null;
    }

    private static void bee(double px, double py, double pz) {
        Vec3 flower = bloom(px, py, pz, 4 + RANDOM.nextDouble() * 15);
        if (flower == null || !habitat.clear(Cell.AIR, flower.x, flower.y + 2, flower.z, 0, 0, 0)) return;
        Animal bee = new Animal(new Bee(EntityType.BEE, habitat.level), false, flower.x, flower.y + 2, flower.z, RANDOM.nextFloat() * 360);
        bee.flower = flower;
        bee.phase = RANDOM.nextDouble() * Math.PI * 2;
        bee.speed = 0.055 + RANDOM.nextDouble() * 0.018;
        ANIMALS.add(bee);
        bees++;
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

    private static boolean move(Animal animal, double dx, double dz, double near) {
        animal.oldX = animal.x;
        animal.oldY = animal.y;
        animal.oldZ = animal.z;
        animal.oldYaw = animal.yaw;
        animal.oldPitch = animal.pitch;
        boolean alive = animal.swims ? swim(animal, dx, dz, near) : visit(animal);
        if (!alive) return false;
        animal.pitch = (float) Math.clamp((animal.oldY - animal.y) * 360, -18, 18);
        double unit = habitat.unit();
        Entity entity = animal.entity;
        entity.tickCount++;
        entity.setPos(animal.x * unit, animal.y * unit, animal.z * unit);
        entity.xo = entity.xOld = animal.oldX * unit;
        entity.yo = entity.yOld = animal.oldY * unit;
        entity.zo = entity.zOld = animal.oldZ * unit;
        entity.setYRot(animal.yaw);
        entity.yRotO = animal.oldYaw;
        entity.setXRot(animal.pitch);
        entity.xRotO = animal.oldPitch;
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = living.yHeadRot = animal.yaw;
            living.yBodyRotO = living.yHeadRotO = animal.oldYaw;
            living.walkAnimation.update(0.55F, 0.4F);
        }
        return true;
    }

    private static boolean swim(Animal a, double dx, double dz, double near) {
        double wave = a.phase + a.age * 0.023;
        double speed = a.speed;
        if (a.blocked > 0) a.yaw += a.away * 9;
        else if (near < 9) {
            float flee = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
            a.yaw += Math.clamp(Mth.wrapDegrees(flee - a.yaw), -7F, 7F);
            speed *= 1.7;
        } else a.yaw += (float) (Math.sin(wave) * 0.9);
        double x = -Mth.sin(a.yaw * Mth.DEG_TO_RAD) * speed, z = Mth.cos(a.yaw * Mth.DEG_TO_RAD) * speed;
        double y = Math.sin(wave * 1.7) * 0.008;
        if (!habitat.clear(Cell.WATER, a.x, a.y, a.z, x, y, z)) {
            if (!habitat.clear(Cell.WATER, a.x, a.y, a.z, x, 0, z)) {
                return ++a.blocked < 45 && habitat.clear(Cell.WATER, a.x, a.y, a.z, 0, 0, 0);
            }
            y = 0;
        }
        a.blocked = 0;
        a.x += x;
        a.y += y;
        a.z += z;
        return true;
    }

    private static boolean visit(Animal a) {
        if (habitat.at(MicroSpace.wrap(a.flower.x), (int) a.flower.y, MicroSpace.wrap(a.flower.z)) != Cell.FLOWER
                || !habitat.sunlit(a.flower)) return false;
        // Linger at the flower, then test one nearby column every few ticks for the next visit.
        if (a.visit >= 50 && a.age % 4 == 0) {
            Vec3 next = bloom(a.x, a.y, a.z, 2 + RANDOM.nextDouble() * 5);
            if (next != null) {
                a.flower = next;
                a.visit = 0;
            }
        }
        double wave = a.phase + a.age * 0.09;
        double dx = a.flower.x - a.x, dz = a.flower.z - a.z, distance = Math.hypot(dx, dz);
        if (distance < 0.45) a.visit++;
        else {
            float toward = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
            a.yaw += Math.clamp(Mth.wrapDegrees(toward - a.yaw), -8F, 8F);
        }
        // Rise between flowers and ease down to hover at petal height.
        double target = a.flower.y + 1.14 + Math.min(1.2, distance * 0.5) + Math.sin(wave) * 0.1;
        double y = Math.clamp((target - a.y) * 0.1, -0.045, 0.055);
        double factor = Math.min(0.08, a.speed / Math.max(0.1, distance));
        double x = (dx + 0.12 * Math.cos(wave)) * factor, z = (dz + 0.12 * Math.sin(wave)) * factor;
        if (!habitat.clear(Cell.AIR, a.x, a.y, a.z, x, y, z)) {
            if (++a.blocked > 45 || !habitat.clear(Cell.AIR, a.x, a.y, a.z, 0, 0.05, 0)) return false;
            a.y += 0.05;
        } else {
            a.blocked = 0;
            a.x += x;
            a.y += y;
            a.z += z;
        }
        return true;
    }

    /**
     * Draws them. Before the small world's own cubes, so that the water, drawn last of those, is over the fish under it.
     */
    static void render(PoseStack pose, Vec3 eye, MultiBufferSource.BufferSource buffers, EntityRenderDispatcher dispatcher, float partialTick) {
        if (broken || ANIMALS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!habitat.matches(current(mc))) return;
        double unit = habitat.unit();
        try {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (Animal animal : ANIMALS) {
                double x = Mth.lerp(partialTick, animal.oldX, animal.x) * unit, y = Mth.lerp(partialTick, animal.oldY, animal.y) * unit,
                        z = Mth.lerp(partialTick, animal.oldZ, animal.z) * unit;
                if (Depths.beyond(x - eye.x - unit, y - eye.y - unit, z - eye.z - unit, 2 * unit)) continue;
                if (habitat.cubes != null && !habitat.cubes.isLoaded(at.set(x, y, z))) continue;
                int light = habitat.cubes == null ? SmallLight.at(mc.level, x, y, z) : LevelRenderer.getLightColor(mc.level, at);
                pose.pushPose();
                try {
                    pose.translate(x - eye.x, y - eye.y, z - eye.z);
                    pose.scale((float) unit, (float) unit, (float) unit);
                    // Draw just the model. The dispatcher would add world shadows and debug hitboxes.
                    dispatcher.getRenderer(animal.entity).render(animal.entity, Mth.rotLerp(partialTick, animal.oldYaw, animal.yaw),
                            partialTick, pose, buffers, light);
                } finally {
                    pose.popPose();
                }
            }
            buffers.endBatch();
        } catch (RuntimeException failure) {
            broken = true;
            clear();
            Microcosm.LOGGER.warn("The small world's animals cannot be drawn here; leaving them out", failure);
            try {
                buffers.endBatch();
            } catch (RuntimeException ignored) {
                // Whatever was half drawn is dropped.
            }
        }
    }
}
