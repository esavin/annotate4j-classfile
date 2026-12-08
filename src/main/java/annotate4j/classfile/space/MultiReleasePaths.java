package annotate4j.classfile.space;

import java.util.OptionalInt;

/**
 * The paths of the versioned entries of a multi-release jar. A versioned entry lives under
 * {@code META-INF/versions/} (JEP 238); a path of the <b>strict</b> form is
 * {@code META-INF/versions/<N>/<rest>}, where {@code N} is a version of 9 or above written
 * as a decimal number without leading zeros and {@code <rest>} is not empty. Only the
 * strict form says which class version the entry is: a virtual machine selects a
 * versioned entry by comparing the directory name with the decimal string of its own
 * major version, so a directory {@code 09} or {@code 9.0} is never selected and would
 * change the meaning of an entry when it is written and read again. The space therefore
 * reads a class file under the prefix only when the path is strict and refuses the others
 * with a {@link ClassSpaceException}.
 *
 * @author Eugene Savin
 */
public final class MultiReleasePaths {

    /** The prefix of the versioned entries of a multi-release jar: {@code META-INF/versions/}. */
    public static final String PREFIX = "META-INF/versions/";

    /** The first version a versioned entry may name (JEP 238: versioned entries start with 9). */
    private static final int FIRST_VERSION = 9;

    private MultiReleasePaths() {
    }

    /**
     * The version of a path of the strict form {@code META-INF/versions/<N>/<rest>}; empty
     * for every other path — outside {@code META-INF/versions/} or under it in a form that
     * is not strict.
     *
     * @param path the path of an entry
     * @return the version the path names, or empty
     */
    public static OptionalInt strictVersion(String path) {
        if (!path.startsWith(PREFIX)) {
            return OptionalInt.empty();
        }
        int slash = path.indexOf('/', PREFIX.length());
        if (slash < 0 || slash + 1 >= path.length()) {
            return OptionalInt.empty();     // no version directory, or nothing after it
        }
        String number = path.substring(PREFIX.length(), slash);
        for (int i = 0; i < number.length(); i++) {
            char c = number.charAt(i);
            if (c < '0' || c > '9') {
                return OptionalInt.empty();     // not a decimal number: 9.0, x, a leading +
            }
        }
        if (number.isEmpty() || (number.length() > 1 && number.charAt(0) == '0')) {
            return OptionalInt.empty();     // empty, or written with leading zeros
        }
        if (number.length() > 9) {
            return OptionalInt.empty();     // no version of the class file format has ten digits
        }
        int version = Integer.parseInt(number);
        return version >= FIRST_VERSION ? OptionalInt.of(version) : OptionalInt.empty();
    }

    /**
     * The multi-release version a class file is the file of, from its path: 0 for a path
     * outside {@code META-INF/versions/}, {@code N} for the strict form.
     *
     * @param path     the path of the class file in its source
     * @param location the address of the entry, for the message
     * @return the version, 0 for the base file
     * @throws ClassSpaceException when the path is under {@code META-INF/versions/} and is
     *                            not of the strict form
     */
    public static int classVersion(String path, String location) throws ClassSpaceException {
        if (!path.startsWith(PREFIX)) {
            return 0;
        }
        OptionalInt version = strictVersion(path);
        if (version.isEmpty()) {
            throw new ClassSpaceException("the entry '" + path + "' of " + location + " is a class file under "
                    + PREFIX + " in a form that is not strict: the version must be a decimal number of 9 or above"
                    + " without leading zeros, followed by / and a non-empty path (" + PREFIX + "N/...); a virtual"
                    + " machine would never select the entry, and writing and reading it again could change the"
                    + " version it belongs to");
        }
        return version.getAsInt();
    }
}
