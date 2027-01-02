package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.settings.SettingsFiles;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** Alerts on the client: a note in the corner with an arrow that points to the place, and which kinds the player doesn't want to hear of. */
public final class AlertView {
    public static final KeyMapping LEDGER = new KeyMapping("key.clamorworks.ledger", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, "key.categories.clamorworks"),
            MAP = new KeyMapping("key.clamorworks.map", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "key.categories.clamorworks");

    private static final Works.Alert[] KINDS = Works.Alert.values();

    static Component name(Works.Alert a) {
        return switch (a) {
            case ATTACKED -> Txt.of("alert.attacked", "Under attack");
            case DESTROYED -> Txt.of("alert.destroyed", "Destroyed");
            case NO_POWER -> Txt.of("alert.no_power", "Too little power");
            case NO_AMMO -> Txt.of("alert.no_ammo", "Out of ammunition");
            case NO_FUEL -> Txt.of("alert.no_fuel", "Out of fuel");
            case TRAIN_STUCK -> Txt.of("alert.train_stuck", "Train stuck");
            case ALARM -> Txt.of("alert.alarm", "Alarm");
            case DRONES_SHORT -> Txt.of("alert.drones_short", "Drones can't find");
            case TRAIN_ATTACKED -> Txt.of("alert.train_attacked", "Train under attack");
            case BADLY_HURT -> Txt.of("alert.badly_hurt", "About to break");
            case AT_PORTAL -> Txt.of("alert.at_portal", "Waiting at a portal");
        };
    }

    static int color(Works.Alert a) {
        return switch (a) {
            case ATTACKED, DESTROYED, TRAIN_ATTACKED, BADLY_HURT -> 0xFFE0523A;
            case ALARM -> 0xFFF6D24A;
            default -> Theme.FIRE;
        };
    }

    private static Item icon(Works.Alert a) {
        return switch (a) {
            case ATTACKED -> Items.IRON_SWORD;
            case DESTROYED -> Items.TNT;
            case NO_POWER -> Items.REDSTONE_TORCH;
            case NO_AMMO -> Items.ARROW;
            case NO_FUEL -> Items.COAL;
            case TRAIN_STUCK -> Items.MINECART;
            case ALARM -> Items.NOTE_BLOCK;
            case DRONES_SHORT -> Items.CHEST;
            case TRAIN_ATTACKED -> Items.SHIELD;
            case BADLY_HURT -> Items.ANVIL;
            case AT_PORTAL -> Items.OBSIDIAN;
        };
    }

    // ------------------------------------------------------------------ which ones are told

    /** Its row in {@link AllSettings}. */
    private static String key(Works.Alert a) {
        return "tell_" + a.name().toLowerCase(Locale.ROOT);
    }

    /** Every kind has to be there, or nobody could switch it off. */
    public static void checkSettings() {
        for (Works.Alert a : KINDS) if (AllSettings.find(key(a)) == null) Clamorworks.LOG.error("There is no setting {}", key(a));
    }

    static boolean muted(Works.Alert a) {
        Setting tell = AllSettings.find(key(a));
        return tell != null && !tell.on();
    }

    static void mute(Works.Alert a, boolean mute) {
        AllSettings.change(Setting.Side.OWN, Map.of(key(a), String.valueOf(!mute)));
        SettingsFiles.save(Setting.Side.OWN);
    }

    // ------------------------------------------------------------------ notes

    public static void alert(CompoundTag tag) {
        int k = tag.getInt("kind");
        if (k < 0 || k >= KINDS.length || muted(KINDS[k])) return;
        Component what = Component.Serializer.fromJson(tag.getString("what"), RegistryAccess.EMPTY);
        Minecraft mc = Minecraft.getInstance();
        mc.getToasts().addToast(new Note(KINDS[k], Spot.get(tag, "pos"), what == null ? Component.empty() : what));
        mc.getSoundManager().play(SimpleSoundInstance.forUI((urgent(KINDS[k]) ? Sounds.NOTICE_ALARM : Sounds.NOTICE_ALERT).get(), 1, 1));
    }

    /** What can't wait. */
    private static boolean urgent(Works.Alert a) {
        return switch (a) {
            case ATTACKED, DESTROYED, ALARM, TRAIN_ATTACKED, BADLY_HURT -> true;
            default -> false;
        };
    }

    private record Note(Works.Alert kind, BlockPos at, Component what) implements Toast {
        private static final ResourceLocation BACKGROUND = ResourceLocation.withDefaultNamespace("toast/advancement");
        private static final long SHOWN_FOR = 6000;
        private static final int USUAL = 160, WIDEST = 236, HIGH = 32;

        /** As wide as the words need: which train it is and what it waits for should both be there to read. */
        @Override
        public int width() {
            return Math.max(USUAL, Math.min(WIDEST, 64 + Math.max(Ui.font().width(name(kind)), Ui.font().width(what))));
        }

        @Override
        public Visibility render(GuiGraphics g, ToastComponent toasts, long shown) {
            // The game's own plate, its plain middle drawn twice if it has to be wider
            int half = USUAL / 2, rest = width() - half;
            g.blitSprite(BACKGROUND, USUAL, HIGH, 0, 0, 0, 0, half, HIGH);
            g.blitSprite(BACKGROUND, USUAL, HIGH, USUAL - rest, 0, half, 0, rest, HIGH);
            Ui.item(g, new ItemStack(icon(kind)), 8, 8);
            Ui.clipped(g, name(kind), 30, 7, width() - 62, color(kind));
            Ui.clipped(g, what, 30, 18, width() - 62, Theme.WHITE);
            LocalPlayer p = toasts.getMinecraft().player;
            if (p != null) {
                double dx = at.getX() + 0.5 - p.getX(), dz = at.getZ() + 0.5 - p.getZ();
                int far = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                // 0 = straight ahead, clockwise
                double turn = Math.toDegrees(Math.atan2(-dx, dz)) - p.getYRot();
                arrow(g, width() - 18, 11, Math.floorMod((int) Math.round(turn / 45), 8), color(kind));
                String n = String.valueOf(far);
                Ui.text(g, n, width() - 17 - Ui.font().width(n) / 2, 19, 0xFFAAAAAA);
            }
            return shown < SHOWN_FOR * toasts.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
        }
    }

    private static final String[] UP = {"...#...", "..###..", ".#####.", "...#...", "...#...", "...#...", "......."};
    private static final String[] SLANT = {".......", "..#####", "....###", "...#.##", "..#...#", ".#.....", "......."};

    /** A 7 x 7 arrow round a middle, in one of eight directions: 0 up, then clockwise. */
    static void arrow(GuiGraphics g, int cx, int cy, int way, int color) {
        String[] rows = way % 2 == 0 ? UP : SLANT;
        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 7; x++) {
                if (rows[y].charAt(x) != '#') continue;
                int px = x - 3, py = y - 3;
                for (int i = 0; i < way / 2; i++) {
                    int t = px;
                    px = -py;
                    py = t;
                }
                Ui.fill(g, cx + px, cy + py, 1, 1, color);
            }
        }
    }

    /** The direction of a yaw on a map with north up, as for {@link #arrow}. */
    static int way(float yaw) {
        return Math.floorMod(Math.round(Mth.wrapDegrees(yaw + 180) / 45), 8);
    }

    private AlertView() {}
}
