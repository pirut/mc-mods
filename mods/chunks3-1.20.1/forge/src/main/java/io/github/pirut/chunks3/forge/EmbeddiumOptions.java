package io.github.pirut.chunks3.forge;

import io.github.pirut.chunks3.config.SodiumOptions;
import org.embeddedt.embeddium.api.OptionGUIConstructionEvent;

/**
 * Adds the Chunks3 page to Embeddium's video settings. Forge-only: Embeddium's event API is on
 * the Forge compile class path only, and this class loads only after a check that Embeddium is installed.
 */
final class EmbeddiumOptions {
    private EmbeddiumOptions() {}

    static void register() { OptionGUIConstructionEvent.BUS.addListener(event -> SodiumOptions.addPage(event.getPages())); }
}
