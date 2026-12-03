package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Studies;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The topical Bible studies. */
final class StudiesScreen extends BibleScreen {
    StudiesScreen(Screen parent) {
        super(Component.translatable("biblestudy.studies"), parent);
    }

    @Override
    protected void init() {
        page(320);
        back();
        list.bounds(px + 6, contentTop(), pw - 10, py + ph - 6 - contentTop());
        List<RowList.Row> rows = new ArrayList<>();
        for (Studies.Study s : Studies.ALL) rows.add(new RowList.Row() {
            public int height() {
                return 46;
            }

            public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                int done = BibleClient.user().studySessionsDone(s.id());
                int n = s.sessions().size();
                g.drawString(font, s.name(), x + 4, y + 3, done == n ? Theme.GREEN : Theme.INK, false);
                drawWrapped(g, s.description(), x + 4, y + 14, w - 8, Theme.MUTED, 2);
                String prog = Component.translatable("biblestudy.studies.progress", done, n).getString();
                g.drawString(font, prog, x + w - 4 - font.width(prog), y + 3, Theme.MUTED, false);
                PlansScreen.progressBar(g, x + 4, y + 37, w - 8, (double) done / n);
            }

            public boolean click(int x, int y, int w, double mx, double my, int button) {
                minecraft.setScreen(new StudyScreen(StudiesScreen.this, s));
                return true;
            }
        });
        list.set(rows);
    }
}
