package io.github.pirut.survey;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;

/** A written book: {@code {"title": "...", "author": "...", "pages": ["page text", ...]}}. */
public record Book(String title, String author, List<String> pages) {
    static final int MAX_PAGES = 100;
    static final int MAX_PAGE_CHARS = 1024;

    static Book parse(JsonElement element) {
        if (!element.isJsonObject()) throw new IllegalArgumentException("a book must be an object");
        JsonObject o = element.getAsJsonObject();
        if (!o.has("title") || !o.has("pages") || !o.get("pages").isJsonArray())
            throw new IllegalArgumentException("a book needs \"title\" and \"pages\"");
        String title = o.get("title").getAsString();
        if (title.isEmpty() || title.length() > 32) throw new IllegalArgumentException("a book title must be 1 to 32 characters");
        String author = o.has("author") ? o.get("author").getAsString() : "";
        List<String> pages = new ArrayList<>();
        for (JsonElement page : o.getAsJsonArray("pages")) {
            String text = page.getAsString();
            if (text.length() > MAX_PAGE_CHARS) throw new IllegalArgumentException("a book page is over " + MAX_PAGE_CHARS + " characters");
            pages.add(text);
        }
        if (pages.isEmpty() || pages.size() > MAX_PAGES) throw new IllegalArgumentException("a book needs 1 to " + MAX_PAGES + " pages");
        return new Book(title, author, List.copyOf(pages));
    }

    ItemStack item() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        List<Filterable<Component>> content = pages.stream().map(p -> Filterable.<Component>passThrough(Component.literal(p))).toList();
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(title), author, 0, content, true));
        return stack;
    }
}
