package annotate4j.classfile.tests;

import annotate4j.core.bin.loader.InputStreamLoader;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Core logs one WARNING per nested instance that has no setter for an injected variable
 * (plan task 5.2) — thousands of lines per loaded class, on stderr, each formatted with a
 * timestamp. Tests that measure a load, capture stderr or count log records silence that
 * logger for their duration:
 * <pre>
 * try (LoaderWarningSilencer ignored = LoaderWarningSilencer.silence()) {
 *     ... load ...
 * }
 * </pre>
 *
 * @author Eugene Savin
 */
final class LoaderWarningSilencer implements AutoCloseable {

    private final Logger logger = Logger.getLogger(InputStreamLoader.class.getName());
    private final Level level = logger.getLevel();

    private LoaderWarningSilencer() {
        logger.setLevel(Level.SEVERE);
    }

    /** Silences the injection warnings of core until {@link #close()} restores the level. */
    static LoaderWarningSilencer silence() {
        return new LoaderWarningSilencer();
    }

    @Override
    public void close() {
        logger.setLevel(level);
    }
}
