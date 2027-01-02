package io.github.pirut.clamorworks.plan;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.world.Builder;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import org.jetbrains.annotations.Nullable;

/** What goes along with a block state in a plan: see {@link Builder}. Signs bring their words, as plain text. */
public final class Settings {
    /** In the tag: the block entity's own, a sign's two sides, those of other systems by name, and a chest's tag ({@link Ghosts}). */
    public static final String OWN = "own", FRONT = "front", BACK = "back", MORE = "more";
    private static final int LINES = 4, LONGEST = 200;
    private static final Pattern PLAIN = Pattern.compile("[\\p{Cntrl}\u00a7]");

    /** Null if there are none. */
    @Nullable
    public static CompoundTag copy(ServerLevel level, BlockPos pos) {
        CompoundTag out = new CompoundTag();
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Builder b) {
            CompoundTag own = new CompoundTag();
            b.copySettings(own);
            if (!own.isEmpty()) out.put(OWN, own);
        } else if (be instanceof SignBlockEntity sign) {
            words(sign.getFrontText(), FRONT, out);
            words(sign.getBackText(), BACK, out);
        }
        CompoundTag more = new CompoundTag();
        for (Map.Entry<String, Builder.Extra> e : Builder.EXTRAS.entrySet()) {
            CompoundTag t = new CompoundTag();
            e.getValue().copy(level, pos, t);
            if (!t.isEmpty()) more.put(e.getKey(), t);
        }
        if (!more.isEmpty()) out.put(MORE, more);
        return out.isEmpty() ? null : out;
    }

    public static void paste(ServerLevel level, BlockPos pos, CompoundTag in, Turn turn) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Builder b) {
            b.pasteSettings(in.getCompound(OWN), mirror(turn), rotation(turn));
        } else if (be instanceof SignBlockEntity sign) {
            // Text only: a sign's own format can hold commands, and plans come from anywhere
            if (in.contains(FRONT)) sign.updateText(t -> words(t, in.getList(FRONT, Tag.TAG_STRING)), true);
            if (in.contains(BACK)) sign.updateText(t -> words(t, in.getList(BACK, Tag.TAG_STRING)), false);
        }
        CompoundTag more = in.getCompound(MORE);
        for (String key : more.getAllKeys()) {
            Builder.Extra e = Builder.EXTRAS.get(key);
            if (e != null) e.paste(level, pos, more.getCompound(key), mirror(turn), rotation(turn));
        }
    }

    private static void words(SignText text, String key, CompoundTag out) {
        ListTag lines = new ListTag();
        boolean any = false;
        for (int i = 0; i < LINES; i++) {
            String s = text.getMessage(i, false).getString();
            any |= !s.isEmpty();
            lines.add(StringTag.valueOf(s));
        }
        if (any) out.put(key, lines);
    }

    private static SignText words(SignText text, ListTag lines) {
        for (int i = 0; i < Math.min(LINES, lines.size()); i++) {
            String s = PLAIN.matcher(lines.getString(i)).replaceAll("");
            text = text.setMessage(i, Component.literal(s.substring(0, Math.min(LONGEST, s.length()))));
        }
        return text;
    }

    // ------------------------------------------------------------------ as text, in plans

    @Nullable
    static String text(@Nullable CompoundTag tag) {
        String text = tag == null || tag.isEmpty() ? null : tag.toString();
        return text == null || PlanText.tooDeep(text) ? null : text;
    }

    /** Null for nothing, for what isn't a tag at all, and for one that goes so deep that a world with it could not be read again. */
    @Nullable
    static CompoundTag read(@Nullable String text) {
        if (text == null || text.isEmpty() || PlanText.tooDeep(text)) return null;
        try {
            return TagParser.parseTag(text);
        } catch (CommandSyntaxException | StackOverflowError e) {
            return null;
        }
    }

    static Mirror mirror(Turn t) {
        return t.mirror() ? Mirror.FRONT_BACK : Mirror.NONE;
    }

    static Rotation rotation(Turn t) {
        return switch (t.quarter()) {
            case 0 -> Rotation.NONE;
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            default -> Rotation.COUNTERCLOCKWISE_90;
        };
    }

    private Settings() {}
}
