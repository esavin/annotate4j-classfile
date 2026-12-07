package annotate4j.classfile.space;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * A node of the {@link ClassSpace}: one logical class or module with its physical files,
 * one per version of a multi-release jar. Signatures for the red tests of plan task 1.1.
 *
 * @author Eugene Savin
 */
public final class ClassNode {

    public String name() {
        throw new UnsupportedOperationException();
    }

    public boolean isModule() {
        throw new UnsupportedOperationException();
    }

    public List<ClassFileEntry> files() {
        throw new UnsupportedOperationException();
    }

    public Optional<ClassFileEntry> base() {
        throw new UnsupportedOperationException();
    }

    public OptionalInt version(ClassFileEntry file) {
        throw new UnsupportedOperationException();
    }

    public int accessFlags(ClassFileEntry file) {
        throw new UnsupportedOperationException();
    }
}
