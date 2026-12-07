package annotate4j.classfile.space;

import java.io.IOException;

/**
 * A source cannot become part of a {@link ClassSpace}: a duplicate class, a colliding
 * path, a class file in an ambiguous multi-release path, a name the model does not
 * resolve. A checked exception, an {@link IOException}: the space refuses the source and
 * stays as it was.
 *
 * @author Eugene Savin
 */
public class ClassSpaceException extends IOException {

    public ClassSpaceException(String message) {
        super(message);
    }

    public ClassSpaceException(String message, Throwable cause) {
        super(message, cause);
    }
}
