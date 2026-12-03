package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Studies;
import io.github.pirut.biblestudy.core.UserData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** A study's sessions: read the passage, think over the question, write your answer, tick it off. */
final class StudyScreen extends BibleScreen {
    private final Studies.Study study;

    StudyScreen(Screen parent, Studies.Study study) {
        super(Component.literal(study.name()), parent);
        this.study = study;
    }

    @Override
    protected void init() {
        page(340);
        back();
        list.bounds(px + 6, contentTop(), pw - 10, py + ph - 6 - contentTop());
        UserData user = BibleClient.user();
        List<RowList.Row> rows = new ArrayList<>();
        rows.add(new RowList.Row() {
            final List<FormattedCharSequence> lines = wrap(study.description(), list.width - 20);

            public int height() {
                return lines.size() * 10 + 8;
            }

            public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x + 4, y + 2 + i * 10, Theme.MUTED, false);
            }

            public boolean hoverable() {
                return false;
            }
        });
        for (int i = 0; i < study.sessions().size(); i++) {
            int n = i;
            Studies.Session s = study.sessions().get(i);
            rows.add(new RowList.Row() {
                final List<FormattedCharSequence> question = wrap(s.question(), list.width - 30);

                public int height() {
                    return 38 + question.size() * 10 + 6;
                }

                public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                    boolean done = user.studyDone(study.id(), n);
                    g.fill(x + 2, y + 2, x + w - 2, y + height() - 2, 0x0C000000);
                    g.renderOutline(x + 6, y + 5, 10, 10, Theme.EDGE);
                    if (done) g.drawString(font, "✔", x + 7, y + 6, Theme.GREEN, false);
                    g.drawString(font, (n + 1) + ". " + s.title(), x + 22, y + 6, done ? Theme.GREEN : Theme.INK, false);
                    g.drawString(font, s.summary(), x + 22, y + 17, Theme.RED, false);
                    int qy = y + 29;
                    for (FormattedCharSequence line : question) {
                        g.drawString(font, line, x + 22, qy, Theme.INK, false);
                        qy += 10;
                    }
                    String answer = user.answer(study.id(), n);
                    String read = Component.translatable("biblestudy.studies.read").getString();
                    String write = Component.translatable(answer.isEmpty() ? "biblestudy.studies.answer" : "biblestudy.studies.edit_answer").getString();
                    int ay = qy + 2;
                    link(g, read, x + 22, ay, mx, my);
                    link(g, write, x + 22 + font.width(read) + 14, ay, mx, my);
                }

                public boolean click(int x, int y, int w, double mx, double my, int button) {
                    int qy = y + 29 + question.size() * 10 + 2;
                    String read = Component.translatable("biblestudy.studies.read").getString();
                    if (mx < x + 18 && my < y + 18) {
                        user.setStudyDone(study.id(), n, !user.studyDone(study.id(), n));
                        return true;
                    }
                    if (my >= qy - 2 && my < qy + 10) {
                        if (mx < x + 22 + font.width(read) + 7) {
                            Assignment a = new Assignment(study.name() + " · " + s.title(), s.passages(),
                                    () -> user.studyDone(study.id(), n), () -> user.setStudyDone(study.id(), n, true));
                            minecraft.setScreen(new ReaderScreen(StudyScreen.this, null, a, 0));
                        } else {
                            minecraft.setScreen(new NoteScreen(StudyScreen.this, Component.literal(s.title()), user.answer(study.id(), n),
                                    text -> user.setAnswer(study.id(), n, text), s.question()));
                        }
                        return true;
                    }
                    return false;
                }

                public boolean hoverable() {
                    return false;
                }
            });
        }
        double keep = list.scroll();
        list.set(rows);
        list.scrollTo(keep);
    }

    private void link(GuiGraphics g, String text, int x, int y, int mx, int my) {
        boolean over = mx >= x && mx < x + font.width(text) && my >= y - 1 && my < y + 9;
        g.drawString(font, text, x, y, over ? Theme.RED : Theme.EDGE, false);
        g.fill(x, y + 9, x + font.width(text), y + 10, over ? Theme.RED : Theme.EDGE);
    }
}
