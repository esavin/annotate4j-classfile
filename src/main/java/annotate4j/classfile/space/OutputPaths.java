package annotate4j.classfile.space;

import java.util.OptionalInt;

/**
 * The one rule a path of the output must follow so that writing a space and reading it
 * again gives the same space: the path a class file is written under must read back as a
 * file of the same multi-release version. The space applies the rule when it attaches a
 * class added by hand, and the jar writer applies it again before it writes anything — the
 * writer does not trust the space to be consistent.
 *
 * @author Eugene Savin
 */
final class OutputPaths {

    private OutputPaths() {
    }

    /**
     * Checks the path a class file would be written under: a base file must not be written
     * under {@code META-INF/versions/<N>/...}, and a file of the version {@code N} must be
     * written under exactly that directory — read back, any other path would make the
     * file a file of another version of its class, or of no version.
     *
     * @param file a class file of a space
     * @throws ClassSpaceException when the path would change the version of the file
     */
    static void checkMultiRelease(ClassFileEntry file) throws ClassSpaceException {
        String path = file.outputPath();
        OptionalInt ofPath = MultiReleasePaths.strictVersion(path);
        if (file.version() == 0 && ofPath.isPresent()) {
            throw new ClassSpaceException("the " + kind(file) + " " + file.binaryName() + " of " + file.location()
                    + " would be written under '" + path + "', the path of a file of the multi-release version "
                    + ofPath.getAsInt() + ": written and read again, it would be the file of version " + ofPath.getAsInt()
                    + " of its class instead of its base file; a base file must be written outside " + MultiReleasePaths.PREFIX);
        }
        if (file.version() > 0 && (ofPath.isEmpty() || ofPath.getAsInt() != file.version())) {
            throw new ClassSpaceException("the " + kind(file) + " " + file.binaryName() + " of " + file.location()
                    + " is the file of the multi-release version " + file.version() + " and would be written under '" + path
                    + "', which reads back as " + (ofPath.isEmpty() ? "no versioned file" : "the file of version " + ofPath.getAsInt())
                    + "; it must be written under " + MultiReleasePaths.PREFIX + file.version() + "/");
        }
    }

    private static String kind(ClassFileEntry file) {
        return file.isModule() ? "module descriptor" : "class";
    }
}
