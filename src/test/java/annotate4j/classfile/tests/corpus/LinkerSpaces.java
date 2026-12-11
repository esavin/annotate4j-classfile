package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The class spaces of the corpus for the read-only tests of the reference linker (plan
 * tasks 3.1, 3.2, 3.4 and 3.5 — {@code LinkerCorpusTest}, {@code ResolutionCorpusTest},
 * {@code UsageIndexCorpusTest} and {@code ResolverConcurrencyTest}), built once per JVM:
 * every source of the corpus as a space, and the seven artifacts as spaces. The linker
 * changes nothing, so these tests share one space per source instead of loading the corpus
 * once per test class; a test that changes a space must build a space of its own (as
 * {@code PoolEditorCorpusTest} does).
 *
 * @author Eugene Savin
 */
final class LinkerSpaces {

    private static final Map<String, ClassSpace> SPACES = new ConcurrentHashMap<String, ClassSpace>();

    private LinkerSpaces() {
    }

    /**
     * The space that holds exactly the class files of a source of the corpus.
     *
     * @param source a source of the corpus
     * @return the space, with one class file entry per file of the source
     */
    static ClassSpace of(Source source) {
        return SPACES.computeIfAbsent(source.name(), name -> {
            try (LoaderWarnings ignored = LoaderWarnings.silence()) {
                return CorpusSpaces.spaceOf(source);
            } catch (IOException | FieldReadException e) {
                throw new IllegalStateException("the source " + name + " of the corpus can not become a space", e);
            }
        });
    }

    /**
     * The space that holds an artifact of the corpus, loaded from its jar.
     *
     * @param artifact the name of the artifact, as {@code Corpus.artifacts()} names it
     * @return the space of the jar
     */
    static ClassSpace of(String artifact) {
        return SPACES.computeIfAbsent(artifact, name -> {
            try (LoaderWarnings ignored = LoaderWarnings.silence()) {
                Path jar = Corpus.artifacts().get(name);
                if (jar == null) {
                    throw new IllegalArgumentException("the corpus has no artifact " + name);
                }
                return ClassSpace.load(jar);
            } catch (IOException | FieldReadException e) {
                throw new IllegalStateException("the artifact " + name + " can not become a space", e);
            }
        });
    }
}
