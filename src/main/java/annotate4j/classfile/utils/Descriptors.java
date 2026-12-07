package annotate4j.classfile.utils;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The class names inside a descriptor.
 *
 * @author Eugene Savin
 */
public final class Descriptors {

    private Descriptors() {
    }

    public static Optional<List<String>> classNames(String descriptor) {
        throw new UnsupportedOperationException("Descriptors.classNames (plan task 2.2)");
    }

    public static Optional<String> rewrite(String descriptor, UnaryOperator<String> classNames) {
        throw new UnsupportedOperationException("Descriptors.rewrite (plan task 2.2)");
    }
}
