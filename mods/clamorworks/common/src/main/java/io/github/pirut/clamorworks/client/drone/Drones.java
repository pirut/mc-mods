package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.pirut.clamorworks.client.PartModel;
import io.github.pirut.clamorworks.client.sound.Loops;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Act;
import io.github.pirut.clamorworks.core.drone.Flight;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The drones a client knows of, and drawing them. The server says where each leg starts and ends and how long it takes; where a drone is
 * in between, how it leans and when it reaches down is worked out here ({@link Flight}). Render thread only.
 */
final class Drones {
    /** As in the server's DroneFeed. */
    private static final int INTS = 13;
    private static final Act[] ACTS = Act.values();
    /** Full model with turning rotors up to here; then without them; then a plain box. */
    private static final double NEAR = 30, MID = 60, FAR = 112, CARGO = 36;
    /** Over this many ticks a drone slides onto a new path when it wasn't quite at the start of it. */
    private static final double SLIDE = 7;
    /** Without news a drone is forgotten after this many ticks past the end of its leg. */
    private static final int STALE = 1600;
    private static final float SMALL = 0.45f;
    private static final ResourceLocation WOOD = ResourceLocation.withDefaultNamespace("block/spruce_planks");
    private static final Set<String> STILL = Set.of("rotor_0", "rotor_1", "rotor_2", "rotor_3", "claw_l", "claw_r");

    private static final class Drone {
        int id, legStart = Integer.MIN_VALUE;
        boolean builder;
        Act act = Act.LOST;
        double x0, y0, z0, x1, y1, z1;
        /** On this client's clock. */
        double start;
        int fly, hold;
        /** Which arc it flies: {@link Flight#ARCS}. */
        double arc = 1;
        ItemStack cargo = ItemStack.EMPTY;
        /** How far it was from the start of this leg when that came, and when. */
        double offX, offY, offZ, offAt = -1000;
        float yaw, roll;
        double yawAt = -1000;
    }

    private final Int2ObjectLinkedOpenHashMap<Drone> all = new Int2ObjectLinkedOpenHashMap<>();
    private final PartModel carrier = PartModel.get("carrier_drone"), builder = PartModel.get("builder_drone");
    private final PartModel.Options whole = new PartModel.Options(), plain = new PartModel.Options();
    private final double[] at = new double[5], was = new double[5];
    /** Ticks this client has run for, while not paused. */
    private long clock;

    Drones() {
        whole.skipBaked = false;
        plain.skipBaked = false;
        plain.hidden = STILL;
    }

    int count() {
        return all.size();
    }

    void clear() {
        all.clear();
    }

    void accept(CompoundTag tag) {
        int now = tag.getInt("now");
        if (tag.getBoolean("all")) all.clear();
        for (int id : tag.getIntArray("gone")) all.remove(id);
        int[] in = tag.getIntArray("legs");
        for (int i = 0; i + INTS <= in.length; i += INTS) {
            int start = in[i + 8];
            Drone d = all.get(in[i]);
            boolean fresh = d == null;
            if (fresh) all.put(in[i], d = new Drone());
            else if (d.legStart == start) continue;
            if (!fresh) where(d, clock, was);
            d.id = in[i];
            d.legStart = start;
            d.builder = (in[i + 1] & 1) != 0;
            d.act = ACTS[Mth.clamp(in[i + 1] >> 1 & 15, 0, ACTS.length - 1)];
            d.x0 = in[i + 2] / 8.0;
            d.y0 = in[i + 3] / 8.0;
            d.z0 = in[i + 4] / 8.0;
            d.x1 = in[i + 5] / 8.0;
            d.y1 = in[i + 6] / 8.0;
            d.z1 = in[i + 7] / 8.0;
            d.start = clock + (start - now);
            d.fly = Math.max(1, in[i + 9]);
            d.hold = in[i + 10];
            d.cargo = in[i + 11] == 0 ? ItemStack.EMPTY : new ItemStack(Item.byId(in[i + 11]), Math.max(1, Math.min(64, in[i + 12])));
            d.offAt = -1000;
            d.arc = arc(d);
            if (fresh) {
                d.yaw = (float) heading(d);
                continue;
            }
            where(d, clock, at);
            d.offX = was[0] - at[0];
            d.offY = was[1] - at[1];
            d.offZ = was[2] - at[2];
            // Too far to slide: it was lost for a while
            if (d.offX * d.offX + d.offY * d.offY + d.offZ * d.offZ < 64) d.offAt = clock;
        }
    }

    void tick() {
        clock++;
        if (clock % 5 == 0) hum();
        if (clock % 100 == 0) all.values().removeIf(d -> clock - d.start > d.fly + d.hold + STALE);
    }

    /** Those in the air buzz, a loaded one lower; those on their pads make the tower hum. */
    private void hum() {
        for (Drone d : all.values()) {
            where(d, clock, at);
            double over = clock - d.start - d.fly;
            if (d.act == Act.CHARGE && over >= 0) Loops.tell(Sounds.DRONE_TOWER, 0, d.id, at[0], at[1] - 1, at[2], 1, 0.6f);
            else if (d.act != Act.LOST) Loops.tell(Sounds.DRONE_FLY, 0, d.id, at[0], at[1], at[2], d.id < 0 ? 1.35f : d.cargo.isEmpty() ? 1.06f : 0.92f, d.id < 0 ? 0.4f : 0.8f);
            // It has just got there and reaches down
            if (over >= 0 && over < 5 && (d.act == Act.FETCH || d.act == Act.BRING)) {
                Level level = Minecraft.getInstance().level;
                if (level != null) Hum.tap(level, BlockPos.containing(at[0], at[1], at[2]), Sounds.DRONE_CLAW, 1, 0.95f + 0.1f * level.random.nextFloat());
            }
        }
    }

    private static double heading(Drone d) {
        return Math.toDegrees(Math.atan2(d.x1 - d.x0, d.z0 - d.z1));
    }

    /** The first arc that doesn't lead through rock or a roof, as in a cave; or the one with the least of it. */
    private double arc(Drone d) {
        Level level = Minecraft.getInstance().level;
        double dx = d.x1 - d.x0, dy = d.y1 - d.y0, dz = d.z1 - d.z0;
        int n = Mth.clamp((int) (Math.sqrt(dx * dx + dy * dy + dz * dz) * 0.8), 0, 24), least = Integer.MAX_VALUE;
        if (level == null || n < 3) return 1;
        double best = 1;
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (double arc : Flight.ARCS) {
            int hits = 0;
            // Not at the very ends: there are the chest, the tower and what is being built
            for (int i = 1; i < n && hits < least; i++) {
                Flight.sample(d.id, dx, dy, dz, (double) i / n, arc, at);
                cell.set(Mth.floor(d.x0 + at[0]), Mth.floor(d.y0 + at[1] + 0.3), Mth.floor(d.z0 + at[2]));
                if (level.getBlockState(cell).isSolidRender(level, cell)) hits++;
            }
            if (hits >= least) continue;
            least = hits;
            best = arc;
            if (hits == 0) break;
        }
        return best;
    }

    private void where(Drone d, double now, double[] out) {
        double t = (now - d.start) / d.fly;
        Flight.sample(d.id, d.x1 - d.x0, d.y1 - d.y0, d.z1 - d.z0, t, d.arc, out);
        out[0] += d.x0;
        out[1] += d.y0;
        out[2] += d.z0;
        double k = 1 - (now - d.offAt) / SLIDE;
        if (k <= 0 || k > 1) return;
        k = k * k * (3 - 2 * k);
        out[0] += d.offX * k;
        out[1] += d.offY * k;
        out[2] += d.offZ * k;
    }

    // ------------------------------------------------------------------ drawing

    void draw(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        Level level = Minecraft.getInstance().level;
        if (all.isEmpty() || level == null) return;
        double now = clock + partial;
        Vec3 eye = camera.getPosition();
        Vec3 look = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        List<Drone> far = new ArrayList<>();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        for (Drone d : all.values()) {
            where(d, now, at);
            double dx = at[0] - eye.x, dy = at[1] - eye.y, dz = at[2] - eye.z, dist = dx * dx + dy * dy + dz * dz;
            if (dist > FAR * FAR || dist > 9 && dx * look.x + dy * look.y + dz * look.z < -1) continue;
            if (dist > MID * MID) {
                far.add(d);
                continue;
            }
            int light = LevelRenderer.getLightColor(level, cell.set(Mth.floor(at[0]), Mth.floor(at[1] + 0.3), Mth.floor(at[2])));
            ps.pushPose();
            ps.translate(dx, dy, dz);
            draw(d, now, dist, ps, buffers, light, level);
            ps.popPose();
        }
        if (far.isEmpty()) return;
        TextureAtlasSprite s = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(WOOD);
        VertexConsumer out = buffers.getBuffer(Sheets.cutoutBlockSheet());
        for (Drone d : far) {
            where(d, now, at);
            int light = LevelRenderer.getLightColor(level, cell.set(Mth.floor(at[0]), Mth.floor(at[1] + 0.3), Mth.floor(at[2])));
            box(out, ps.last().pose(), (float) (at[0] - eye.x), (float) (at[1] - eye.y), (float) (at[2] - eye.z), s, light);
        }
    }

    private void draw(Drone d, double now, double dist, PoseStack ps, MultiBufferSource buffers, int light, Level level) {
        double over = now - d.start - d.fly;
        boolean sits = d.act == Act.CHARGE && over >= 0;
        float time = (float) (now / 20 + d.id * 0.137 % 1);
        // Turns to the new heading over a few ticks, and leans into the turn
        double pitch = at[4];
        if (d.act != Act.CHARGE && (d.x1 - d.x0) * (d.x1 - d.x0) + (d.z1 - d.z0) * (d.z1 - d.z0) > 0.05) {
            double passed = Math.min(5, now - d.yawAt);
            float left = Mth.wrapDegrees((float) at[3] - d.yaw), by = left * (float) (1 - Math.pow(0.72, Math.max(0, passed)));
            d.yaw += by;
            d.roll += (Mth.clamp(left * 0.35f, -24, 24) - d.roll) * (float) Math.min(1, Math.max(0, passed) * 0.3);
        } else {
            d.roll *= 0.9f;
        }
        d.yawAt = now;
        if (!sits) ps.translate(0, 0.03 * Mth.sin(time * 5 + d.id), 0);
        ps.mulPose(Axis.YP.rotationDegrees(-d.yaw));
        // Those that live in somebody's armour
        if (d.id < 0) ps.scale(SMALL, SMALL, SMALL);
        ps.translate(0, 0.3, 0);
        ps.mulPose(Axis.XP.rotationDegrees((float) -pitch));
        ps.mulPose(Axis.ZP.rotationDegrees(-d.roll));
        ps.translate(-0.5, -0.3, -0.5);

        PartModel model = d.builder ? builder : carrier;
        if (!model.hasBone("body")) {
            // No model yet: its picture will do
            ps.translate(0.5, 0.35, 0.5);
            Minecraft.getInstance().getItemRenderer().renderStatic(new ItemStack((d.builder ? DroneContent.BUILDER : DroneContent.CARRIER).get()), ItemDisplayContext.GROUND,
                    light, OverlayTexture.NO_OVERLAY, ps, buffers, level, 0);
            return;
        }
        boolean full = dist < NEAR * NEAR;
        PartModel.Options o = full ? whole : plain;
        o.mixAnim = null;
        o.mix = 0;
        o.glow = sits ? 0.5f + 0.5f * Mth.sin(time * 3) : 1;
        if (over > -2 && over < d.hold + 4 && full) {
            // Over its chest the claws close; over a block the hammer falls
            String act = d.act == Act.WORK ? "build" : "grab";
            if ((d.act == Act.WORK || d.act == Act.FETCH || d.act == Act.BRING) && model.hasAnim(act)) {
                o.mixAnim = act;
                o.mixTime = (float) (over + 2) / 20;
                o.mix = 0.5f;
            }
        }
        model.render(ps, buffers, light, OverlayTexture.NO_OVERLAY, sits ? "idle" : "fly", time, o);
        if (d.cargo.isEmpty() || dist > CARGO * CARGO) return;
        ps.pushPose();
        if (!model.bone(sits ? "idle" : "fly", time, "item", ps, o)) ps.translate(0.5, 0, 0.5);
        ps.translate(0, 0.02, 0);
        ps.scale(0.42f, 0.42f, 0.42f);
        Minecraft.getInstance().getItemRenderer().renderStatic(d.cargo, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, ps, buffers, level, d.id);
        ps.popPose();
    }

    /** Far away a drone is a small wooden box: top, bottom and four sides. */
    private static void box(VertexConsumer out, Matrix4f m, float x, float y, float z, TextureAtlasSprite s, int light) {
        float a = 0.28f, h = 0.34f, lo = 0.12f;
        float u0 = s.getU0(), u1 = s.getU1(), v0 = s.getV0(), v1 = s.getV1();
        quad(out, m, x - a, y + h, z - a, x - a, y + h, z + a, x + a, y + h, z + a, x + a, y + h, z - a, 0xFFFFFFFF, u0, u1, v0, v1, light);
        quad(out, m, x - a, y + lo, z + a, x - a, y + lo, z - a, x + a, y + lo, z - a, x + a, y + lo, z + a, 0xFF808080, u0, u1, v0, v1, light);
        quad(out, m, x - a, y + h, z + a, x - a, y + lo, z + a, x + a, y + lo, z + a, x + a, y + h, z + a, 0xFFCCCCCC, u0, u1, v0, v1, light);
        quad(out, m, x + a, y + h, z - a, x + a, y + lo, z - a, x - a, y + lo, z - a, x - a, y + h, z - a, 0xFFCCCCCC, u0, u1, v0, v1, light);
        quad(out, m, x + a, y + h, z + a, x + a, y + lo, z + a, x + a, y + lo, z - a, x + a, y + h, z - a, 0xFF999999, u0, u1, v0, v1, light);
        quad(out, m, x - a, y + h, z - a, x - a, y + lo, z - a, x - a, y + lo, z + a, x - a, y + h, z + a, 0xFF999999, u0, u1, v0, v1, light);
    }

    private static void quad(VertexConsumer out, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3,
                             int color, float u0, float u1, float v0, float v1, int light) {
        point(out, m, x0, y0, z0, color, u0, v0, light);
        point(out, m, x1, y1, z1, color, u0, v1, light);
        point(out, m, x2, y2, z2, color, u1, v1, light);
        point(out, m, x3, y3, z3, color, u1, v0, light);
    }

    private static void point(VertexConsumer out, Matrix4f m, float x, float y, float z, int color, float u, float v, int light) {
        float px = m.m00() * x + m.m10() * y + m.m20() * z + m.m30(), py = m.m01() * x + m.m11() * y + m.m21() * z + m.m31(),
                pz = m.m02() * x + m.m12() * y + m.m22() * z + m.m32();
        out.addVertex(px, py, pz, color, u, v, OverlayTexture.NO_OVERLAY, light, 0, 1, 0);
    }
}
