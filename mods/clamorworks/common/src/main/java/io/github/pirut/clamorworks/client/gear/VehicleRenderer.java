package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.gear.Legs;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.gear.Walker;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;

/** All three vehicles: bodies from the art, and everything that turns, rolls or strides by code. */
public final class VehicleRenderer<V extends Vehicle> extends EntityRenderer<V> {
    /** Radius of the buggy's wheels, and how far the crawler's track runs in one round of its animation, in blocks. */
    private static final float WHEEL = 6 / 16f, TRACK = 0.5f;
    private static final Set<String> NO_GUN = Set.of("gun_yaw", "gun_pitch", "gun_mouth");
    private static final int DARK = 0x55524C;

    private final PartModel body, track = PartModel.get("crawler_track"), leg = PartModel.get("walker_leg");
    private final Rig rig;
    private final PartModel.Options options = new PartModel.Options(), plain = new PartModel.Options();
    private final Map<String, float[]> turn = new HashMap<>();
    private final Map<String, Integer> off = Map.of("lamps", DARK);
    private final double[] hip = new double[3], bent = new double[3];

    public VehicleRenderer(EntityRendererProvider.Context context, Rig rig) {
        super(context);
        this.rig = rig;
        body = PartModel.get(rig.id);
        shadowRadius = rig == Rig.WALKER ? 0 : rig.width * 0.6f;
        options.skipBaked = plain.skipBaked = false;
        options.extraRot = plain.extraRot = turn;
    }

    private void turn(String bone, float x, float y, float z) {
        float[] r = turn.computeIfAbsent(bone, k -> new float[3]);
        r[0] = x;
        r[1] = y;
        r[2] = z;
    }

    @Override
    public void render(V v, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        float yaw = Mth.rotLerp(partial, v.yRotO, v.getYRot()), lag = v.lag(partial);
        float[] aim = v.aim(partial);
        boolean runs = v.running();
        options.glow = runs ? 1 : 0.15f;
        options.boneTint = runs ? null : off;
        // Broken down it looks it
        options.tint = v.broken() ? 0x8A8680 : -1;
        plain.tint = options.tint;
        float seconds = (v.tickCount + partial) / 20;

        ps.pushPose();
        ps.translate(0, lag, 0);
        ps.mulPose(Axis.YP.rotationDegrees(180 - yaw));
        if (rig != Rig.WALKER) ps.mulPose(Axis.XP.rotationDegrees(v.lean(partial)));
        ps.translate(-0.5, 0, -0.5);
        float gunYaw = yaw - aim[0], gunPitch = -aim[1];
        switch (rig) {
            case BUGGY -> {
                float roll = -v.rolled(0, partial) / WHEEL * Mth.RAD_TO_DEG, steer = v.steer(partial);
                turn("turn_l", 0, -steer, 0);
                turn("turn_r", 0, -steer, 0);
                for (String w : new String[]{"wheel_fl", "wheel_fr", "wheel_bl", "wheel_br"}) turn(w, roll, 0, 0);
                turn("steering", 0, 0, -steer * 2.5f);
                turn("gun_yaw", 0, gunYaw, 0);
                turn("gun_pitch", gunPitch, 0, 0);
                options.hidden = v.armed() ? null : NO_GUN;
                draw(body, ps, buf, light, runs ? "idle" : null, seconds, options, 1.9, 1.1, 2.7);
            }
            case CRAWLER -> {
                turn("turret", 0, gunYaw, 0);
                turn("cannon", gunPitch, 0, 0);
                turn("sprayer", 0, Mth.clamp(Mth.wrapDegrees(gunYaw), -75, 75), 0);
                float fired = Fx.firedSeconds(v, partial);
                draw(body, ps, buf, light, fired < body.length("fire") ? "fire" : null, fired, options, 2.9, 2.2, 3.5);
                track.render(ps, buf, light, OverlayTexture.NO_OVERLAY, "roll", v.rolled(1, partial) / TRACK, plain);
                ps.translate(36 / 16f, 0, 0);
                track.render(ps, buf, light, OverlayTexture.NO_OVERLAY, "roll", v.rolled(2, partial) / TRACK, plain);
            }
            case WALKER -> {
                turn("gun_yaw", 0, gunYaw, 0);
                turn("gun_pitch", gunPitch, 0, 0);
                draw(body, ps, buf, light, null, 0, options, 2.5, 2.4, 2.5);
            }
        }
        ps.popPose();
        if (v instanceof Walker w) legs(w, yaw, lag, partial, ps, buf, light);
        super.render(v, entityYaw, partial, ps, buf, light);
    }

    /** A model, or a plain box while its file isn't there. */
    private static void draw(PartModel model, PoseStack ps, MultiBufferSource buf, int light, String anim, float time, PartModel.Options o, double w, double h, double d) {
        if (model.hasBone("body") || model.hasBone("hull") || model.hasBone("cabin")) model.render(ps, buf, light, OverlayTexture.NO_OVERLAY, anim, time, o);
        else Glow.box(ps, buf, new AABB(0.5 - w / 2, 0.2, 0.5 - d / 2, 0.5 + w / 2, h, 0.5 + d / 2), 0x8A8478, 1);
    }

    /** Each leg is bent so that its hip is at the cabin and its foot where it stands. */
    private void legs(Walker v, float yaw, float lag, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        Legs legs = v.legs();
        if (legs == null) return;
        double x = Mth.lerp(partial, v.xo, v.getX()), y = Mth.lerp(partial, v.yo, v.getY()), z = Mth.lerp(partial, v.zo, v.getZ());
        for (int i = 0; i < 4; i++) {
            Legs.hip(i, x, y + lag, z, yaw, hip);
            int k = i * 3;
            Legs.bend(Mth.lerp(partial, legs.before[k], legs.foot[k]) - hip[0], Mth.lerp(partial, legs.before[k + 1], legs.foot[k + 1]) + Legs.ANKLE - hip[1],
                    Mth.lerp(partial, legs.before[k + 2], legs.foot[k + 2]) - hip[2], bent);
            turn("thigh", (float) bent[1], 0, 0);
            turn("shin", (float) bent[2], 0, 0);
            turn("foot", (float) -(bent[1] + bent[2]), 0, 0);
            ps.pushPose();
            ps.translate(hip[0] - x, hip[1] - y, hip[2] - z);
            ps.mulPose(Axis.YP.rotationDegrees((float) bent[0]));
            ps.translate(-0.5, -100 / 16.0, -0.5);
            if (leg.hasBone("thigh")) {
                leg.render(ps, buf, light, OverlayTexture.NO_OVERLAY, null, 0, plain);
            } else {
                ps.translate(0.5, 100 / 16.0, 0.5);
                ps.mulPose(Axis.XP.rotationDegrees((float) bent[1]));
                Glow.box(ps, buf, new AABB(-0.2, -Legs.THIGH, -0.2, 0.2, 0, 0.2), 0x6F6B64, 1);
                ps.translate(0, -Legs.THIGH, 0);
                ps.mulPose(Axis.XP.rotationDegrees((float) bent[2]));
                Glow.box(ps, buf, new AABB(-0.15, -Legs.SHIN, -0.15, 0.15, 0, 0.15), 0x8A8478, 1);
            }
            ps.popPose();
        }
    }

    @Override
    public ResourceLocation getTextureLocation(V entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
