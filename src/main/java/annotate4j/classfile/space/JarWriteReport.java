package annotate4j.classfile.space;

import java.util.List;

/**
 * What writing a {@link ClassSpace} to a jar found worth reporting. Signatures for the red
 * tests of plan task 1.1.
 *
 * @author Eugene Savin
 */
public final class JarWriteReport {

    JarWriteReport() {
    }

    public List<Problem> problems() {
        throw new UnsupportedOperationException();
    }

    public List<String> removedSignatures() {
        throw new UnsupportedOperationException();
    }

    public record Problem(String code, String message, String location) {
    }
}
