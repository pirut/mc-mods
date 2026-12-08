package io.bugcourier.client;

import io.bugcourier.BugCourier;
import io.bugcourier.core.Cooldown;
import io.bugcourier.core.IssueBody;
import io.bugcourier.core.Report;
import io.bugcourier.core.ReportArchive;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import io.bugcourier.platform.Platform;

/**
 * Sends a report the player approved. Usually the browser handoff: save the zip, copy the full report, open the
 * tracker's new-issue page filled in, and the player files the issue there. A {@code post:} tracker instead takes
 * the report as JSON over HTTPS ({@link Submitter}); the zip and clipboard copy are made either way.
 */
final class Sender {
    private static final Cooldown COOLDOWN = new Cooldown(Clock.systemUTC(), Duration.ofMinutes(5));
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private Sender() {
    }

    static Duration cooldownLeft(String modId) {
        return COOLDOWN.remaining(modId);
    }

    static String libraryVersion() {
        return Platform.get().mod(BugCourier.MOD_ID).map(Platform.ModEntry::version).orElse("?");
    }

    static Screen send(Screen preview, Screen form, ReportTarget target, Report report, String full) {
        Minecraft mc = Minecraft.getInstance();
        Path dir = Collectors.gameDir().resolve("bug-reports");
        String name = "bug-report-" + target.modId() + "-" + LocalDateTime.now().format(STAMP) + ".zip";
        Path zip = null;
        try {
            zip = ReportArchive.write(report, full, dir.resolve(name));
        } catch (IOException e) {
            BugCourier.LOG.error("Could not save the bug report zip", e);
        }
        mc.keyboardHandler.setClipboard(full);
        if (target.tracker().submitEndpoint() != null) {
            SubmittedScreen screen = new SubmittedScreen(formParent(form), target, report, zip, full);
            screen.start();
            return screen;
        }
        IssueBody.Prefilled prefilled = IssueBody.prefill(report, target.tracker(), target.labels(), name, libraryVersion());
        Util.getPlatform().openUri(prefilled.uri());
        COOLDOWN.mark(target.modId());
        BugCourier.LOG.info("Opened a bug report for {} at {} ({} character link)", target.modId(), target.tracker().displayName(),
                prefilled.uri().toString().length());
        return new SentScreen(formParent(form), target, prefilled, zip, full);
    }

    static void markSent(String modId) {
        COOLDOWN.mark(modId);
    }

    private static Screen formParent(Screen form) {
        return form instanceof ReportScreen r ? r.parentScreen() : form;
    }
}
