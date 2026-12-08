package io.github.pirut.survey;

import io.github.pirut.lib.Loader;
import io.github.pirut.mcmods.lib.PropertiesFile;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * {@code config/survey.properties}. The remote list is off unless a URL is set: the mod itself never contacts any
 * site. A pack that sets {@code remoteListUrl} should say so on its page; players can turn it off with
 * {@code remoteList=false}.
 */
public final class SurveyConfig {
    public boolean remoteList = true;
    public String remoteListUrl = "";
    public int remoteListMinutes = 30;
    /** Where Bug Courier sends Survey reports: an https:// link with {title} and {body} in it, or empty. */
    public String reportUrl = "";
    /** Where a find is reported ({@code {"format":1,"player","code"}} by POST), or empty for nowhere. */
    public String findUrl = "";

    static SurveyConfig load() {
        Path file = Loader.get().configDir().resolve(Survey.MOD_ID + ".properties");
        SurveyConfig c = new SurveyConfig();
        if (!Files.exists(file)) {
            write(file, c);
            return c;
        }
        Properties p = PropertiesFile.read(file, (f, e) -> Survey.LOG.warn("Couldn't read {}: {}", f, e.toString()));
        c.remoteList = PropertiesFile.bool(p, "remoteList", c.remoteList);
        c.remoteListUrl = PropertiesFile.string(p, "remoteListUrl", c.remoteListUrl).trim();
        c.remoteListMinutes = Math.max(5, PropertiesFile.integer(p, "remoteListMinutes", c.remoteListMinutes));
        c.reportUrl = PropertiesFile.string(p, "reportUrl", c.reportUrl).trim();
        if (!c.reportUrl.isEmpty() && !c.reportUrl.startsWith("https://") && !c.reportUrl.startsWith("post:https://")) {
            Survey.LOG.warn("reportUrl must be an https:// link; ignored");
            c.reportUrl = "";
        }
        c.findUrl = PropertiesFile.string(p, "findUrl", c.findUrl).trim();
        if (!c.findUrl.isEmpty() && !c.findUrl.startsWith("https://")) {
            Survey.LOG.warn("findUrl must be an https:// link; finds are not reported");
            c.findUrl = "";
        }
        if (!c.remoteListUrl.isEmpty() && !c.remoteListUrl.startsWith("https://")) {
            Survey.LOG.warn("remoteListUrl must be an https:// link; the remote list is off");
            c.remoteListUrl = "";
        }
        return c;
    }

    /** The list's address, or null when the remote list is off or not set. */
    public URI remoteUri() {
        if (!remoteList || remoteListUrl.isEmpty()) return null;
        try {
            return URI.create(remoteListUrl);
        } catch (IllegalArgumentException e) {
            Survey.LOG.warn("remoteListUrl is not a valid link; the remote list is off");
            return null;
        }
    }

    private static void write(Path file, SurveyConfig c) {
        PropertiesFile.writeText(file, """
                # Survey settings.
                #
                # Fetch extra points from a public list file while a world is running. It is only fetched when
                # remoteListUrl is set (an https:// link), and never sends anything about you or your world.
                remoteList=%b
                remoteListUrl=%s
                # How often to look for a new list, in minutes (at least 5).
                remoteListMinutes=%d
                # With Bug Courier installed: where "Report a mod bug" sends Survey reports. An https:// link with
                # {title} and {body} in it. Empty leaves Bug Courier's default.
                reportUrl=%s
                # When a player logs a point: an https:// link the Survey posts the player's name and their code
                # to, so the find counts on the site. Empty sends nothing.
                findUrl=%s
                """.formatted(c.remoteList, PropertiesFile.escape(c.remoteListUrl), c.remoteListMinutes,
                PropertiesFile.escape(c.reportUrl), PropertiesFile.escape(c.findUrl)),
                (f, e) -> Survey.LOG.warn("Couldn't write {}: {}", f, e.toString()));
    }
}
