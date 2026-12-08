package io.github.pirut.survey;

import io.github.pirut.lib.ServerEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Code shared by both loaders. The NeoForge entry point calls {@link #init()} and feeds datapack reloads in. */
public final class Survey {
    public static final String MOD_ID = "survey";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    public static void init() {
        ServerEvents.onTick(Placer::tick);
        ServerEvents.onStopped(server -> Placer.reset());
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> SurveyCommand.register(dispatcher));
    }

    private Survey() {
    }
}
