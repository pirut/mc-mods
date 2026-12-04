package io.github.pirut.biblestudy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Code shared by both loaders. */
public final class BibleStudy {
    public static final String MOD_ID = "biblestudy";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    /** Opens the Bible on the client. Set by the client setup; a dedicated server never opens anything. */
    public static volatile Runnable openBible = () -> {};

    private BibleStudy() {}
}
