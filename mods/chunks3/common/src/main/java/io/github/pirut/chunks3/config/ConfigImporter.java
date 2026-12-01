package io.github.pirut.chunks3.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/**
 * A mod's older settings for the engine, offered once to {@code config/chunks3-client.properties} and
 * {@code chunks3-server.properties} when they are first read: Earth Platform's engine options in its own
 * TOML files, for one. Register it as a service ({@code META-INF/services/io.github.pirut.chunks3.config.ConfigImporter})
 * so whichever Chunks3 the loader selects finds it, a standalone jar or a nested one, in either load order.
 *
 * <p>An importer only reads; Chunks3 is the one writer of its settings files. Values already set in a file by
 * a person stay, as does a {@code -Dchunks3.*} flag given on the command line; the importer's values fill the
 * file's missing keys and replace values still at Chunks3's own defaults (a file Chunks3 wrote itself). Each
 * importer is asked once per side; a failure leaves it to be asked again at the next start.
 */
public interface ConfigImporter {
    /** Which settings file the values are for. */
    enum Side { CLIENT, SERVER }

    /** A stable name, kept in {@code config/chunks3-import.properties} once this importer's values are in. */
    String id();

    /**
     * The values for one side by the name each has in the settings file ({@code farDetail}, {@code farSharpness},
     * {@code farSmooth}, {@code farTargetFps}, {@code farTexturedLevels}, {@code zoomPatchRadius}, each engine
     * switch's key on the client; {@code chunkLoaderCubeLimit} and the {@code zoom*} limits on the server). Absent
     * keys are left alone. Called before the settings are read and before any other engine class loads, so it
     * names no Minecraft class; an empty map is a mod with nothing to say.
     *
     * @param configDir the game's config folder
     * @throws IOException when the mod's own file could not be read; the import is tried again next start
     */
    Map<String, String> read(Path configDir, Side side) throws IOException;
}
