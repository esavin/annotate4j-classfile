package annotate4j.classfile.tests.corpus;

import annotate4j.core.bin.loader.InputStreamLoader;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Core logs one WARNING per nested instance that has no setter for an injected variable
 * (plan task 5.2) — thousands of lines per loaded class file, each formatted with a
 * timestamp. The corpus tests load thousands of files, so they silence that logger for
 * their duration:
 * <pre>
 * try (LoaderWarnings ignored = LoaderWarnings.silence()) {
 *     ... load the corpus ...
 * }
 * </pre>
 * The same silencer as {@code annotate4j.classfile.tests.LoaderWarningSilencer}, which
 * is package-private and can not be reused from this package. This one is public since
 * the tests of the class space ({@code annotate4j.classfile.space}) load jars too.
 */
public final class LoaderWarnings implements AutoCloseable {

    private final Logger logger = Logger.getLogger(InputStreamLoader.class.getName());
    private final Level level = logger.getLevel();

    private LoaderWarnings() {

        logger.setLevel(Level.SEVERE);
    }

    /** Silences the injection warnings of core until {@link #close()} restores the level. */
    public static LoaderWarnings silence() {
        return new LoaderWarnings();
    }

    @Override
    public void close() {
        logger.setLevel(level);
    }
}
