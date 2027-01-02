package io.github.pirut.clamorworks.client.settings;

import io.github.pirut.clamorworks.client.logic.AlertView;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import io.github.pirut.clamorworks.settings.SettingsFiles;
import io.github.pirut.clamorworks.settings.SettingsNet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The settings as the client sees them. In a world the server's count, which are asked for and sent there when they are changed; on the
 * title screen it is this computer's own file, for the worlds that are played on it.
 */
public final class SettingsView {
    /** What the server has said last; null before it has said anything, and outside of worlds. */
    private static Map<String, String> told;
    private static boolean may;

    public static void init() {
        SettingsFiles.load(Side.OWN);
        AlertView.checkSettings();
        SettingsNet.onTell = SettingsView::told;
    }

    /** For the loaders' lists of mods. */
    public static Screen screen(Screen back) {
        return new SettingsScreen(back);
    }

    private static void told(CompoundTag t) {
        CompoundTag values = t.getCompound("values");
        Map<String, String> now = new HashMap<>();
        for (Setting s : AllSettings.of(Side.WORLD)) {
            // A server with another version of the mod may know other settings than we do
            String v = values.contains(s.id, Tag.TAG_STRING) ? s.read(values.getString(s.id)) : null;
            if (v != null) now.put(s.id, v);
        }
        told = now;
        may = t.getBoolean("may");
        if (t.getBoolean("open")) Minecraft.getInstance().setScreen(new SettingsScreen(null));
    }

    static boolean inWorld() {
        return Minecraft.getInstance().level != null;
    }

    /** When the screen opens: what was told in another world doesn't count here. */
    static void ask() {
        told = null;
        may = false;
        if (inWorld()) SettingsNet.ask();
    }

    /** A setting's value, or null while nothing is known of it. */
    static String value(Setting s) {
        if (s.side == Side.OWN || !inWorld()) return s.value();
        return told == null ? null : told.get(s.id);
    }

    static Map<String, String> world() {
        return inWorld() ? told == null ? Map.of() : told : AllSettings.now(Side.WORLD);
    }

    static boolean may(Side side) {
        return side == Side.OWN || !inWorld() || may;
    }

    /** Whether the server's answer is still on its way. */
    static boolean waiting() {
        return inWorld() && told == null;
    }

    static void change(Side side, Map<String, String> to) {
        if (!may(side)) return;
        if (side == Side.WORLD && inWorld()) {
            // Shown at once; the server says what has come of it
            if (told != null) told.putAll(to);
            SettingsNet.set(to);
            return;
        }
        AllSettings.change(side, to);
        SettingsFiles.save(side);
    }

    private SettingsView() {}
}
