package io.github.pirut.survey;

import io.github.pirut.lib.ServerEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shared code. The NeoForge entry point calls {@link #init()} and feeds datapack reloads in. */
public final class Survey {
    public static final String MOD_ID = "survey";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    private static SurveyConfig config = new SurveyConfig();

    public static SurveyConfig config() {
        return config;
    }

    public static void init() {
        config = SurveyConfig.load();
        BugCourierLink.register(config.reportUrl);
        Generation.register();
        ServerEvents.onTick(Placer::tick);
        ServerEvents.onTick(RemoteList::tick);
        ServerEvents.onStopped(server -> {
            Placer.reset();
            RemoteList.reset();
        });
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> SurveyCommand.register(dispatcher));
    }

    private Survey() {
    }
}
