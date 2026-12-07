package annotate4j.classfile.space;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The class space of the plan "classfile rename": every class file of a set of sources —
 * jars, directories, single class files, models added by hand — in one space of nodes
 * and entries, where the classes see each other. Signatures for the red tests of plan
 * task 1.1; the bodies come with the green commits.
 *
 * @author Eugene Savin
 */
public final class ClassSpace {

    public ClassSpace() {
    }

    public static ClassSpace load(Path source) throws IOException, FieldReadException, ClassSpaceException {
        throw new UnsupportedOperationException();
    }

    public ClassSpace add(Path source) throws IOException, FieldReadException, ClassSpaceException {
        throw new UnsupportedOperationException();
    }

    public ClassSpace addClasses(Path source) throws IOException, FieldReadException, ClassSpaceException {
        throw new UnsupportedOperationException();
    }

    public ClassSpace addClass(String binaryName, ClassFile file) throws ClassSpaceException {
        throw new UnsupportedOperationException();
    }

    public ClassNode node(String name) {
        throw new UnsupportedOperationException();
    }

    public Collection<ClassNode> classes() {
        throw new UnsupportedOperationException();
    }

    public List<StoredEntry> entries() {
        throw new UnsupportedOperationException();
    }

    public Optional<StoredEntry> entry(String path) {
        throw new UnsupportedOperationException();
    }

    public long versionStamp() {
        throw new UnsupportedOperationException();
    }

    public void markChanged(ClassFileEntry entry) {
        throw new UnsupportedOperationException();
    }

    public JarWriteReport write(Path jar) throws IOException, FieldWriteException {
        throw new UnsupportedOperationException();
    }
}
