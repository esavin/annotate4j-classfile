package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import annotate4j.core.bin.exceptions.FieldReadException;
import annotate4j.classfile.space.ClassSpaceException;

import java.io.IOException;

/**
 * The adapter from the corpus to the class space (plan task 1.3). The sources of the corpus
 * have no public source root — a fixture is a directory of the class path, a compiled set
 * a temporary directory, a synthesized file nothing at all — so their files become the
 * entries of a space through a jar built from them: the public API of the space only, as
 * a user of the library would go. Signatures for the red tests of plan task 1.3; the
 * bodies come with the green commit.
 *
 * @author Eugene Savin
 */
final class CorpusSpaces {

    private CorpusSpaces() {
    }

    /**
     * @param source a source of the corpus
     * @return nothing yet
     */
    static ClassSpace spaceOf(Source source) throws IOException, FieldReadException, ClassSpaceException {
        throw new UnsupportedOperationException();
    }

    /**
     * @param file a class file of the corpus
     * @return nothing yet
     */
    static ClassFileEntry entryOf(CorpusFile file) throws IOException, FieldReadException, ClassSpaceException {
        throw new UnsupportedOperationException();
    }
}
