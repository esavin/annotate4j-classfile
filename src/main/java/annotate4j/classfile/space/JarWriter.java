package annotate4j.classfile.space;

import annotate4j.core.bin.dump.exceptions.FieldWriteException;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes a {@link ClassSpace} to a jar, entry by entry. Signature for the red tests of plan
 * task 1.2; the body comes with the green commit.
 *
 * @author Eugene Savin
 */
public final class JarWriter {

    public JarWriter(ClassSpace space) {
    }

    public JarWriteReport write(Path destination) throws IOException, FieldWriteException {
        throw new UnsupportedOperationException();
    }
}
