package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Look;
import io.github.pirut.clamorworks.machine.MachineNet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * The label beside the crosshair while it is on one of our blocks: its name, what it is for, and how it is doing. The
 * last line comes from the server, which is asked again a few times a second while the player looks.
 */
public final class LookHud {
    private static final double REACH = 6;
    private static final int ASK_EVERY = 5, STALE = 40, WAIT = 2, GAP = 14, WIDEST = 170, GREY = 0xFFAAAAAA;

    private static BlockPos at;
    private static Component name, what, now;
    /** Ticks it has been looked at, and since the last answer. */
    private static int looked, age;

    /** An answer from the server. */
    public static void seen(BlockPos pos, Component text) {
        if (!pos.equals(at)) return;
        now = text;
        age = 0;
    }

    /** Every client tick in a level. */
    public static void tick() {
        BlockPos pos = target();
        if (pos == null) {
            at = null;
            return;
        }
        if (!pos.equals(at)) {
            at = pos;
            looked = age = 0;
            now = Look.still(Minecraft.getInstance().level.getBlockState(pos));
        }
        if (looked++ % ASK_EVERY == 0) MachineNet.lookAt(pos);
        if (++age > STALE) now = null;
    }

    /** The block of ours under the crosshair (for a big one its controller), or null. Sets the first two lines. */
    private static BlockPos target() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null || mc.options.hideGui) return null;
        HitResult hit = player.pick(REACH, 1, false);
        if (hit.getType() != HitResult.Type.BLOCK || !(hit instanceof BlockHitResult block)) return null;
        BlockPos pos = BigBlock.resolve(mc.level, block.getBlockPos()).immutable();
        BlockState state = mc.level.getBlockState(pos);
        Component line = Look.what(mc.level, pos, state);
        if (line == null) return null;
        name = state.getBlock().getName();
        what = line;
        return pos;
    }

    /** Over the game's own HUD. */
    static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (at == null || looked < WAIT || mc.options.hideGui || mc.screen != null || mc.level == null || mc.getDebugOverlay().showDebugScreen()) return;
        Font font = mc.font;
        int left = g.guiWidth() / 2 + GAP, room = Math.min(WIDEST, g.guiWidth() - left - 6);
        List<FormattedCharSequence> first = font.split(name, room), second = font.split(what, room),
                third = now == null ? List.of() : font.split(now, room);
        int w = Math.max(width(font, first), Math.max(width(font, second), width(font, third)));
        int h = 10 * (first.size() + second.size() + third.size()) + (third.isEmpty() ? 0 : 2);
        int top = Math.max(6, g.guiHeight() / 2 - h / 2);
        TooltipRenderUtil.renderTooltipBackground(g, left, top, w, h, 0);
        int y = lines(g, font, first, left, top + 1, Theme.WHITE);
        y = lines(g, font, second, left, y, GREY);
        lines(g, font, third, left, y + 2, Theme.COPPER_LIGHT);
    }

    private static int width(Font font, List<FormattedCharSequence> lines) {
        int w = 0;
        for (FormattedCharSequence s : lines) w = Math.max(w, font.width(s));
        return w;
    }

    private static int lines(GuiGraphics g, Font font, List<FormattedCharSequence> lines, int x, int y, int color) {
        for (FormattedCharSequence s : lines) {
            g.drawString(font, s, x, y, color, true);
            y += 10;
        }
        return y;
    }

    private LookHud() {}
}
