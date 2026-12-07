package annotate4j.classfile.utils;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The class names inside a signature.
 *
 * @author Eugene Savin
 */
public final class Signatures {

    private Signatures() {
    }

    public static Optional<List<String>> classNames(String signature) {
        throw new UnsupportedOperationException("Signatures.classNames (plan task 2.3)");
    }

    public static Optional<String> rewrite(String signature, UnaryOperator<String> classNames) {
        throw new UnsupportedOperationException("Signatures.rewrite (plan task 2.3)");
    }
}
