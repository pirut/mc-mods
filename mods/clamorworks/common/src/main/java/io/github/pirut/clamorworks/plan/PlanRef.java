package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.plan.PlanShape;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * What a plan item knows of its plan: its number in the {@link PlanStore}, the name and picture (an item id) the player gave it, and its
 * size. Kept in the item's custom data. A book has a list of them and the one it is open at.
 *
 * @param clear when pasted, what is in the way is taken down
 */
public record PlanRef(long id, String name, String icon, int blocks, int sx, int sy, int sz, boolean clear) {
    public static final int LONGEST_NAME = 40, BOOK_PAGES = 45;

    static PlanRef of(long id, String name, String icon, PlanShape shape) {
        return new PlanRef(id, name(name), icon(icon), shape.size(), shape.sx, shape.sy, shape.sz, false);
    }

    /** Cut to length and without anything that isn't a letter, sign or blank. */
    static String name(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().filter(c -> c >= ' ' && c != 0x7F && c != 0xA7).limit(LONGEST_NAME).forEach(b::appendCodePoint);
        return b.toString().strip();
    }

    static String icon(String s) {
        return s.length() < 120 && ResourceLocation.tryParse(s) != null ? s : "";
    }

    PlanRef named(String name, String icon) {
        return new PlanRef(id, name(name), icon(icon), blocks, sx, sy, sz, clear);
    }

    PlanRef clearing(boolean clear) {
        return new PlanRef(id, name, icon, blocks, sx, sy, sz, clear);
    }

    private CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("id", id);
        t.putString("name", name);
        t.putString("icon", icon);
        t.putInt("blocks", blocks);
        t.putIntArray("size", new int[] {sx, sy, sz});
        if (clear) t.putBoolean("clear", true);
        return t;
    }

    @Nullable
    private static PlanRef read(CompoundTag t) {
        int[] size = t.getIntArray("size");
        if (t.getLong("id") == 0 || size.length != 3) return null;
        return new PlanRef(t.getLong("id"), name(t.getString("name")), icon(t.getString("icon")), t.getInt("blocks"), size[0], size[1], size[2], t.getBoolean("clear"));
    }

    // ------------------------------------------------------------------ on items

    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static void data(ItemStack stack, CompoundTag tag) {
        if (tag.isEmpty()) stack.remove(DataComponents.CUSTOM_DATA);
        else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    /** The plan an item would paste: a plan's own, or the one a book is open at. Null for a blank one. */
    @Nullable
    public static PlanRef of(ItemStack stack) {
        if (stack.is(PlanContent.BOOK.get())) {
            List<PlanRef> all = pages(stack);
            int at = page(stack);
            return at >= 0 && at < all.size() ? all.get(at) : null;
        }
        return stack.is(PlanContent.PLAN.get()) && stack.has(DataComponents.CUSTOM_DATA) ? read(data(stack).getCompound("plan")) : null;
    }

    /** Writes onto the item, or onto the page a book is open at. */
    static void write(ItemStack stack, @Nullable PlanRef ref) {
        if (stack.is(PlanContent.BOOK.get())) {
            List<PlanRef> all = pages(stack);
            int at = page(stack);
            if (at < 0 || at >= all.size()) return;
            if (ref == null) all.remove(at);
            else all.set(at, ref);
            pages(stack, all, Math.min(at, all.size() - 1));
            return;
        }
        CompoundTag tag = data(stack);
        if (ref == null) tag.remove("plan");
        else tag.put("plan", ref.save());
        data(stack, tag);
    }

    public static List<PlanRef> pages(ItemStack book) {
        List<PlanRef> out = new ArrayList<>();
        ListTag list = data(book).getList("plans", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(BOOK_PAGES, list.size()); i++) {
            PlanRef r = read(list.getCompound(i));
            if (r != null) out.add(r);
        }
        return out;
    }

    /** -1 when closed. */
    public static int page(ItemStack book) {
        CompoundTag t = data(book);
        return t.contains("page") ? t.getInt("page") : -1;
    }

    static void pages(ItemStack book, List<PlanRef> plans, int page) {
        CompoundTag tag = data(book);
        ListTag list = new ListTag();
        for (PlanRef r : plans) list.add(r.save());
        tag.put("plans", list);
        tag.putInt("page", page);
        data(book, tag);
    }

    /** A blank plan that is to copy the ground as well. */
    public static boolean ground(ItemStack plan) {
        return data(plan).getBoolean("ground");
    }

    static void ground(ItemStack plan, boolean on) {
        CompoundTag tag = data(plan);
        if (on) tag.putBoolean("ground", true);
        else tag.remove("ground");
        data(plan, tag);
    }
}
