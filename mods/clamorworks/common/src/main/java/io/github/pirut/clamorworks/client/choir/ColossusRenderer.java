package io.github.pirut.clamorworks.client.choir;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.choir.Colossus;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.choir.Giant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.Vec3;

/** The Colossus. There is one of him at a time, so he is posed afresh in every picture. */
public final class ColossusRenderer extends EntityRenderer<Colossus> {
    /** Seconds over which one thing he does goes over into the next. */
    private static final float EASE = 0.25f;

    /** From so many blocks he is drawn in fewer pieces. */
    private static final double FAR = 40;
    private static final Set<String> SECOND = Set.of("crack2"), LAST = Set.of("crack3", "crack3_head", "crack3_arm", "crack3_fore", "crack3_leg_l", "crack3_leg_r");

    private final PartModel near = PartModel.get("colossus"), far = PartModel.get("colossus_far");
    private final PartModel.Options options = new PartModel.Options();
    private final float[] head = new float[3];
    private final Set<String> hidden = new HashSet<>();

    public ColossusRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 3;
        options.extraRot = Map.of("head", head);
        options.hidden = hidden;
    }

    private static String anim(Giant.Move m) {
        return switch (m) {
            case WALK -> "idle";
            case STOMP -> "stomp";
            case SWEEP -> "sweep";
            case RAIN -> "rain";
            case ROAR -> "roar";
            case STAGGER -> "stagger";
            case SINK -> "sink";
            case GATHER -> "gather";
            case RISE -> "rise";
            case DEATH -> "death";
        };
    }

    @Override
    public void render(Colossus e, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        float yaw = Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot), age = (e.tickCount + partial) / 20f, since = e.moveSeconds(partial), pace = e.pace(partial);
        Giant.Move move = e.deathTime > 0 ? Giant.Move.DEATH : e.shown();
        float time = move == Giant.Move.WALK ? age : e.deathTime > 0 ? (e.deathTime + partial) / 20f : since;
        PartModel.Options o = options;
        o.alpha = 1;
        o.mixAnim = null;
        o.mix = 0;
        if (move == Giant.Move.WALK) {
            if (pace > 0.01f) {
                o.mixAnim = "walk";
                o.mixTime = e.walkSeconds(partial);
                o.mix = pace;
            }
        } else if (move.strikes() || move == Giant.Move.STAGGER) {
            // In from standing, and back to it
            float in = Math.min(since, move.length / 20f - since) / EASE;
            if (in < 1) {
                o.mixAnim = "idle";
                o.mixTime = age;
                o.mix = 1 - Mth.clamp(in, 0, 1);
            }
        }
        look(e, move, yaw, partial);
        hidden.clear();
        if (e.phase() < 2) hidden.addAll(SECOND);
        if (e.phase() < 3) hidden.addAll(LAST);
        // The lava in it goes out as it lies there
        o.glow = move == Giant.Move.DEATH ? Mth.clamp(1 - (time - 1) / 5.5f, 0, 1) : 1;
        ps.pushPose();
        // The model looks north; a body yaw of 0 looks south
        ps.mulPose(Axis.YP.rotationDegrees(180 - yaw));
        ps.translate(-0.5, 0, -0.5);
        (entityRenderDispatcher.distanceToSqr(e) < FAR * FAR ? near : far).render(ps, buf, light, OverlayTexture.pack(OverlayTexture.u(0), OverlayTexture.v(false)), anim(move), time, o);
        ps.popPose();
    }

    /** Its head follows whom it is after, as far as a head without a neck can. */
    private void look(Colossus e, Giant.Move move, float yaw, float partial) {
        Entity to = move == Giant.Move.DEATH || move == Giant.Move.STAGGER ? null : e.looksAt();
        float wantYaw = 0, wantPitch = 0;
        if (to != null) {
            Vec3 d = to.getEyePosition(partial).subtract(e.getPosition(partial).add(0, 9.5, 0));
            // The model's own degrees: y grows to its left, x upwards
            wantYaw = Mth.clamp(-Mth.wrapDegrees((float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90 - yaw), -50, 50);
            wantPitch = Mth.clamp((float) (Mth.atan2(d.y, Math.hypot(d.x, d.z)) * Mth.RAD_TO_DEG), -25, 25);
        }
        head[1] += (wantYaw - head[1]) * 0.08f;
        head[0] += (wantPitch - head[0]) * 0.08f;
    }

    @Override
    public ResourceLocation getTextureLocation(Colossus entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
