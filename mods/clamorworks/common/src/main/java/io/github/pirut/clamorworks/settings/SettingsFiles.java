package io.github.pirut.clamorworks.settings;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import io.github.pirut.clamorworks.core.settings.SettingsText;
import io.github.pirut.lib.Loader;
import io.github.pirut.mcmods.lib.PropertiesFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** {@code config/clamorworks.properties} for what the server decides, {@code config/clamorworks-client.properties} for what each player does. */
public final class SettingsFiles {
    private static Path file(Side side) {
        return Loader.get().configDir().resolve(side == Side.WORLD ? "clamorworks.properties" : "clamorworks-client.properties");
    }

    /** Reads the file of one side, once, when the game starts, and adds to it what it lacks. */
    public static void load(Side side) {
        Path file = file(side);
        Properties p = PropertiesFile.read(file, (path, e) -> Clamorworks.LOG.warn("Could not read {}; using the defaults", path, e));
        Map<String, String> found = new HashMap<>();
        for (Setting s : AllSettings.of(side)) {
            String text = p.getProperty(s.id);
            if (text == null) continue;
            if (s.read(text) == null) Clamorworks.LOG.warn("{}: {} can't be \"{}\"; using {}", file, s.id, text, s.normal);
            else found.put(s.id, text);
        }
        AllSettings.change(side, found);
        save(side);
    }

    /** Writes what is different. Comments and whatever else is in the file stay. */
    public static void save(Side side) {
        Path file = file(side);
        String old = "";
        try {
            if (Files.exists(file)) old = Files.readString(file);
        } catch (IOException e) {
            // Better not to write over what can't be read
            Clamorworks.LOG.warn("Could not read {}", file, e);
            return;
        }
        String text = SettingsText.with(old, side == Side.WORLD ? "Clamorworks settings. In the game: /clamorworks settings" : "Clamorworks, this player's own settings", AllSettings.of(side));
        if (!text.equals(old)) PropertiesFile.writeText(file, text, (path, e) -> Clamorworks.LOG.warn("Could not write {}", path, e));
    }

    private SettingsFiles() {}
}
