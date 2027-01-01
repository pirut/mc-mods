package io.github.pirut.clamorworks.settings;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import io.github.pirut.lib.Net;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** The server's settings on their way to players who look at them, and back from those who may change them. */
public final class SettingsNet {
    private static final ResourceLocation ASK = Clamorworks.id("settings_ask"), SET = Clamorworks.id("settings_set"), TELL = Clamorworks.id("settings");

    /** On the client: what the server says. {@code values} by id, {@code may} change them, {@code open} the screen. */
    public static Consumer<CompoundTag> onTell = t -> {};

    public static void init() {
        Net.toClient(TELL, t -> onTell.accept(t));
        Net.toServer(ASK, (player, t) -> tell(player, false));
        Net.toServer(SET, (player, t) -> {
            if (!may(player)) {
                // Their screen shows what isn't so
                tell(player, false);
                return;
            }
            CompoundTag values = t.getCompound("values");
            Map<String, String> to = new HashMap<>();
            for (Setting s : AllSettings.of(Side.WORLD)) if (values.contains(s.id, Tag.TAG_STRING)) to.put(s.id, values.getString(s.id));
            change(player.server, to, player.getGameProfile().getName());
            tell(player, false);
        });
    }

    /** Operators, and whoever opened the world on their own computer: the file is theirs. */
    public static boolean may(ServerPlayer player) {
        return player.hasPermissions(2) || player.server.isSingleplayerOwner(player.getGameProfile());
    }

    /** Takes new values on the server, writes them down and tells everybody. Returns what really changed. */
    public static List<Setting> change(MinecraftServer server, Map<String, String> to, String who) {
        List<Setting> changed = AllSettings.change(Side.WORLD, to);
        if (changed.isEmpty()) return changed;
        for (Setting s : changed) Clamorworks.LOG.info("{} has set {} to {}", who, s.id, s.value());
        SettingsFiles.save(Side.WORLD);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) tell(p, false);
        return changed;
    }

    /** {@code open}: and shows them the screen. */
    public static void tell(ServerPlayer player, boolean open) {
        CompoundTag t = new CompoundTag(), values = new CompoundTag();
        AllSettings.now(Side.WORLD).forEach(values::putString);
        t.put("values", values);
        t.putBoolean("may", may(player));
        t.putBoolean("open", open);
        Net.send(player, TELL, t);
    }

    static boolean canShow(ServerPlayer player) {
        return Net.canSend(player, TELL);
    }

    // ------------------------------------------------------------------ from the client

    public static void ask() {
        Net.sendToServer(ASK, new CompoundTag());
    }

    public static void set(Map<String, String> to) {
        CompoundTag t = new CompoundTag(), values = new CompoundTag();
        to.forEach(values::putString);
        t.put("values", values);
        Net.sendToServer(SET, t);
    }

    private SettingsNet() {}
}
