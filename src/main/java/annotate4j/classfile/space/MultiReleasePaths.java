package annotate4j.classfile.space;

/**
 * The paths of the versioned entries of a multi-release jar: the prefix every one of them
 * starts with, and the form a path must have to be the entry of a version.
 *
 * @author Eugene Savin
 */
final class MultiReleasePaths {

    /** The prefix of the versioned entries of a multi-release jar: {@code META-INF/versions/}. */
    static final String PREFIX = "META-INF/versions/";

    private MultiReleasePaths() {
    }
}
