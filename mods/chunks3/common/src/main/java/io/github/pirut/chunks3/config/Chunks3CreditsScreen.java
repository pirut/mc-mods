package io.github.pirut.chunks3.config;

import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Credits page of Chunks3's settings (the Credits button at the bottom of {@link Chunks3ConfigScreen}):
 * the software and projects the engine learned from, everyone who reported a Chunks3 issue on GitHub,
 * and everyone whose Chunks3 pull request was merged. A plain scrolling page of text, the same on
 * NeoForge and Fabric. Earth Platform has the same page (EarthCreditsScreen).
 */
public final class Chunks3CreditsScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger("chunks3/Credits");
    private static final ResourceLocation FILE = ResourceLocation.fromNamespaceAndPath("chunks3", Chunks3Credits.PATH);
    private static final int TOP = 32, BOTTOM_GAP = 36, SIDE = 20, MAX_WIDTH = 360, LINE = 10, SCROLL_STEP = LINE * 3;
    private static final int GOLD = 0xFFFFD866, WHITE = 0xFFFFFFFF, GRAY = 0xFFB4B4B4, DIM = 0xFF8A8A8A;

    private final Screen parent;
    private final List<Line> lines = new ArrayList<>();
    private double scroll;
    private int contentHeight;

    private record Line(FormattedCharSequence text, int color, int indent, int gapBefore) {}

    public Chunks3CreditsScreen(Screen parent) {
        super(Component.translatable("chunks3.credits.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        lines.clear();
        int width = Math.min(MAX_WIDTH, this.width - SIDE * 2);
        Chunks3Credits credits = load();

        paragraph(Component.translatable("chunks3.credits.intro"), GRAY, 0, 0, width);

        if (!credits.data().isEmpty()) {
            heading("chunks3.credits.data", width);
            sources(credits.data(), width);
        }
        if (!credits.software().isEmpty()) {
            heading("chunks3.credits.software", width);
            sources(credits.software(), width);
        }

        heading("chunks3.credits.reporters", width);
        people(credits.issueReporters(), "chunks3.credits.reporters.thanks", width);
        heading("chunks3.credits.contributors", width);
        people(credits.contributors(), "chunks3.credits.contributors.thanks", width);

        paragraph(Component.translatable("chunks3.credits.more"), DIM, 0, LINE + 4, width);

        contentHeight = lines.stream().mapToInt(line -> LINE + line.gapBefore()).sum();
        scroll = Mth.clamp(scroll, 0, maxScroll());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(this.width / 2 - 100, this.height - 28, 200, 20).build());
    }

    private void heading(String key, int width) {
        paragraph(Component.translatable(key).withStyle(ChatFormatting.BOLD), GOLD, 0, LINE + 6, width);
    }

    private void sources(List<Chunks3Credits.Source> sources, int width) {
        for (Chunks3Credits.Source source : sources) {
            paragraph(Component.literal(source.name()), WHITE, 0, 5, width);
            if (!source.thanks().isBlank()) paragraph(Component.literal(source.thanks()), GRAY, 8, 0, width);
        }
    }

    private void people(List<String> names, String thanksKey, int width) {
        if (names.isEmpty()) {
            paragraph(Component.translatable("chunks3.credits.none"), GRAY, 0, 3, width);
            return;
        }
        paragraph(Component.translatable(names.size() == 1 ? thanksKey + ".one" : thanksKey, names.size()), GRAY, 0, 3, width);
        paragraph(Component.literal(String.join(", ", names)), WHITE, 0, 4, width);
    }

    private void paragraph(Component text, int color, int indent, int gapBefore, int width) {
        boolean first = true;
        for (FormattedCharSequence wrapped : font.split(text, width - indent)) {
            lines.add(new Line(wrapped, color, indent, first ? gapBefore : 0));
            first = false;
        }
    }

    private static Chunks3Credits load() {
        try {
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(FILE);
            if (resource.isPresent()) {
                try (Reader reader = resource.get().openAsReader()) {
                    return Chunks3Credits.read(reader);
                }
            }
            LOG.warn("Credits file {} is missing", FILE);
        } catch (Exception e) {
            LOG.warn("Credits file {} could not be read", FILE, e);
        }
        return Chunks3Credits.EMPTY;
    }

    private int viewHeight() { return Math.max(0, height - TOP - BOTTOM_GAP); }
    private double maxScroll() { return Math.max(0, contentHeight - viewHeight() + 8); }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Mth.clamp(scroll - scrollY * SCROLL_STEP, 0, maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        double page = viewHeight() - LINE * 2;
        switch (key) {
            case 264 -> scroll += SCROLL_STEP;   // down arrow
            case 265 -> scroll -= SCROLL_STEP;   // up arrow
            case 267 -> scroll += page;          // page down
            case 266 -> scroll -= page;          // page up
            case 268 -> scroll = 0;              // home
            case 269 -> scroll = maxScroll();    // end
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        scroll = Mth.clamp(scroll, 0, maxScroll());
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 12, WHITE);

        int textWidth = Math.min(MAX_WIDTH, width - SIDE * 2);
        int left = (width - textWidth) / 2, top = TOP, bottom = TOP + viewHeight();
        graphics.enableScissor(0, top, width, bottom);
        int y = top + 4 - (int) scroll;
        for (Line line : lines) {
            y += line.gapBefore();
            if (y + LINE >= top && y <= bottom) graphics.drawString(font, line.text(), left + line.indent(), y, line.color(), false);
            y += LINE;
        }
        graphics.disableScissor();

        double max = maxScroll();
        if (max > 0) {
            int track = bottom - top, thumb = Math.max(16, (int) (track * (double) track / (track + max)));
            int thumbTop = top + (int) ((track - thumb) * (scroll / max));
            int x = Math.min(width - 6, left + textWidth + 8);
            graphics.fill(x, top, x + 4, bottom, 0x40000000);
            graphics.fill(x, thumbTop, x + 4, thumbTop + thumb, 0xFFA0A0A0);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
