package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Stamp;
import io.github.pirut.clamorworks.logic.Ties;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.lib.ClientHooks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The two keys that copy a block's settings and put them on others. The game itself has a use for C and X in creative mode, and on some
 * loaders a key only ever reaches one of those who want it: so the keyboard is asked as well.
 */
public final class StampKeys {
    private static final Press COPY = new Press(new KeyMapping(Stamp.COPY_KEY, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, "key.categories.clamorworks")),
            PASTE = new Press(new KeyMapping(Stamp.PASTE_KEY, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, "key.categories.clamorworks"));
    /** Ticks the paste key is held before it goes on by itself, from block to block as the player looks along them. */
    private static final int SWEEP = 7;

    /** One key: pressed since the last tick, by the game's word or the keyboard's. */
    private static final class Press {
        final KeyMapping key;
        private boolean told;
        /** Ticks it has been down; and since it last counted as pressed. */
        int down, since = 100;

        Press(KeyMapping key) {
            this.key = key;
        }

        /** True once for each press. */
        boolean pressed(Minecraft mc) {
            since++;
            down = held(mc) ? down + 1 : 0;
            // A tap between two ticks is only known to the game, one that another key's owner took only to the keyboard
            boolean now = down == 1 || told && since > 3;
            told = false;
            if (now) since = 0;
            return now;
        }

        private boolean held(Minecraft mc) {
            InputConstants.Key k = InputConstants.getKey(key.saveString());
            long window = mc.getWindow().getWindow();
            // With F3 they are the game's own shortcuts
            if (k.getValue() < 0 || InputConstants.isKeyDown(window, GLFW.GLFW_KEY_F3)) return false;
            return k.getType() == InputConstants.Type.MOUSE ? GLFW.glfwGetMouseButton(window, k.getValue()) == GLFW.GLFW_PRESS
                    : k.getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(window, k.getValue());
        }
    }

    /** The block the last paste went to. */
    private static BlockPos last;

    public static void init() {
        ClientHooks.key(COPY.key, () -> COPY.told = true);
        ClientHooks.key(PASTE.key, () -> PASTE.told = true);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        boolean copy = COPY.pressed(mc), paste = PASTE.pressed(mc);
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()) return;
        BlockPos at = copy || paste || PASTE.down > SWEEP ? target(mc) : null;
        if (at == null) return;
        BlockPos whole = BigBlock.resolve(mc.level, at).immutable();
        if (copy) {
            LogicNet.stamp(at, false);
        } else if (paste || !whole.equals(last)) {
            LogicNet.stamp(at, true);
            last = whole;
        }
    }

    /** The block the player looks at, if there is any sense in asking the server about it. */
    @Nullable
    private static BlockPos target(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos at = hit.getBlockPos(), whole = BigBlock.resolve(mc.level, at);
        BlockState state = mc.level.getBlockState(whole);
        return state.hasBlockEntity() || Ties.target(mc.level, at) != null ? at.immutable() : null;
    }

    private StampKeys() {}
}
