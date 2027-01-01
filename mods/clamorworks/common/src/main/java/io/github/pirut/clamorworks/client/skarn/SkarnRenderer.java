package io.github.pirut.clamorworks.client.skarn;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;

/**
 * Draws any Skarn. The few that are right in front get the whole {@link PartModel}, with one animation easing into the next; all others
 * come ready-made from a {@link SkarnMesh}, and from a little way off as its far model. Those of the Nether and the tuned ones have models of their own.
 */
public final class SkarnRenderer extends EntityRenderer<SkarnEntity> {
    private static final float EASE_IN = 0.12f, EASE_OUT = 0.18f;
    /** Ticks over which a body fades at the end. */
    private static final float FADE = 8;
    /** Blocks: whole models up to the first, ready-made ones up to the second, far ones from there. Up to the third one still sees them strike. */
    private static final double NEAR = 12, MIDDLE = 21, STRIKES = 44;
    /** Whole models in one picture, of all kinds together. */
    private static final int WHOLE = 24;
    private static int whole, first;
    private static double picture;

    private final SkarnKind kind;
    /** What the one being drawn does while it hangs on a train; else null. */
    private String hang;
    /** Plain, of the Nether, tuned. */
    private final String[] models;
    private final PartModel.Options options = new PartModel.Options();

    public SkarnRenderer(EntityRendererProvider.Context context, SkarnKind kind) {
        super(context);
        this.kind = kind;
        models = new String[] {kind.id, kind.id + "_cinder", kind == SkarnKind.RAM ? "guard_ram" : kind == SkarnKind.MONOLITH ? "guard_monolith" : kind.id};
        this.shadowRadius = kind.width * 0.55f;
    }

    @Override
    public void render(SkarnEntity e, float entityYaw, float partialTick, PoseStack ps, MultiBufferSource buf, int light) {
        double d = entityRenderDispatcher.distanceToSqr(e);
        // A new picture: time went on, or, while the game is paused, the first one has come round again
        double now = e.level().getGameTime() + (double) partialTick;
        if (now != picture || whole > 0 && e.getId() == first) {
            picture = now;
            whole = 0;
        }
        ps.pushPose();
        Entity car = e.heldCar();
        hang = null;
        if (car != null) {
            // Drawn where its car is drawn. The body trails towards the end of the train
            Vec3 at = e.hangsAt(car, partialTick);
            ps.translate(at.x - Mth.lerp(partialTick, e.xOld, e.getX()), at.y - Mth.lerp(partialTick, e.yOld, e.getY()), at.z - Mth.lerp(partialTick, e.zOld, e.getZ()));
            double gx = car.getX() - car.xOld, gz = car.getZ() - car.zOld, fx = car.getX() - at.x, fz = car.getZ() - at.z;
            hang = gx * gx + gz * gz < 0.01 ? "hang" : fz * gx - fx * gz < 0 ? "hang_left" : "hang_right";
        }
        // The model looks north; a body yaw of 0 looks south
        ps.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partialTick, e.yBodyRotO, e.yBodyRot)));
        float flat = e.deathTime > 0 ? 0 : e.lying(partialTick);
        if (flat > 0) {
            // Thrown on its back, over its heels
            ps.translate(0, 0, kind.width * 0.5);
            ps.mulPose(Axis.XP.rotationDegrees(84 * flat * flat * (3 - 2 * flat)));
            ps.translate(0, 0, -kind.width * 0.5);
        }
        ps.translate(-0.5, 0, -0.5);
        int overlay = OverlayTexture.pack(OverlayTexture.u(0), OverlayTexture.v(e.hurtTime > 0));
        float idle = (e.isAsleep() ? 0 : (e.tickCount + partialTick) / 20f) + (e.getId() * 7 % 40) / 20f;
        if (d < NEAR * NEAR && whole < WHOLE) {
            if (whole++ == 0) first = e.getId();
            whole(e, partialTick, ps, buf, light, overlay, idle);
        } else {
            ready(e, partialTick, ps, buf, light, overlay, idle, d);
        }
        ps.popPose();
        if (e.hasCustomName()) super.render(e, entityYaw, partialTick, ps, buf, light);
    }

    private String model(SkarnEntity e) {
        return models[e.cinder() ? 1 : e.tuned() ? 2 : 0];
    }

    /** Only the plain ones come in four grades. */
    private static int grade(SkarnEntity e) {
        return e.cinder() || e.tuned() ? 0 : e.grade();
    }

    private static boolean badly(SkarnEntity e) {
        return e.getHealth() < e.getMaxHealth() * 0.5f;
    }

    private void ready(SkarnEntity e, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay, float idle, double d) {
        SkarnMesh mesh = SkarnMesh.of(model(e), !badly(e));
        VertexConsumer out = buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        String anim = "idle";
        float time = idle, strike = d < STRIKES * STRIKES ? e.strikeSeconds(partialTick) : -1;
        boolean loops = true, close = d < MIDDLE * MIDDLE, walks = e.pace(partialTick) > 0.4f;
        if (e.deathTime > 0) {
            anim = "death";
            time = (e.deathTime + partialTick) / 20f;
            loops = false;
        } else if (hang != null) {
            anim = hang;
        } else if (strike >= 0 && strike < mesh.length("attack")) {
            anim = "attack";
            time = strike;
            loops = false;
        } else if (!close) {
            SkarnMesh.far(model(e)).drawFar(ps, out, walks ? e.walkSeconds(partialTick) : -1, grade(e), light, overlay);
            return;
        } else if (walks) {
            anim = "walk";
            time = e.walkSeconds(partialTick);
        } else if (e.resting(partialTick) > 0.5f) {
            anim = "rest";
        }
        mesh.draw(ps, out, anim, time, loops, close ? 1 : 2, !close, grade(e), light, overlay);
    }

    private void whole(SkarnEntity e, float partialTick, PoseStack ps, MultiBufferSource buf, int light, int overlay, float idle) {
        PartModel.Options o = options;
        PartModel model = PartModel.get(model(e));
        o.grade = grade(e);
        o.hidden = badly(e) ? null : SkarnMesh.CRACKS;
        o.alpha = 1;
        o.mixAnim = null;
        o.mix = 0;
        float walk = e.walkSeconds(partialTick), pace = e.pace(partialTick);
        String anim;
        float time;
        float strike = e.strikeSeconds(partialTick), strikeLength = model.length("attack");
        if (e.deathTime > 0) {
            anim = "death";
            time = (e.deathTime + partialTick) / 20f;
            o.alpha = Mth.clamp((kind.deathTicks - e.deathTime - partialTick) / FADE, 0.02f, 1);
        } else if (hang != null) {
            anim = hang;
            time = idle;
        } else if (strike >= 0 && strike < strikeLength) {
            anim = "attack";
            time = strike;
            // In from, and back to, whatever it was doing
            float in = Math.min(strike / EASE_IN, (strikeLength - strike) / EASE_OUT);
            if (in < 1) {
                boolean walking = pace > 0.5f;
                o.mixAnim = walking ? "walk" : "idle";
                o.mixTime = walking ? walk : idle;
                o.mix = 1 - Mth.clamp(in, 0, 1);
            }
        } else {
            anim = "idle";
            time = idle;
            if (pace > 0.01f) {
                o.mixAnim = "walk";
                o.mixTime = walk;
                o.mix = pace;
            } else if (e.resting(partialTick) > 0) {
                o.mixAnim = "rest";
                o.mixTime = idle;
                o.mix = e.resting(partialTick);
            }
        }
        model.render(ps, buf, light, overlay, anim, time, o);
    }

    /** Every client tick. */
    public static void tick() {
        SkarnMesh.check();
    }

    @Override
    public ResourceLocation getTextureLocation(SkarnEntity entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
