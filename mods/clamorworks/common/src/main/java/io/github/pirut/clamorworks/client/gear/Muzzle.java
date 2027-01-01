package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.gear.GunItem;
import io.github.pirut.clamorworks.gear.GunPlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Where the mouth of a gun in somebody's hand is. In one's own hand the game draws it over the finished world and with a lens of its own, so
 * a flash there has to go over that, on the screen: behind the barrel nobody would see it.
 */
final class Muzzle {
    /** Half of the angle the game draws one's own hands with, whatever the player chose for the world: its tangent. */
    private static final double LENS = Math.tan(Math.toRadians(35));

    private static int born = -100, clock;
    private static float angle, size;

    /** The mouth in the item's model, in pixels: as in docs/art/gear.md. */
    private static float mouth(Gun gun) {
        return switch (gun) {
            case REPEATER -> -8;
            case SCATTER, LAUNCHER -> -6;
            case LANCE -> -12;
        };
    }

    /** The mouth of the gun in the player's own hand, before the eye that the hands are drawn for: x right, y up, z to the back. */
    private static Vector3f inHand(Minecraft mc, LocalPlayer p, Gun gun, float partial) {
        PoseStack ps = new PoseStack();
        // Everything the game does to the hand before it draws what is in it
        if (mc.options.bobView().get()) {
            float walked = -(p.walkDist + (p.walkDist - p.walkDistO) * partial) * Mth.PI, bob = Mth.lerp(partial, p.oBob, p.bob);
            ps.translate(Mth.sin(walked) * bob * 0.5f, -Math.abs(Mth.cos(walked) * bob), 0);
            ps.mulPose(Axis.ZP.rotationDegrees(Mth.sin(walked) * bob * 3));
            ps.mulPose(Axis.XP.rotationDegrees(Math.abs(Mth.cos(walked - 0.2f) * bob) * 5));
        }
        ps.mulPose(Axis.XP.rotationDegrees((p.getViewXRot(partial) - Mth.lerp(partial, p.xBobO, p.xBob)) * 0.1f));
        ps.mulPose(Axis.YP.rotationDegrees((p.getViewYRot(partial) - Mth.lerp(partial, p.yBobO, p.yBob)) * 0.1f));
        boolean left = p.getMainArm() == HumanoidArm.LEFT;
        ps.translate(left ? -0.56f : 0.56f, -0.52f, -0.72f);
        mc.getItemRenderer().getModel(p.getMainHandItem(), p.level(), p, 0).getTransforms()
                .getTransform(left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND).apply(left, ps);
        return ps.last().pose().transformPosition(new Vector3f(0, 2 / 16f, mouth(gun) / 16 - 0.5f));
    }

    /** Where a shot from somebody's hand seems to begin. */
    static Vec3 at(Entity e, Gun gun, float yaw, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (e instanceof LocalPlayer p && p == mc.player && mc.options.getCameraType().isFirstPerson()) {
            Vector3f m = inHand(mc, p, gun, 1);
            // The same spot on the screen, through the world's own lens
            double d = 1.6, k = d / -m.z() * Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)) / LENS;
            Vec3 dir = Vec3.directionFromRotation(pitch, yaw), right = GunPlay.right(dir), up = right.cross(dir);
            return e.getEyePosition().add(dir.scale(d)).add(right.scale(m.x() * k)).add(up.scale(m.y() * k));
        }
        // In others' hands, as GunArm holds it: out from the shoulder, which turns with the body, along the way they look
        float body = e instanceof LivingEntity l ? l.yBodyRot : yaw, turned = body + GunArm.side(Mth.wrapDegrees(yaw - body)), down = GunArm.pitch(pitch) * Mth.DEG_TO_RAD;
        boolean left = e instanceof LivingEntity l && l.getMainArm() == HumanoidArm.LEFT;
        double out = 0.83 - mouth(gun) * 0.05, low = 0.31, c = Math.cos(down), s = Math.sin(down);
        Vec3 side = GunPlay.right(Vec3.directionFromRotation(0, body)), ahead = Vec3.directionFromRotation(0, turned);
        return e.position().add(side.scale(left ? -0.35 : 0.35)).add(ahead.scale(out * c - low * s)).add(0, (e.isCrouching() ? 0.98 : 1.29) - low * c - out * s, 0);
    }

    /** The player's own gun has fired. */
    static void fired(Gun gun, float roll) {
        if (gun == Gun.LANCE) return;
        born = clock;
        angle = roll * Mth.TWO_PI;
        size = size(gun);
    }

    /** Blocks from tip to tip. */
    static float size(Gun gun) {
        return switch (gun) {
            case REPEATER -> 0.42f;
            case SCATTER -> 0.8f;
            case LAUNCHER -> 0.95f;
            case LANCE -> 0;
        };
    }

    /** Whether the flash of a player's own gun goes on the screen and not into the world. */
    static boolean onScreen(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        return e == mc.player && mc.options.getCameraType().isFirstPerson() && !mc.options.hideGui;
    }

    static void tick() {
        clock++;
    }

    /** Over the hand: the flash of the player's own gun. */
    static void draw(GuiGraphics g, float partial) {
        Minecraft mc = Minecraft.getInstance();
        int age = clock - born;
        if (age < 0 || age >= Glow.STAR.length || !onScreen(mc.player)) return;
        Gun gun = GunItem.of(mc.player.getMainHandItem());
        if (gun == null) return;
        Vector3f m = inHand(mc, mc.player, gun, partial);
        if (m.z() > -0.1f) return;
        double half = g.guiHeight() / 2.0, k = half / -m.z() / LENS;
        float wide = (float) (size * k / 16);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        g.pose().pushPose();
        g.pose().translate(g.guiWidth() / 2.0 + m.x() * k, half - m.y() * k, 0);
        g.pose().mulPose(Axis.ZP.rotation(angle));
        g.pose().scale(wide, wide, 1);
        g.blit(Glow.STAR[age], -8, -8, 0, 0, 16, 16, 16, 16);
        g.pose().popPose();
        RenderSystem.defaultBlendFunc();
    }

    private Muzzle() {}
}
