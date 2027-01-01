package io.github.pirut.clamorworks.client.rail;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.GunCarEntity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.MinecartModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Draws any car. Ours are part models whose wheels turn with the way they have gone; the game's own carts look as they always do. So does a car of ours
 * whose model isn't there: a minecart with a block in it that says what it is.
 */
public final class CarRenderer<E extends CarEntity> extends EntityRenderer<E> {
    private static final ResourceLocation CART = ResourceLocation.withDefaultNamespace("textures/entity/minecart.png");
    /** Blocks for one turn of the wheels, as the `roll` animation has it. */
    private static final float TURN = 1.6f;
    /** The tank car's `fluid` bone is one pixel high; this many fill it. */
    private static final float FULL = 11;
    private static final String FLUID = "fluid";
    private static final String[] LOADS = {"load_1", "load_2", "load_3", "load_4"};

    private final MinecartModel<E> cart;
    private final BlockRenderDispatcher blocks;
    private final PartModel engine = PartModel.get("engine"), cargo = PartModel.get("cargo_car"), tank = PartModel.get("tank_car"), gun = PartModel.get("gun_car");
    private final PartModel.Options options = new PartModel.Options();
    private final Set<String> hidden = new HashSet<>();
    private final Map<String, Integer> tint = new HashMap<>();
    private final float[] level = {1, 1, 1}, yaw = new float[3], pitch = new float[3];
    private final Map<String, float[]> turn = Map.of("yaw", yaw, "pitch", pitch);
    /** The gun is never held lower: the barrel would go through the car in front. */
    private static final float LOWEST = 30;
    private static final int UNLIT = 0x4A3A30;

    public CarRenderer(EntityRendererProvider.Context context) {
        super(context);
        cart = new MinecartModel<>(context.bakeLayer(ModelLayers.MINECART));
        blocks = context.getBlockRenderDispatcher();
        shadowRadius = 0.7f;
        options.skipBaked = false;
        options.hidden = hidden;
        options.boneTint = tint;
        options.extraScale = Map.of(FLUID, level);
    }

    @Override
    public void render(E e, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        float yaw = Mth.rotLerp(partial, e.yRotO, e.getYRot()), pitch = Mth.lerp(partial, e.xRotO, e.getXRot());
        int overlay = OverlayTexture.pack(OverlayTexture.u(0), OverlayTexture.v(e.shaken()));
        CarKind kind = e.kind();
        PartModel model = switch (kind) {
            case ENGINE -> engine;
            case CARGO -> cargo;
            case TANK -> tank;
            case GUN -> gun;
            default -> null;
        };
        ps.pushPose();
        if (model == null || !model.hasBone("body")) {
            minecart(e, kind, yaw, pitch, ps, buf, light, overlay);
        } else {
            hidden.clear();
            tint.clear();
            options.glow = kind != CarKind.ENGINE || e.hot() ? 1 : 0.12f;
            if (kind == CarKind.CARGO) {
                // One more heap of crates for every quarter, the first as soon as there is anything
                int heaps = e.load() <= 0 ? 0 : Math.min(4, 1 + (int) (e.load() * 4));
                for (int i = heaps; i < 4; i++) hidden.add(LOADS[i]);
            }
            if (kind == CarKind.TANK) {
                Fluid f = e.fluid();
                if (f == null) hidden.add(FLUID);
                else tint.put(FLUID, f.color() & 0xFFFFFF);
                level[1] = Math.max(0.3f, e.load() * FULL);
            }
            String anim = "roll";
            float time = Mth.positiveModulo(e.rolled(partial) / TURN, 1f);
            options.extraRot = null;
            if (e instanceof GunCarEntity g) {
                options.extraRot = turn;
                this.yaw[1] = g.gun.yaw(partial) - (180 - yaw);
                this.pitch[0] = Math.max(LOWEST, g.gun.pitch(partial));
                if (!g.gun.ready()) tint.put("lamp", UNLIT);
                float fired = g.gun.firedSeconds(partial);
                if (fired >= 0 && fired < model.length("fire")) {
                    anim = "fire";
                    time = fired;
                }
            }
            // The model looks north; a yaw of 0 looks south
            ps.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            ps.mulPose(Axis.XP.rotationDegrees(-pitch));
            ps.translate(-0.5, 0, -0.5);
            model.render(ps, buf, light, overlay, anim, time, options);
        }
        ps.popPose();
        super.render(e, entityYaw, partial, ps, buf, light);
    }

    private void minecart(E e, CarKind kind, float yaw, float pitch, PoseStack ps, MultiBufferSource buf, int light, int overlay) {
        ps.translate(0, 0.375, 0);
        // The game's cart is built lengthwise along x
        ps.mulPose(Axis.YP.rotationDegrees(90 - yaw));
        ps.mulPose(Axis.ZP.rotationDegrees(pitch));
        BlockState in = switch (kind) {
            case ENGINE -> Blocks.FURNACE.defaultBlockState();
            case CARGO -> Blocks.BARREL.defaultBlockState();
            case TANK -> Blocks.GLASS.defaultBlockState();
            case GUN -> Blocks.DISPENSER.defaultBlockState();
            case CHEST_CART -> Blocks.CHEST.defaultBlockState();
            case HOPPER_CART -> Blocks.HOPPER.defaultBlockState();
            case CART -> null;
        };
        if (in != null) {
            ps.pushPose();
            ps.scale(0.75f, 0.75f, 0.75f);
            ps.translate(-0.5f, ((kind == CarKind.HOPPER_CART ? 1 : 8) - 8) / 16f, 0.5f);
            ps.mulPose(Axis.YP.rotationDegrees(90));
            blocks.renderSingleBlock(in, ps, buf, light, overlay);
            ps.popPose();
        }
        ps.scale(-1, -1, 1);
        cart.setupAnim(e, 0, 0, -0.1f, 0, 0);
        cart.renderToBuffer(ps, buf.getBuffer(cart.renderType(CART)), light, overlay);
    }

    @Override
    public ResourceLocation getTextureLocation(E entity) {
        return CART;
    }
}
