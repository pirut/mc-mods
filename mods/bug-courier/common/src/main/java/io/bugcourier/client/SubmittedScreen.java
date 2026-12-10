package io.bugcourier.client;

import io.bugcourier.BugCourier;
import io.bugcourier.core.Report;
import io.bugcourier.core.SubmitBody;
import java.nio.file.Path;
import java.util.concurrent.CompletionException;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Step three for a {@code post:} tracker: sends the report and shows the reference number or what went wrong. */
final class SubmittedScreen extends Screen {
    private enum State { SENDING, SENT, FAILED }

    private final Screen parent;
    private final ReportTarget target;
    private final Report report;
    private final Path zip;
    private final String full;
    private volatile State state = State.SENDING;
    private volatile String ref = "";
    private volatile String error = "";
    private MultiLineLabel text;
    private Button retry;

    SubmittedScreen(Screen parent, ReportTarget target, Report report, Path zip, String full) {
        super(Component.translatable("bugcourier.submit.sending"));
        this.parent = parent;
        this.target = target;
        this.report = report;
        this.zip = zip;
        this.full = full;
    }

    void start() {
        state = State.SENDING;
        String json = SubmitBody.json(report, target.labels(), Sender.libraryVersion());
        Submitter.submit(target.tracker().submitEndpoint(), json).whenComplete((r, t) -> Minecraft.getInstance().execute(() -> {
            if (t == null) {
                ref = r;
                state = State.SENT;
                Sender.markSent(target.modId());
                BugCourier.LOG.info("Sent a bug report for {} to {} ({})", target.modId(), target.tracker().displayName(), r);
            } else {
                Throwable cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
                error = cause instanceof Submitter.SubmitException ? cause.getMessage()
                        : Component.translatable("bugcourier.submit.unreachable", target.tracker().displayName()).getString();
                state = State.FAILED;
                if (!(cause instanceof Submitter.SubmitException)) BugCourier.LOG.warn("Could not send the bug report", cause);
            }
            rebuildWidgets();
        }));
    }

    @Override
    protected void init() {
        Component body = switch (state) {
            case SENDING -> Component.translatable("bugcourier.submit.sending_body", target.tracker().displayName());
            case SENT -> ref.isBlank() ? Component.translatable("bugcourier.submit.sent_noref", target.tracker().displayName())
                    : Component.translatable("bugcourier.submit.sent_body", target.tracker().displayName(), ref);
            case FAILED -> zip == null ? Component.translatable("bugcourier.submit.failed_body_nozip", error)
                    : Component.translatable("bugcourier.submit.failed_body", error, zip.getFileName().toString());
        };
        text = MultiLineLabel.create(font, body, Math.min(360, width - 24));
        int bw = Math.min(150, (width - 20) / 2);
        int row2 = height - 26;
        int row1 = row2 - 24;
        retry = addRenderableWidget(Button.builder(Component.translatable("bugcourier.submit.retry"), b -> {
            start();
            rebuildWidgets();
        }).bounds(width / 2 - bw - 2, row1, bw, 20).build());
        retry.active = state == State.FAILED;
        Button folder = addRenderableWidget(Button.builder(Component.translatable("bugcourier.sent.open_folder"),
                b -> Util.getPlatform().openFile(zip.getParent().toFile())).bounds(width / 2 + 2, row1, bw, 20).build());
        folder.active = zip != null;
        addRenderableWidget(Button.builder(Component.translatable("bugcourier.preview.copy"), b -> minecraft.keyboardHandler.setClipboard(full))
                .bounds(width / 2 - bw - 2, row2, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(width / 2 + 2, row2, bw, 20).build());
    }

    @Override
    public Component getTitle() {
        return Component.translatable(switch (state) {
            case SENDING -> "bugcourier.submit.sending";
            case SENT -> "bugcourier.submit.sent";
            case FAILED -> "bugcourier.submit.failed";
        });
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int textHeight = 14 + text.getLineCount() * font.lineHeight;
        int top = Math.max(6, (height - 52 - textHeight) / 2);
        g.drawCenteredString(font, getTitle(), width / 2, top, 0xFFFFFF);
        text.renderCentered(g, width / 2, top + 14);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
