package io.github.pirut.microcosm.client;

import com.mojang.math.Axis;
import io.github.pirut.microcosm.ShrinkRayItem;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.Waymark;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** A brass compass and a swatch of the banner in the upper left corner. */
public final class WaymarkHud {
    private static final int BRASS = 0xFFE0B86E, CREAM = 0xFFFFF2CF, INK = 0xED14232B;

    private WaymarkHud() {}

    public static void render(GuiGraphics gui) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null || player.level() != mc.level || mc.options.hideGui
                || mc.getDebugOverlay().showDebugScreen()
                || mc.screen != null || mc.getCameraEntity() != player || !player.isAlive() || player.isSpectator()
                || player.getScale() < 0.999F || Handoff.holding()) return;
        Waymark mark = held(player.getMainHandItem());
        if (mark == null) mark = held(player.getOffhandItem());
        if (mark == null) return;

        Vec3 delta = mark.offset(mc.level.dimension(), player.position(), Slots.CLIENT);
        Component label;
        if (delta == null) {
            if (mark.dimension().equals(mc.level.dimension())) return; // The local slot has yet to arrive.
            label = Component.translatable("microcosm.waymark.overworld");
        } else {
            var distance = Component.translatable(Shrinking.inside(player)
                    ? "microcosm.waymark.tiny" : "microcosm.waymark.normal", number(delta.length()));
            if (Math.abs(delta.y) >= 1) {
                distance.append(Component.translatable(delta.y > 0 ? "microcosm.waymark.up" : "microcosm.waymark.down",
                        number(Math.abs(delta.y))));
            }
            label = distance;
        }

        int textX = delta == null ? 26 : 46, right = textX + mc.font.width(label) + 6;
        gui.fill(7, 6, right - 1, 28, BRASS);
        gui.fill(6, 7, right, 27, INK);
        banner(gui, mark.color().getTextureDiffuseColor() | 0xFF000000);
        if (delta != null) compass(gui, delta, mc.gameRenderer.getMainCamera().getYRot());
        gui.drawString(mc.font, label, textX, 13, CREAM);
    }

    private static @Nullable Waymark held(ItemStack stack) {
        return stack.getItem() instanceof ShrinkRayItem ? Waymark.read(stack) : null;
    }

    private static String number(double blocks) {
        if (blocks >= 10) return Long.toString(Math.round(blocks));
        return Double.toString(Math.round(blocks * 100) / 100.0);
    }

    private static void banner(GuiGraphics gui, int cloth) {
        gui.fill(10, 10, 21, 12, BRASS);
        gui.fill(11, 12, 20, 24, CREAM);
        gui.fill(12, 12, 19, 23, cloth);
        gui.fill(12, 12, 19, 14, 0x55000000);
        gui.fill(13, 14, 14, 22, 0x44FFFFFF);
    }

    private static void compass(GuiGraphics gui, Vec3 delta, float yaw) {
        var pose = gui.pose();
        pose.pushPose();
        pose.translate(33, 17, 0);
        gui.fill(-1, -9, 1, -7, BRASS);
        gui.fill(-1, 7, 1, 9, BRASS);
        gui.fill(-9, -1, -7, 1, BRASS);
        gui.fill(7, -1, 9, 1, BRASS);
        if (delta.horizontalDistanceSqr() >= 0.01) {
            // Yaw zero faces +Z. On the dial, straight up is ahead and clockwise is right.
            float angle = (float) Math.atan2(-delta.x, delta.z) - (float) Math.toRadians(yaw);
            pose.mulPose(Axis.ZP.rotation(angle));
            gui.fill(-1, 0, 1, 6, 0xFF7098A2);
            gui.fill(-1, -6, 1, 1, CREAM);
            gui.fill(-2, -4, 2, -2, CREAM);
            gui.fill(-3, -3, 3, -1, CREAM);
        }
        gui.fill(-1, -1, 1, 1, BRASS);
        pose.popPose();
    }
}
