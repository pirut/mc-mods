package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.CubicWeather;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Heavy drops and the spray where they hit. A drop travels in small blocks, one real block each after hand-off. */
public final class Weather {
    private Weather() {}

    private static final double SPEED = 3.4;
    private static final int MOST = 180, BURSTS = 5;
    private static final BlockState WATER = Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();

    private static final class Drop {
        final double x, z;
        double y, oy;
        final float size;

        Drop(double x, double y, double z, float size) {
            this.x = x;
            this.y = this.oy = y;
            this.z = z;
            this.size = size;
        }
    }

    private static final List<Drop> DROPS = new ArrayList<>();
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static ClientLevel world;
    private static LocalPlayer listener;
    private static Slots.Slot slot;
    private static int fallen, landed, onPlayer, quiet;
    private static boolean failed;

    /** How many drops have fallen, landed, and landed on the player, for tests. */
    public static int[] counts() { return new int[] {fallen, landed, onPlayer}; }

    /** Only replace vanilla sheets while shrinking in place and actually drawing drops.
     * In the real zone they supply fine background rain and snow in neighbouring cold biomes. */
    public static boolean small() {
        Minecraft mc = Minecraft.getInstance();
        return slot == null && !DROPS.isEmpty() && mc.level == world && listener != null && mc.getCameraEntity() == listener
                && listener.getScale() <= 0.2F && !Shrinking.inside(listener) && Extras.SMALL_RAIN.on();
    }

    private static double unit() { return slot == null ? 1.0 / MicroSpace.SCALE : 1; }

    static void tick(Slots.Slot here) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || mc.getCameraEntity() != player || !Extras.SMALL_RAIN.on()
                || (Shrinking.inside(player) ? here == null : player.getScale() > 0.2F)) player = null;
        if (world != mc.level || player != listener || !Objects.equals(here, slot)) {
            DROPS.clear();
            quiet = 0;
            failed = false;
            world = mc.level;
            listener = player;
            slot = here;
        }
        if (player == null || failed || mc.isPaused()) return;
        float rain = world.getRainLevel(1.0F);
        if (quiet > 0) quiet--;
        if (rain <= 0.2F && DROPS.isEmpty()) return;
        CubeWorld cubes = slot == null ? null : CubicLevel.at(world, player.getBlockX(), player.getBlockZ());
        MicroTerrain terrain = slot == null ? InPlace.terrain(world, player.getX(), player.getZ()) : null;
        if (cubes == null && terrain == null) {
            DROPS.clear();
            return;
        }

        double unit = unit(), px = player.getX() / unit, py = player.getY() / unit, pz = player.getZ() / unit;
        double head = player.getBoundingBox().maxY / unit, half = cubes == null ? 0.6 : player.getBbWidth() / 2;
        boolean exposed = cubes == null ? world.isRainingAt(player.blockPosition())
                : open(cubes, Mth.floor(px), Mth.floor(head), Mth.floor(pz))
                        && rains(cubes, Mth.floor(px), Mth.floor(head), Mth.floor(pz));
        RandomSource random = world.random;
        int more = rain <= 0.2F ? 0 : Math.round(rain * (world.isThundering() ? 14 : 8));
        for (int i = 0; i < more && DROPS.size() < MOST; i++) {
            // Keep a few impacts close enough to see and hear, even at the edge of a storm.
            double radius = random.nextInt(5) == 0 ? 9 : 40;
            double x = px + (random.nextDouble() * 2 - 1) * radius, z = pz + (random.nextDouble() * 2 - 1) * radius;
            double y = py + 26 + random.nextDouble() * 18;
            if (cubes != null) {
                int bx = Mth.floor(x), bz = Mth.floor(z);
                if (!open(cubes, bx, Mth.floor(y), bz) || !rains(cubes, bx, Mth.floor(head), bz)) continue;
            } else if (!world.isRainingAt(BlockPos.containing(x * unit, player.getY() + 1, z * unit))) continue;
            DROPS.add(new Drop(x, y, z, 0.7F + random.nextFloat() * 0.6F));
            fallen++;
        }
        int bursts = 0;
        for (Iterator<Drop> it = DROPS.iterator(); it.hasNext();) {
            Drop drop = it.next();
            double dx = drop.x - px, dz = drop.z - pz, to = drop.y - SPEED;
            if (Math.abs(dx) > 56 || Math.abs(dz) > 56 || to < py - 56 || to > py + 64
                    || cubes != null && cubes.skyTop(Mth.floor(drop.x), Mth.floor(drop.z)) > Mth.floor(drop.y)) {
                it.remove();
                continue;
            }
            double at = RainPath.first(drop.y, to, y -> surface(cubes, terrain, drop, y));
            if (Double.isNaN(at)) {
                it.remove();
                continue;
            }
            boolean hit = exposed && !player.isSpectator() && Math.abs(dx) < half && Math.abs(dz) < half
                    && RainPath.hits(drop.y, to, head, at);
            if (hit) at = head;
            if (at == RainPath.CLEAR) {
                drop.oy = drop.y;
                drop.y = to;
                continue;
            }
            it.remove();
            landed++;
            double dy = at - py, far = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (far < 32 && bursts < BURSTS) {
                bursts++;
                if (cubes == null) SmallBits.splash(WATER, drop.x, at, drop.z, drop.size);
                else for (int i = 0; i < 5; i++) {
                    world.addParticle(ParticleTypes.SPLASH, drop.x, at + 0.05, drop.z,
                            (random.nextDouble() - 0.5) * 0.32, 0, (random.nextDouble() - 0.5) * 0.32);
                }
            }
            if (hit) {
                onPlayer++;
                Ambience.jolt(0.35F);
                if (quiet == 0) world.playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.PLAYER_SPLASH, SoundSource.WEATHER, 0.5F, 0.7F, false);
                quiet = 4;
            } else if (exposed && far < 14 && quiet == 0) {
                quiet = 3;
                world.playLocalSound(drop.x * unit, at * unit, drop.z * unit, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER,
                        SoundSource.WEATHER, (float) (0.65 * (1 - far / 14)), 0.45F + random.nextFloat() * 0.25F, false);
            }
        }
    }

    /** Ask the local cube, not a vanilla carrier chunk or the unloaded normal world. */
    private static boolean rains(CubeWorld cubes, int x, int y, int z) {
        var holder = cubes.getNoiseBiome(x >> 2, y >> 2, z >> 2);
        if (holder == null) return false;
        Biome biome = holder.value();
        return CubicWeather.precipitation(world, biome, biome.getPrecipitationAt(POS.set(x, y, z))) == Biome.Precipitation.RAIN;
    }

    /** Sky tops account for distant roofs. Check nearby transparent roofs as well, including glass. */
    private static boolean open(CubeWorld cubes, int x, int y, int z) {
        if (cubes.columnTops(x >> 4, z >> 4) == null || cubes.skyTop(x, z) >= y || !cubes.isLoaded(POS.set(x, y, z))) return false;
        for (int i = 0; i < 64; i++) {
            POS.set(x, y + i, z);
            if (!cubes.isLoaded(POS)) break;
            BlockState state = cubes.getBlockState(POS);
            if (!state.isAir() && (!state.getFluidState().isEmpty() || !state.getCollisionShape(world, POS).isEmpty())) return false;
        }
        return true;
    }

    private static double surface(CubeWorld cubes, MicroTerrain terrain, Drop drop, int y) {
        if (cubes == null) {
            BlockState state = InPlace.block(world, terrain, MicroSpace.wrap(drop.x), y, MicroSpace.wrap(drop.z));
            return state != null && (state.blocksMotion() || !state.getFluidState().isEmpty()) ? y + 1 : RainPath.CLEAR;
        }
        POS.set(Mth.floor(drop.x), y, Mth.floor(drop.z));
        if (!cubes.isLoaded(POS)) return Double.NaN;
        BlockState state = cubes.getBlockState(POS);
        if (state.isAir()) return RainPath.CLEAR;
        var shape = state.getCollisionShape(world, POS);
        // VoxelShape uses the two axes after Y in cyclic order, Z then X.
        double top = shape.max(Direction.Axis.Y, drop.z - POS.getZ(), drop.x - POS.getX());
        if (!state.getFluidState().isEmpty()) top = Math.max(top, state.getFluidState().getHeight(world, POS));
        return y + top;
    }

    static boolean render(PoseStack pose, Vec3 eye, MultiBufferSource buffers, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (DROPS.isEmpty() || mc.level != world || mc.getCameraEntity() != listener || listener == null
                || Shrinking.inside(listener) != (slot != null)) return false;
        var blocks = mc.getBlockRenderer();
        double unit = unit();
        boolean drew = false;
        for (Drop drop : DROPS) {
            double x = drop.x * unit, y = Mth.lerp(partialTick, drop.oy, drop.y) * unit, z = drop.z * unit;
            float wide = (float) (drop.size * unit), high = wide * 1.9F;
            // The drop rises from y and is taller than it is wide. Enclose it in a cube for the near pass.
            if (Depths.beyond(x - eye.x - high / 2, y - eye.y, z - eye.z - high / 2, high)) continue;
            pose.pushPose();
            pose.translate(x - eye.x, y - eye.y, z - eye.z);
            pose.scale(wide, high, wide);
            pose.translate(-0.5, 0, -0.5);
            try {
                int light = slot == null ? SmallLight.at(world, x, y, z) : LevelRenderer.getLightColor(world, POS.set(x, y, z));
                blocks.renderSingleBlock(WATER, pose, buffers, light, OverlayTexture.NO_OVERLAY);
                drew = true;
            } catch (RuntimeException failure) {
                failed = true;
                DROPS.clear();
                Microcosm.LOGGER.warn("Could not draw large raindrops, keeping vanilla precipitation", failure);
                break;
            } finally {
                pose.popPose();
            }
        }
        return drew;
    }
}
