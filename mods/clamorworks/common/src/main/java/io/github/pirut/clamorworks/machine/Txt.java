package io.github.pirut.clamorworks.machine;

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

    /**
     * Tooltip lines of an item or block: for a block first what it is for, in plain words ({@link Look#what}), then the
     * details, if the language file has any ({@code <name key>.tip}).
     */
    public static void tip(String nameKey, List<Component> lines) {
        MutableComponent what = nameKey.startsWith(BLOCK) ? Look.what(nameKey.substring(BLOCK.length())) : null;
        if (what != null) lines.add(what.withStyle(ChatFormatting.GRAY));
        if (!Language.getInstance().has(nameKey + ".tip")) return;
        lines.add(Component.translatable(nameKey + ".tip").withStyle(what == null ? ChatFormatting.GRAY : ChatFormatting.DARK_GRAY));
    }

    private Txt() {}
}
