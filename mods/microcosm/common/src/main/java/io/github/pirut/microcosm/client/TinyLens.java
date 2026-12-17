package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Microcosm;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The eye of a small player. Standing in the small world looks like standing in the game's own, only with big things far
 * off; what tells a watcher that the one seeing is tiny is how a tiny camera sees. So a small eye sees as the cameras
 * of films about small people do:
 *
 * <ul>
 * <li>close up it is sharp, and the giant world behind goes soft, as through a macro lens (what is looked at is brought
 * into focus);
 * <li>its view is wide, so that what is near stands tall and runs out of the top of the picture;
 * <li>there is air between it and big things: they pale with distance, and loom;
 * <li>motes of dust drift past it, as big as its hand;
 * <li>and, for who wants it, the edges of the picture bend and darken as a lens's do.
 * </ul>
 *
 * Each is its own switch in {@link Extras}, and all of them come on as the player shrinks and go as they grow. Only
 * seen: nothing here changes what can be reached or done.
 */
public final class TinyLens {
    private TinyLens() {}

    private static final ResourceLocation CHAIN = ResourceLocation.fromNamespaceAndPath(Microcosm.MOD_ID, "shaders/post/tiny_lens.json");

    private static PostChain chain;
    private static boolean broken;
    private static int width, height;
    /** The depth terms of the projection the world is drawn with this frame. */
    private static float depthA, depthB;
    /** How far off the picture is sharp, in own blocks, a tick ago and now. */
    private static double sharp = LensMath.SHARP, oldSharp = LensMath.SHARP;
    private static double giantHit = Double.NaN;
    private static int ticks, drawn;
    private static final RandomSource RANDOM = RandomSource.create();
    private static final List<Particle> MOTES = new ArrayList<>();
    private static WildlifeHabitat moteHabitat;
    private static boolean night;
    /** Set by tests to see the same view without the lens. */
    public static volatile boolean shut;

    /** Whether this one is small: shrunk where they stand, or moved into the small world. */
    public static boolean tiny(LivingEntity entity) {
        return moved(entity) || entity.getScale() <= InPlace.WALKS;
    }

    /** Whether this one has been moved into the small world, where they are full size among small blocks. */
    private static boolean moved(Entity entity) {
        return io.github.pirut.microcosm.Shrinking.inside(entity);
    }

    /** How small the eye the game is seen through is, 0 to 1. */
    public static float smallness() {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getCameraEntity() instanceof LivingEntity eye) || mc.level == null) return 0;
        return LensMath.smallness(eye.getScale(), moved(eye));
    }

    /** How long one of the eye's own blocks is, in the game's blocks. */
    private static double own(LivingEntity eye) {
        return moved(eye) ? 1 : Math.clamp(eye.getScale(), 1.0 / LensMath.SMALLEST, 1.0);
    }

    /** The width of the world's view, for the game's own. */
    public static double fov(double fov) {
        if (shut || !Extras.WIDE_LENS.on()) return fov;
        float smallness = smallness();
        return smallness <= 0 ? fov : LensMath.fov(fov, smallness);
    }

    /** The projection the game draws with: its depth terms tell how far off each point of the picture is. */
    public static void projected(Matrix4f projection) {
        depthA = projection.m22();
        depthB = projection.m32();
    }

    /** Run once a client tick. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        motes(mc);
        oldSharp = sharp;
        if (mc.level == null || !(mc.getCameraEntity() instanceof LivingEntity eye) || smallness() <= 0) {
            sharp = oldSharp = LensMath.SHARP;
            giantHit = Double.NaN;
            return;
        }
        if (mc.isPaused()) return;
        giantHit = Double.NaN;
        double own = own(eye), looked = Double.NaN;
        try {
            Vec3 from = eye.getEyePosition(), look = eye.getViewVector(1.0F);
            Vec3 to = from.add(look.scale(LensMath.FOCUS_REACH * own));
            HitResult hit = mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, eye));
            if (hit.getType() != HitResult.Type.MISS) looked = hit.getLocation().distanceTo(from) / own;
            if (!shut && !broken && Extras.MACRO_FOCUS.on() && moved(eye)) {
                double far = depthA < -1 ? depthB / (1.0 + depthA) : LensMath.HAZE_FULL;
                double distance = GiantsClient.focus(mc, eye, from, look, Math.min(far, LensMath.HAZE_FULL));
                if (LensMath.giantFirst(looked, distance) && (distance <= LensMath.FOCUS_REACH
                        || clearBeyond(mc, to, from.add(look.scale(distance))))) giantHit = distance;
            }
        } catch (RuntimeException failure) {
            // Focused as if on nothing near.
        }
        sharp = LensMath.refocus(sharp, LensMath.sharpTo(looked, giantHit));
    }

    /** Beyond the outline trace, skip empty space a section at a time. A potentially obstructed
     * loaded section keeps the ordinary focus without a second long block scan. */
    private static boolean clearBeyond(Minecraft mc, Vec3 start, Vec3 end) {
        var cubes = CubicLevel.of(mc.level);
        if (cubes == null) return false;
        return BlockGetter.traverseBlocks(start.scale(1.0 / 16), end.scale(1.0 / 16), cubes, (world, pos) -> {
            var cube = world.cubeAtBlock(pos.getX() << 4, pos.getY() << 4, pos.getZ() << 4);
            return cube != null && !cube.isEmpty() ? Boolean.FALSE : null;
        }, world -> Boolean.TRUE);
    }

    /** Keep our own handles so no glow follows the player through a hand-off or a weather change. */
    private static void motes(Minecraft mc) {
        ParticleStatus setting = mc.options.particles().get();
        WildlifeHabitat here = SmallLife.loaded();
        if (shut || !Extras.DUST_MOTES.on() || setting == ParticleStatus.MINIMAL || mc.player == null
                || mc.player.isUnderWater() || mc.level == null || mc.level.isRaining()) here = null;
        boolean dark = here != null && !WildlifeHabitat.daylight(mc.level.getDayTime());
        if (here != moteHabitat || night != dark) {
            MOTES.forEach(Particle::remove);
            MOTES.clear();
            moteHabitat = here;
            night = dark;
        }
        if (moteHabitat == null || mc.isPaused()) return;
        Vec3 eye = mc.player.getEyePosition();
        MOTES.removeIf(particle -> {
            if (!particle.isAlive()) return true;
            Vec3 at = particle.getBoundingBox().getCenter();
            if (at.distanceToSqr(eye) < 16 * 16
                    && moteHabitat.at(Mth.floor(at.x), Mth.floor(at.y), Mth.floor(at.z)) == WildlifeHabitat.Cell.AIR) return false;
            particle.remove();
            return true;
        });
        boolean fewer = setting == ParticleStatus.DECREASED;
        if (MOTES.size() >= (fewer ? 4 : 12) || ticks % (fewer ? 9 : 3) != 0) return;
        try {
            for (int i = 0; i < (night ? 3 : 1); i++) {
                int x = Mth.floor(eye.x + (RANDOM.nextDouble() - 0.5) * 16);
                int y = Mth.floor(eye.y + (RANDOM.nextDouble() - 0.4) * 5);
                int z = Mth.floor(eye.z + (RANDOM.nextDouble() - 0.5) * 16);
                if (moteHabitat.at(x, y, z) != WildlifeHabitat.Cell.AIR || night && !moteHabitat.firefly(x, y, z)) continue;
                Particle mote = mc.particleEngine.createParticle(night ? ParticleTypes.GLOW : ParticleTypes.WHITE_ASH,
                        x + 0.5, y + 0.5, z + 0.5, 0, 0, 0);
                if (mote == null) return;
                MOTES.add(mote);
                if (night) {
                    mote.setColor(1.0F, 0.78F + RANDOM.nextFloat() * 0.14F, 0.23F);
                    mote.setLifetime(32 + RANDOM.nextInt(20));
                    mote.setParticleSpeed((RANDOM.nextDouble() - 0.5) * 0.03, 0.014, (RANDOM.nextDouble() - 0.5) * 0.03);
                } else mote.scale(2.2F + RANDOM.nextFloat() * 1.6F);
                return;
            }
        } catch (RuntimeException failure) {
            // No mote this time.
        }
    }

    /** For tests: frames drawn, smoothed focus, smallness and the selected giant's near face (NaN on a miss). */
    public static double[] seen() { return new double[] {drawn, sharp, smallness(), giantHit}; }

    /**
     * The world has been drawn, and nothing over it yet (not the hand): the lens goes over the picture.
     */
    public static void render(float partialTick) {
        if (broken || shut) return;
        boolean focus = Extras.MACRO_FOCUS.on(), haze = Extras.LOOMING_HAZE.on(), edges = Extras.LENS_EDGES.on();
        if (!focus && !haze && !edges) return;
        float smallness = smallness();
        Minecraft mc = Minecraft.getInstance();
        if (smallness <= 0.01F || depthB == 0 || !(mc.getCameraEntity() instanceof LivingEntity eye)) return;
        try {
            var target = mc.getMainRenderTarget();
            if (chain == null) {
                chain = new PostChain(mc.getTextureManager(), mc.getResourceManager(), target, CHAIN);
                width = height = -1;
            }
            if (width != target.width || height != target.height) {
                width = target.width;
                height = target.height;
                chain.resize(width, height);
            }
            double own = own(eye);
            float sharpTo = (float) ((oldSharp + (sharp - oldSharp) * partialTick) * own);
            float[] air = RenderSystem.getShaderFogColor();
            chain.setUniform("DepthA", depthA);
            chain.setUniform("DepthB", depthB);
            chain.setUniform("Soft", focus ? smallness : 0);
            chain.setUniform("SharpTo", sharpTo);
            chain.setUniform("SoftBy", sharpTo * (float) LensMath.SOFTENS);
            chain.setUniform("Haze", haze ? smallness * (float) LensMath.HAZE_MOST : 0);
            chain.setUniform("HazeFrom", (float) (LensMath.HAZE_START * own));
            chain.setUniform("HazeBy", (float) (LensMath.HAZE_FULL * own));
            chain.setUniform("AirR", air[0]);
            chain.setUniform("AirG", air[1]);
            chain.setUniform("AirB", air[2]);
            chain.setUniform("Edge", edges ? smallness : 0);
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.resetTextureMatrix();
            chain.process(partialTick);
            target.bindWrite(false);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            drawn++;
        } catch (Exception failure) {
            broken = true;
            Microcosm.LOGGER.warn("Microcosm's small-eye lens cannot be drawn here and is left out", failure);
            try {
                if (chain != null) chain.close();
            } catch (RuntimeException ignored) {
                // Gone either way.
            }
            chain = null;
            try {
                mc.getMainRenderTarget().bindWrite(false);
            } catch (RuntimeException ignored) {
                // The game binds it again itself.
            }
        }
    }
}
