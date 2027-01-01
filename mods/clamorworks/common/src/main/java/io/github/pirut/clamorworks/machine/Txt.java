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

    /** Adds the one-line tip of an item or block to its tooltip, if the language file has one ({@code <name key>.tip}). */
    public static void tip(String nameKey, List<Component> lines) {
        if (Language.getInstance().has(nameKey + ".tip")) lines.add(Component.translatable(nameKey + ".tip").withStyle(ChatFormatting.GRAY));
    }

    private Txt() {}
}
