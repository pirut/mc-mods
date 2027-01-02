package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.core.gear.Flight;
import io.github.pirut.clamorworks.gear.Skyship;
import io.github.pirut.clamorworks.gear.WagonGun;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** The Skyship: boat and balloon from the art (docs/art/gear.md, section 0); how it leans, its fire, wheel, propeller and guns, and the rope to its post, by code. */
public final class SkyshipRenderer extends EntityRenderer<Skyship> {
    /** What the guns' brackets carry them on, and where the anchor hangs: blocks from the middle of the keel. */
    private static final double PLATE_X = 2.125, PLATE_Y = 0.875, ANCHOR_X = -1.375, ANCHOR_Y = 1.375, ANCHOR_Z = -3.25;
    private static final int DARK = 0x55524C;
    /** From here on, in blocks, the simpler model does. */
    private static final double FAR = 60;
    /** Seconds of fuel that fill the window of the tank. */
    private static final float FULL = 900;

    private final PartModel near = PartModel.get("skyship"), far = PartModel.get("skyship_far"), gun = PartModel.get("skyship_gun");
    private final PartModel.Options options = new PartModel.Options(), head = new PartModel.Options();
    private final Map<String, float[]> turn = new HashMap<>(), size = new HashMap<>(), aim = new HashMap<>();
    private final Set<String> hidden = new HashSet<>();
    private final Map<String, Integer> off = Map.of("lamp1", DARK, "lamp2", DARK);

    public SkyshipRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 2.4f;
        options.skipBaked = head.skipBaked = false;
        options.extraRot = turn;
        options.extraScale = size;
        options.hidden = hidden;
        // Loose boards and flaps come and go with the holes they hang at
        options.hideBelow = true;
        head.extraRot = aim;
    }

    private static void set(Map<String, float[]> map, String bone, float x, float y, float z) {
        float[] r = map.computeIfAbsent(bone, k -> new float[3]);
        r[0] = x;
        r[1] = y;
        r[2] = z;
    }

    private void show(String bone, boolean on) {
        if (on) hidden.remove(bone);
        else hidden.add(bone);
    }

    @Override
    public void render(Skyship v, float entityYaw, float partial, PoseStack ps, MultiBufferSource buf, int light) {
        float yaw = Mth.rotLerp(partial, v.yRotO, v.getYRot()), lag = v.lag(partial), bank = v.bank(partial), nose = v.nose(partial), rudder = v.rudder(partial),
                flame = v.flame(partial), seconds = (v.tickCount + partial) / 20, health = v.health();
        boolean runs = v.running();
        options.glow = runs ? 1 : v.broken() ? 0.1f : 0.35f;
        options.boneTint = runs ? null : off;
        options.tint = head.tint = v.broken() ? 0x8A8680 : -1;

        set(turn, "helm", 0, 0, -rudder * 3);
        set(turn, "prop", 0, 0, v.prop(partial) % 360);
        set(turn, "rudder", 0, rudder, 0);
        // The balloon follows the boat a little late
        set(turn, "balloon", -nose * 0.12f, 0, bank * 0.15f);
        float beat = v.broken() ? 0.9f : 1 + 0.07f * Mth.sin(seconds * (runs ? 5 : 2)) + 0.08f * flame;
        set(size, "heart", beat, beat, beat);
        float lick = 0.85f + 0.15f * Mth.sin(seconds * 31);
        set(size, "flame", 0.6f + 0.4f * flame, flame * lick, 0.6f + 0.4f * flame);
        set(size, "lava", 1, Mth.clamp(v.fuelSeconds() / FULL, 0, 1), 1);
        show("flame", flame > 0.03f);
        show("lava", v.fuelSeconds() > 0);
        show("charges_1", v.charges() > 0);
        show("charges_2", v.charges() > 4);
        show("hurt", health < 0.5f);
        show("hurt_2", health < 0.25f);
        show("torn", health < 0.5f);
        show("torn_2", health < 0.25f);
        show("anchor", v.moored() == null);

        ps.pushPose();
        ps.translate(0, lag, 0);
        ps.mulPose(Axis.YP.rotationDegrees(180 - yaw));
        // The same as Flight.Lean.hang
        ps.translate(0, Skyship.PIVOT, 0);
        ps.mulPose(Axis.XP.rotationDegrees(nose));
        ps.mulPose(Axis.ZP.rotationDegrees(-bank));
        ps.translate(-0.5, -Skyship.PIVOT, -0.5);
        PartModel ship = far.hasBone("hull") && entityRenderDispatcher.distanceToSqr(v) > FAR * FAR ? far : near;
        if (ship.hasBone("hull")) ship.render(ps, buf, light, OverlayTexture.NO_OVERLAY, "idle", seconds, options);
        else plain(ps, buf);
        for (int i = 0; i < 2; i++) {
            WagonGun g = v.gun(i);
            set(aim, "yaw", 0, g.yaw(partial) - (180 - yaw), 0);
            set(aim, "pitch", g.pitch(partial), 0, 0);
            float fired = g.firedSeconds(partial);
            boolean fires = fired >= 0 && fired < gun.length("fire");
            ps.pushPose();
            ps.translate(i == 0 ? -PLATE_X : PLATE_X, PLATE_Y, 0);
            if (gun.hasBone("yaw")) gun.render(ps, buf, light, OverlayTexture.NO_OVERLAY, fires ? "fire" : "idle", fires ? fired : seconds, head);
            else Glow.box(ps, buf, new AABB(0.25, 0, 0.1, 0.75, 0.8, 0.9), 0x6F6B64, 1);
            ps.popPose();
        }
        ps.popPose();
        rope(v, yaw, bank, nose, lag, partial, ps, buf);
        super.render(v, entityYaw, partial, ps, buf, light);
    }

    /** Boat and balloon as plain boxes, while the model isn't there. */
    private static void plain(PoseStack ps, MultiBufferSource buf) {
        Glow.box(ps, buf, new AABB(-1, 0, -3.5, 2, 0.75, 4.5), 0x7A5A3A, 1);
        Glow.box(ps, buf, new AABB(-1, 0.75, -3.5, -0.85, 1.6, 4.5), 0x6A4C30, 1);
        Glow.box(ps, buf, new AABB(1.85, 0.75, -3.5, 2, 1.6, 4.5), 0x6A4C30, 1);
        Glow.box(ps, buf, new AABB(0.2, 0.75, 0.2, 0.8, 4.8, 0.8), 0xB86A3A, 1);
        Glow.box(ps, buf, new AABB(-1.8, 4.8, -4, 2.8, 8.7, 5), 0xD8D0C0, 1);
        Glow.box(ps, buf, new AABB(-0.8, 5.4, -5.3, 1.8, 8.2, 6.3), 0xCFC4B0, 1);
    }

    /** From the anchor's place at the bow to the post, hanging through a little. Drawn as the game draws its leads. */
    private static void rope(Skyship v, float yaw, float bank, float nose, float lag, float partial, PoseStack ps, MultiBufferSource buf) {
        BlockPos post = v.moored();
        if (post == null) return;
        double[] p = {ANCHOR_X, ANCHOR_Y, ANCHOR_Z};
        Flight.Lean.hang(p, bank, nose, Skyship.PIVOT);
        Vec3 from = new Vec3(p[0], p[1], p[2]).yRot((180 - yaw) * Mth.DEG_TO_RAD).add(0, lag, 0);
        Vec3 to = new Vec3(post.getX() + 0.5, post.getY() + 0.85, post.getZ() + 0.5).subtract(v.getPosition(partial)), way = to.subtract(from);
        double flat = Math.max(1e-3, way.horizontalDistance()), sag = Math.min(1.2, way.length() * 0.12);
        float sx = (float) (way.z / flat * 0.035), sz = (float) (-way.x / flat * 0.035);
        Matrix4f m = ps.last().pose();
        int a = LevelRenderer.getLightColor(v.level(), v.blockPosition()), b = LevelRenderer.getLightColor(v.level(), post);
        VertexConsumer out = buf.getBuffer(RenderType.leash());
        // There and back in one strip, the second time turned on edge
        int n = 20;
        for (int k = 0; k <= 2 * n + 1; k++) {
            boolean back = k > n;
            float t = (back ? 2 * n + 1 - k : k) / (float) n;
            float x = (float) (from.x + way.x * t), y = (float) (from.y + way.y * t - sag * 4 * t * (1 - t)), z = (float) (from.z + way.z * t);
            float shade = (k % 2 == 0 ? 0.75f : 1) * (back ? 0.85f : 1);
            int light = t < 0.5f ? a : b;
            float high = back ? 0.035f : 0;
            out.addVertex(m, x - (back ? 0 : sx), y - high, z - (back ? 0 : sz)).setColor(0.55f * shade, 0.43f * shade, 0.28f * shade, 1).setLight(light);
            out.addVertex(m, x + (back ? 0 : sx), y + high, z + (back ? 0 : sz)).setColor(0.55f * shade, 0.43f * shade, 0.28f * shade, 1).setLight(light);
        }
    }

    @Override
    public ResourceLocation getTextureLocation(Skyship entity) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
