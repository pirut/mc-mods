package io.github.pirut.clamorworks.machine;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Text with its English written where it is used, so a missing language entry never shows a raw key. */
public final class Txt {
    /** {@code key} goes under "clamorworks."; {@code english} may hold %s for the arguments. */
    public static MutableComponent of(String key, String english, Object... args) {
        return Component.translatableWithFallback("clamorworks." + key, english, args);
    }

    private static final String BLOCK = "block.clamorworks.";
    /** The key that opens an item's page; the client declares it (client.screen.Handbook). */
    public static final String PAGE_KEY = "key.clamorworks.page";

    /**
     * Tooltip lines of an item or block: for a block first what it is for, in plain words ({@link Look#what}), then the
     * details, if the language file has any ({@code <name key>.tip}). Last, the key that opens its page in the handbook.
     */
    public static void tip(String nameKey, List<Component> lines) {
        ChatFormatting color = ChatFormatting.GRAY;
        for (MutableComponent line : plain(nameKey)) {
            for (String part : fold(line.getString())) lines.add(Component.literal(part).withStyle(color));
            color = ChatFormatting.DARK_GRAY;
        }
        lines.add(of("page.hint", "%s: how it's made", Component.keybind(PAGE_KEY)).withStyle(ChatFormatting.DARK_GRAY));
    }

    /** Letters in a line of a tooltip, about: the game doesn't break them by itself. */
    private static final int FOLD = 48;

    private static List<String> fold(String text) {
        List<String> out = new ArrayList<>(3);
        String rest = text;
        while (rest.length() > FOLD) {
            int at = rest.lastIndexOf(' ', FOLD);
            if (at <= 0) break;
            out.add(rest.substring(0, at));
            rest = rest.substring(at + 1);
        }
        out.add(rest);
        return out;
    }

    /** The same lines bare, without the key: none, one or two. */
    public static List<MutableComponent> plain(String nameKey) {
        List<MutableComponent> lines = new ArrayList<>();
        MutableComponent what = nameKey.startsWith(BLOCK) ? Look.what(nameKey.substring(BLOCK.length())) : null;
        if (what != null) lines.add(what);
        if (Language.getInstance().has(nameKey + ".tip")) lines.add(Component.translatable(nameKey + ".tip"));
        return lines;
    }

    private Txt() {}
}
