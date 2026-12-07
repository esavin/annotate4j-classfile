package annotate4j.classfile.space;

import annotate4j.classfile.structure.ClassFile;

/**
 * A class file of a {@link ClassSpace}: the entry of a source together with its model and
 * its multi-release version. Signatures for the red tests of plan task 1.1.
 *
 * @author Eugene Savin
 */
public final class ClassFileEntry extends StoredEntry {

    ClassFileEntry() {
    }

    public ClassFile classFile() {
        throw new UnsupportedOperationException();
    }

    public int version() {
        throw new UnsupportedOperationException();
    }

    public String binaryName() {
        throw new UnsupportedOperationException();
    }

    public boolean isModule() {
        throw new UnsupportedOperationException();
    }

    public boolean isChanged() {
        throw new UnsupportedOperationException();
    }
}
