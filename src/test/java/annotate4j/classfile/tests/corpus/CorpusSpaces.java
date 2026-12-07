package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.space.ClassSpaceException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/**
 * The adapter from the corpus to the class space (plan task 1.3). The sources of the corpus
 * have no public source root — a fixture is a directory of the class path, a compiled set
 * a temporary directory, a synthesized file nothing at all — so their files become the
 * entries of a space through a jar built from them: the public API of the space only, as
 * a user of the library would go. Every file keeps its path and its bytes; a file is the
 * entry of the class it declares, whatever its path is.
 *
 * @author Eugene Savin
 */
final class CorpusSpaces {

    private CorpusSpaces() {
    }

    /**
     * A space that holds exactly the class files of a source of the corpus.
     *
     * @param source a source of the corpus
     * @return the space, with one class file entry per file of the source
     * @throws IOException            when the jar of the source cannot be written
     * @throws FieldReadException     when a file of the source cannot be read
     * @throws ClassSpaceException    when the files cannot share a space
     */
    static ClassSpace spaceOf(Source source) throws IOException, FieldReadException, ClassSpaceException {
        return spaceOf(source.files());
    }

    /**
     * One class file of the corpus as the class file entry of a space that holds nothing else.
     *
     * @param file a class file of the corpus
     * @return the entry of the file
     * @throws IOException            when the jar of the file cannot be written
     * @throws FieldReadException     when the file cannot be read
     * @throws ClassSpaceException    when the file cannot be in a space
     */
    static ClassFileEntry entryOf(CorpusFile file) throws IOException, FieldReadException, ClassSpaceException {
        return (ClassFileEntry) spaceOf(List.of(file)).entries().get(0);
    }

    private static ClassSpace spaceOf(List<CorpusFile> files) throws IOException, FieldReadException, ClassSpaceException {
        JarFixtures.Jar jar = JarFixtures.jar();
        for (CorpusFile file : files) {
            jar.add(JarFixtures.file(file.path(), file.bytes()));
        }
        return ClassSpace.load(jar.write(Files.createTempDirectory("corpus-space").resolve("source.jar")));
    }
}
