package annotate4j.classfile.tests.corpus;

import annotate4j.core.bin.loader.InputStreamLoader;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Core logs one WARNING per nested instance that has no setter for an injected variable
 * (plan task 5.2) — thousands of lines per loaded class file, on stderr, each formatted
 * with a timestamp. The corpus tests load thousands of files, and the tests that measure
 * a load, capture stderr or count log records silence that logger for their duration:
 * <pre>
 * try (LoaderWarnings ignored = LoaderWarnings.silence()) {
 *     ... load ...
 * }
 * </pre>
 * This is the single silencer of the test suite, shared by the corpus tests, the model
 * tests and the tests of the class space and the manipulator in the other packages of
 * the test tree.
 *
 * @author Eugene Savin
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
