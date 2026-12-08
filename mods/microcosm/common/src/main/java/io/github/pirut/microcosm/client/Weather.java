package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Rain, to someone small. A raindrop is as big as their head and comes down like a thrown stone: each one is seen
 * falling, bursts where it lands, and is heard if it lands near. One that lands on the player jolts them. The game's
 * own rain, sheets of streaks as wide as a block, is not drawn for a small eye.
 */
public final class Weather {
    private Weather() {}

    private static final double SIZE = 1.0 / MicroSpace.SCALE;
    /** How far round the player drops fall, how high over them they begin, and how fast they come down, in small blocks. */
    private static final double ROUND = 44, OVER = 56, SPEED = 3.4;
    private static final int MOST = 500;
    private static final BlockState WATER = Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();

    /** One drop, in small blocks of the small world (world units times 128). */
    private static final class Drop {
        double x, y, z, oy;
        final float size;

        Drop(double x, double y, double z, float size) {
            this.x = x;
            this.y = this.oy = y;
            this.z = z;
            this.size = size;
        }
    }

    private static final List<Drop> DROPS = new ArrayList<>();
    private static ClientLevel world;
    private static int fallen, landed, onPlayer, quiet;

    /** How many drops have fallen, landed, and landed on the player, for tests. */
    public static int[] counts() { return new int[] {fallen, landed, onPlayer}; }

    /** Whether the game's own rain is left out: the eye is small. */
    public static boolean small() {
        Minecraft mc = Minecraft.getInstance();
        return io.github.pirut.microcosm.Extras.SMALL_RAIN.on() && mc.getCameraEntity() instanceof net.minecraft.world.entity.LivingEntity eye && eye.getScale() <= 0.2F;
    }

    /** Run once a client tick. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.level != world || player.getScale() > 0.2F || !io.github.pirut.microcosm.Extras.SMALL_RAIN.on()) {
            DROPS.clear();
            world = mc.level;
            return;
        }
        if (mc.isPaused()) return;
        MicroTerrain terrain = InPlace.terrain(mc.level);
        if (terrain == null) {
            DROPS.clear();
            return;
        }
        RandomSource random = mc.level.random;
        float rain = mc.level.getRainLevel(1.0F);
        if (quiet > 0) quiet--;
        if (rain > 0.2F) {
            // More of them in a storm.
            int more = Math.round(rain * (mc.level.isThundering() ? 14 : 8));
            for (int i = 0; i < more && DROPS.size() < MOST; i++) {
                double x = player.getX() + (random.nextDouble() * 2 - 1) * ROUND * SIZE, z = player.getZ() + (random.nextDouble() * 2 - 1) * ROUND * SIZE;
                // Only where the rain of the normal world comes down: not under a roof or a tree, not in a desert.
                if (!mc.level.isRainingAt(BlockPos.containing(x, player.getY() + 1, z))) continue;
                DROPS.add(new Drop(x / SIZE, player.getY() / SIZE + OVER * (0.6 + random.nextDouble() * 0.6), z / SIZE, 0.7F + random.nextFloat() * 0.6F));
                fallen++;
            }
        }
        double px = player.getX() / SIZE, py = player.getY() / SIZE, pz = player.getZ() / SIZE, tall = player.getBbHeight() / SIZE;
        for (Iterator<Drop> it = DROPS.iterator(); it.hasNext();) {
            Drop drop = it.next();
            drop.oy = drop.y;
            double to = drop.y - SPEED;
            boolean hitPlayer = Math.abs(drop.x - px) < 0.6 && Math.abs(drop.z - pz) < 0.6 && to <= py + tall && drop.y >= py;
            boolean down = hitPlayer;
            double at = hitPlayer ? py + tall : to;
            if (!down) {
                // The first small block it meets on the way down this tick: ground, a roof, a leaf, the sea.
                for (int iy = Mth.floor(drop.y); iy >= Mth.floor(to); iy--) {
                    BlockState state = InPlace.block(mc.level, terrain, Mth.floor(drop.x), iy, Mth.floor(drop.z));
                    if (state == null || state.isAir() || !state.blocksMotion() && state.getFluidState().isEmpty()) continue;
                    down = true;
                    at = iy + 1;
                    break;
                }
            }
            if (!down) {
                drop.y = to;
                if (drop.y < py - 80) it.remove();
                continue;
            }
            it.remove();
            landed++;
            SmallBits.splash(WATER, drop.x, at, drop.z, drop.size);
            double dx = drop.x - px, dz = drop.z - pz, far = Math.sqrt(dx * dx + dz * dz);
            if (hitPlayer) {
                onPlayer++;
                Ambience.jolt(0.35F);
                mc.level.playLocalSound(player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_SPLASH, SoundSource.WEATHER, 0.5F, 0.7F, false);
            } else if (far < 14 && quiet <= 0) {
                quiet = 2;
                mc.level.playLocalSound(drop.x * SIZE, at * SIZE, drop.z * SIZE, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, SoundSource.WEATHER,
                        (float) (0.9 * (1 - far / 14)) + 0.1F, 0.45F + random.nextFloat() * 0.25F, false);
            }
        }
    }

    /** Draws the drops: each a bead of water longer than it is wide, as a falling drop is. Says whether anything was drawn. */
    static boolean render(PoseStack pose, Vec3 eye, MultiBufferSource buffers, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (DROPS.isEmpty() || mc.level == null || mc.level != world) return false;
        var blocks = mc.getBlockRenderer();
        for (Drop drop : DROPS) {
            double x = drop.x * SIZE, y = Mth.lerp(partialTick, drop.oy, drop.y) * SIZE, z = drop.z * SIZE;
            float wide = (float) (drop.size * SIZE), high = wide * 1.9F;
            pose.pushPose();
            pose.translate(x - eye.x, y - eye.y, z - eye.z);
            pose.scale(wide, high, wide);
            pose.translate(-0.5, 0, -0.5);
            try {
                blocks.renderSingleBlock(WATER, pose, buffers, LevelRenderer.getLightColor(mc.level, BlockPos.containing(x, y, z)), OverlayTexture.NO_OVERLAY);
            } catch (RuntimeException ignored) {
                // Left out this frame.
            }
            pose.popPose();
        }
        return true;
    }
}
