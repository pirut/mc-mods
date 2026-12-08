package io.github.pirut.survey;

import io.github.pirut.lib.Loader;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * Lists the Survey in Bug Courier's report screen, sending reports to the page named by {@code reportUrl} in the
 * config (a link with {@code {title}} and {@code {body}} in it), through Bug Courier's public API. Does nothing without
 * Bug Courier or without a {@code reportUrl}.
 */
final class BugCourierLink {
    private BugCourierLink() {
    }

    static void register(String urlTemplate) {
        if (urlTemplate.isEmpty() || !Loader.get().isLoaded("bugcourier")) return;
        try {
            Class<?> trackers = Class.forName("io.bugcourier.core.Trackers");
            Class<?> tracker = Class.forName("io.bugcourier.core.Tracker");
            Class<?> config = Class.forName("io.bugcourier.api.ReportConfig");
            Object target = trackers.getMethod("template", String.class, String.class).invoke(null, "The Survey", urlTemplate);
            Method setTracker = config.getMethod("tracker", tracker);
            Consumer<Object> setup = cfg -> {
                try {
                    setTracker.invoke(cfg, target);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
            Class.forName("io.bugcourier.api.BugReports").getMethod("register", String.class, Consumer.class)
                    .invoke(null, Survey.MOD_ID, setup);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            Survey.LOG.warn("Couldn't register with Bug Courier: {}", e.toString());
        }
    }
}
