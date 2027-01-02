package io.github.pirut.clamorworks.client.drone;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.Parts;
import io.github.pirut.clamorworks.plan.PlanContent;
import io.github.pirut.clamorworks.plan.PlanNet;
import io.github.pirut.clamorworks.plan.PlanRef;
import io.github.pirut.clamorworks.plan.PlanShapes;
import io.github.pirut.lib.ClientHooks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** Working with a plan or a marker in hand: dragging boxes, the preview that follows the crosshair, turning and mirroring it. Render thread only. */
public final class PlanClient {
    private static final String KEYS = "key.categories.clamorworks";
    private static final KeyMapping TURN = new KeyMapping("key.clamorworks.plan_turn", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, KEYS),
            FLIP = new KeyMapping("key.clamorworks.plan_flip", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, KEYS),
            UNDO = new KeyMapping("key.clamorworks.plan_undo", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, KEYS);
    private static final double REACH = 64, IN_THE_AIR = 5;
    private static final int COPY = 0xFF8FC8FF, DOWN = 0xFFD0563A, UP = 0xFF6FB093, ERASE = 0xFFE6E6E6, BLOCKED = 0xFFE0442A;
    private static final int MOST_BLOCKED = 250;

    /** Plans this client has seen, and those it has asked for. */
    private static final Map<Long, PlanShape> SHAPES = new LinkedHashMap<>();
    private static final Set<Long> ASKED = new HashSet<>(), LOST = new HashSet<>();

    /** A plan turned one way, ready to draw. */
    private record Preview(long id, Turn turn, GhostMesh mesh, BlockState[] states) {}

    private static Preview preview;
    private static BlockPos first;
    private static Turn turn = Turn.NONE;
    /** What the upgrade marker does; and whether either marker erases. */
    private static int step = PlanNet.MARK_UP;
    private static boolean erase;
    /** The use key was let go since the last click. */
    private static boolean armed = true;
    private static Item held;
    private static final List<BlockPos> blocked = new ArrayList<>();
    private static int age;

    static void init() {
        ClientHooks.key(TURN, () -> {
            if (ref() != null) turn = Screen.hasShiftDown() ? turn.counterClockwise() : turn.clockwise();
        });
        ClientHooks.key(FLIP, () -> {
            LocalPlayer p = Minecraft.getInstance().player;
            if (ref() != null && p != null) turn = turn.flipped(p.getDirection().getAxis() == Direction.Axis.Z);
        });
        ClientHooks.key(UNDO, () -> {
            if (tool() != null) PlanNet.plain("undo");
        });
        PlanContent.onClick(PlanClient::click);
        PlanNet.clientPlan = PlanClient::arrived;
    }

    static void clear() {
        SHAPES.clear();
        ASKED.clear();
        LOST.clear();
        blocked.clear();
        preview = null;
        first = null;
    }

    // ------------------------------------------------------------------ plans from the server

    private static void arrived(CompoundTag tag) {
        long id = tag.getLong("id");
        ASKED.remove(id);
        try {
            if (!tag.contains("plan")) throw new IllegalStateException();
            SHAPES.put(id, PlanText.unpack(tag.getByteArray("plan")).get(0).shape());
            if (SHAPES.size() > 60) SHAPES.remove(SHAPES.keySet().iterator().next());
        } catch (PlanText.Bad | IllegalStateException e) {
            LOST.add(id);
        }
    }

    /** A plan's contents, or null while they are on the way. */
    @Nullable
    public static PlanShape shape(long id) {
        PlanShape s = SHAPES.get(id);
        if (s == null && !LOST.contains(id) && ASKED.add(id)) PlanNet.get(id);
        return s;
    }

    public static boolean lost(long id) {
        return LOST.contains(id);
    }

    // ------------------------------------------------------------------ what is in hand

    @Nullable
    private static ItemStack tool() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return null;
        ItemStack s = p.getMainHandItem();
        return s.is(PlanContent.PLAN.get()) || s.is(PlanContent.BOOK.get()) || s.is(PlanContent.TAKE_DOWN.get()) || s.is(PlanContent.UPGRADE.get()) ? s : null;
    }

    @Nullable
    private static PlanRef ref() {
        ItemStack s = tool();
        return s == null ? null : PlanRef.of(s);
    }

    private static boolean boxing(ItemStack s) {
        return s.is(PlanContent.PLAN.get()) ? PlanRef.of(s) == null : !s.is(PlanContent.BOOK.get());
    }

    static Turn turn() {
        return turn;
    }

    static void turn(Turn t) {
        turn = t;
    }

    // ------------------------------------------------------------------ clicks

    private static void click() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        ItemStack s = tool();
        // Holding the button down counts once
        if (!armed || p == null || s == null || mc.screen != null) return;
        armed = false;
        boolean sneak = p.isSecondaryUseActive();
        PlanRef ref = PlanRef.of(s);
        if (s.is(PlanContent.BOOK.get()) && (sneak || ref == null)) {
            mc.setScreen(new BookScreen());
        } else if (ref != null) {
            if (sneak) mc.setScreen(new PlanScreen(null));
            else PlanNet.paste(target(p), turn);
        } else if (sneak) {
            if (first != null) {
                first = null;
                say(Txt.of("plan.cancelled", "Box cancelled"));
            } else if (s.is(PlanContent.PLAN.get())) {
                mc.setScreen(new PlanScreen(null));
            } else {
                mode(s);
            }
        } else if (first == null) {
            first = aimed(p);
            say(Txt.of("plan.second", "Now the opposite corner. Sneak and use to cancel"));
        } else {
            BlockPos second = aimed(p);
            if (s.is(PlanContent.PLAN.get())) PlanNet.copy(first, second);
            else PlanNet.mark(first, second, erase ? PlanNet.MARK_ERASE : s.is(PlanContent.TAKE_DOWN.get()) ? PlanNet.MARK_DOWN : step);
            first = null;
        }
    }

    /** The next thing a marker can do. */
    private static void mode(ItemStack s) {
        if (erase) {
            erase = false;
            step = PlanNet.MARK_UP;
        } else if (s.is(PlanContent.TAKE_DOWN.get()) || step == PlanNet.MARK_LOWER) {
            erase = true;
        } else {
            step++;
        }
        say(mode(s.is(PlanContent.TAKE_DOWN.get())));
    }

    private static Component mode(boolean takeDown) {
        if (erase) return Txt.of("plan.mode.erase", "Forgets plans and marks in a box");
        if (takeDown) return Txt.of("plan.mode.down", "Marks blocks to be taken down");
        return switch (step) {
            case PlanNet.MARK_TOP -> Txt.of("plan.mode.top", "Changes blocks for the best of their kind");
            case PlanNet.MARK_LOWER -> Txt.of("plan.mode.lower", "Changes blocks for the next worse");
            default -> Txt.of("plan.mode.up", "Changes blocks for the next better");
        };
    }

    private static void say(Component c) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(c, true);
    }

    /** The block under the crosshair, or a place in the air ahead. */
    private static BlockPos aimed(LocalPlayer p) {
        HitResult hit = p.pick(REACH, 1, false);
        return hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b.getBlockPos().immutable()
                : BlockPos.containing(p.getEyePosition().add(p.getLookAngle().scale(IN_THE_AIR)));
    }

    /** Where the middle of a plan's bottom goes. */
    private static BlockPos target(LocalPlayer p) {
        HitResult hit = p.pick(REACH, 1, false);
        if (!(hit instanceof BlockHitResult b) || hit.getType() != HitResult.Type.BLOCK) return BlockPos.containing(p.getEyePosition().add(p.getLookAngle().scale(IN_THE_AIR * 2)));
        return p.level().getBlockState(b.getBlockPos()).canBeReplaced() ? b.getBlockPos().immutable() : b.getBlockPos().relative(b.getDirection());
    }

    private static BlockPos corner(BlockPos target, PlanShape shape) {
        return target.offset(-(turn.width(shape.sx, shape.sz) - 1) / 2, 0, -(turn.depth(shape.sx, shape.sz) - 1) / 2);
    }

    // ------------------------------------------------------------------ every tick

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) return;
        if (!mc.options.keyUse.isDown()) armed = true;
        ItemStack s = tool();
        Item now = s == null ? null : s.getItem();
        if (now != held) {
            held = now;
            first = null;
            if (s != null) say(hint(s));
        }
        if (s == null || ++age % 5 != 0) return;
        blocked.clear();
        PlanRef ref = PlanRef.of(s);
        PlanShape shape = ref == null ? null : shape(ref.id());
        if (shape == null || preview == null || preview.id != ref.id() || !preview.turn.equals(turn) || ref.clear()) return;
        BlockPos at = corner(target(p), shape);
        for (int i = 0; i < shape.size() && blocked.size() < MOST_BLOCKED; i++) {
            BlockState want = preview.states[shape.state(i)];
            if (want == null) continue;
            BlockPos c = at.offset(turn.x(shape.x(i), shape.z(i), shape.sx, shape.sz), shape.y(i), turn.z(shape.x(i), shape.z(i), shape.sx, shape.sz));
            BlockState there = p.level().getBlockState(c);
            if (!there.canBeReplaced() && !Parts.same(there, want)) blocked.add(c);
        }
    }

    private static Component hint(ItemStack s) {
        if (s.is(PlanContent.TAKE_DOWN.get()) || s.is(PlanContent.UPGRADE.get())) return mode(s.is(PlanContent.TAKE_DOWN.get()));
        if (PlanRef.of(s) != null) return Txt.of("plan.hint_paste", "Use to paste. %s turns it, %s mirrors it, %s takes it back",
                TURN.getTranslatedKeyMessage(), FLIP.getTranslatedKeyMessage(), UNDO.getTranslatedKeyMessage());
        return s.is(PlanContent.BOOK.get()) ? Txt.of("plan.hint_book", "Use to open") : Txt.of("plan.hint_copy", "Use on two corners of what you want to copy");
    }

    // ------------------------------------------------------------------ drawing

    static void draw(PoseStack ps, MultiBufferSource buffers, Camera camera, float partial) {
        LocalPlayer p = Minecraft.getInstance().player;
        ItemStack s = tool();
        if (p == null || s == null) return;
        Vec3 eye = camera.getPosition();
        PlanRef ref = PlanRef.of(s);
        if (ref != null) {
            PlanShape shape = shape(ref.id());
            if (shape != null) paste(shape, ref, target(p), ps, buffers, eye);
            return;
        }
        if (!boxing(s)) return;
        BlockPos a = first == null ? aimed(p) : first, b = aimed(p);
        int color = erase && !s.is(PlanContent.PLAN.get()) ? ERASE : s.is(PlanContent.PLAN.get()) ? COPY : s.is(PlanContent.TAKE_DOWN.get()) ? DOWN : UP;
        double g = 0.02, x0 = Math.min(a.getX(), b.getX()) - g, y0 = Math.min(a.getY(), b.getY()) - g, z0 = Math.min(a.getZ(), b.getZ()) - g,
                x1 = Math.max(a.getX(), b.getX()) + 1 + g, y1 = Math.max(a.getY(), b.getY()) + 1 + g, z1 = Math.max(a.getZ(), b.getZ()) + 1 + g;
        if (first != null) Boxed.sides(ps, buffers, eye, x0, y0, z0, x1, y1, z1, color & 0xFFFFFF | 0x28000000, true);
        Boxed.edges(ps, buffers, eye, x0, y0, z0, x1, y1, z1, color);
    }

    private static void paste(PlanShape shape, PlanRef ref, BlockPos target, PoseStack ps, MultiBufferSource buffers, Vec3 eye) {
        if (preview == null || preview.id != ref.id() || !preview.turn.equals(turn)) preview = make(ref.id(), shape);
        BlockPos at = corner(target, shape);
        ps.pushPose();
        ps.translate(at.getX() - eye.x, at.getY() - eye.y, at.getZ() - eye.z);
        preview.mesh.draw(ps, buffers, 0.7f, -1);
        ps.popPose();
        GhostWorld.odd(preview.mesh, at.getX(), at.getY(), at.getZ(), ps, buffers, eye, 0.7f, 120);
        int w = turn.width(shape.sx, shape.sz), d = turn.depth(shape.sx, shape.sz);
        Boxed.edges(ps, buffers, eye, at.getX() - 0.03, at.getY() - 0.03, at.getZ() - 0.03, at.getX() + w + 0.03, at.getY() + shape.sy + 0.03, at.getZ() + d + 0.03, COPY);
        for (BlockPos c : blocked) Boxed.edges(ps, buffers, eye, c.getX() - 0.01, c.getY() - 0.01, c.getZ() - 0.01, c.getX() + 1.01, c.getY() + 1.01, c.getZ() + 1.01, BLOCKED);
    }

    private static Preview make(long id, PlanShape shape) {
        BlockState[] states = PlanShapes.states(shape);
        Mirror mirror = turn.mirror() ? Mirror.FRONT_BACK : Mirror.NONE;
        Rotation rotation = Rotation.values()[turn.quarter()];
        for (int i = 0; i < states.length; i++) if (states[i] != null) states[i] = Parts.plain(states[i].mirror(mirror).rotate(rotation));
        GhostMesh.Maker m = new GhostMesh.Maker();
        for (int i = 0; i < shape.size(); i++) {
            BlockState s = states[shape.state(i)];
            if (s != null) m.add(turn.x(shape.x(i), shape.z(i), shape.sx, shape.sz), shape.y(i), turn.z(shape.x(i), shape.z(i), shape.sx, shape.sz), s);
        }
        return new Preview(id, turn, m.make(Minecraft.getInstance().level, 0, 0, 0), states);
    }

    /** For a screen: a plan as text, and the other way round. Null if there is none in it. */
    static String text(List<PlanRef> refs) {
        List<PlanText.Named> out = new ArrayList<>();
        for (PlanRef r : refs) {
            PlanShape s = shape(r.id());
            if (s != null) out.add(new PlanText.Named(r.name(), r.icon(), s));
        }
        return out.isEmpty() ? null : PlanText.write(out);
    }

    /** How many of each item the player has on them, for the list of materials. */
    static Map<Item, Integer> pockets() {
        Map<Item, Integer> out = new HashMap<>();
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) for (int i = 0; i < p.getInventory().getContainerSize(); i++) out.merge(p.getInventory().getItem(i).getItem(), p.getInventory().getItem(i).getCount(), Integer::sum);
        return out;
    }

    private PlanClient() {}
}
