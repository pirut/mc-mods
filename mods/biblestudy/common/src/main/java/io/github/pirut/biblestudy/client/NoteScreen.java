package io.github.pirut.biblestudy.client;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Writes a note on a verse, or an answer to a study question. Saving empty text deletes it. */
final class NoteScreen extends BibleScreen {
    private final Consumer<String> save;
    private final String prompt;
    private String text;
    private MultiLineEditBox box;

    NoteScreen(Screen parent, Component title, String initial, Consumer<String> save) {
        this(parent, title, initial, save, null);
    }

    NoteScreen(Screen parent, Component title, String initial, Consumer<String> save, String prompt) {
        super(title, parent);
        this.save = save;
        this.prompt = prompt;
        this.text = initial == null ? "" : initial;
    }

    @Override
    protected void init() {
        page(320);
        int top = contentTop();
        if (prompt != null) top += Math.min(5, wrap(prompt, pw - 16).size()) * 10 + 6;
        int by = py + ph - 26;
        box = new MultiLineEditBox(font, px + 8, top, pw - 16, by - 16 - top, Component.translatable("biblestudy.note.hint"),
                Component.translatable("biblestudy.note"));
        box.setCharacterLimit(4000);
        box.setValue(text);
        box.setValueListener(s -> text = s);
        addRenderableWidget(box);
        int bw = (pw - 24) / 2;
        addRenderableWidget(Button.builder(Component.translatable("biblestudy.note.save"), b -> {
            save.accept(text);
            onClose();
        }).bounds(px + 8, by, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose()).bounds(px + 16 + bw, by, bw, 20).build());
        setInitialFocus(box);
    }

    @Override
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        if (prompt != null) drawWrapped(g, prompt, px + 8, contentTop(), pw - 16, Theme.INK, 5);
    }
}
