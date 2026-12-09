package annotate4j.classfile.rename;

import annotate4j.classfile.utils.ModifiedUtf8;

/**
 * What a new name must be to be written into a class file (plan task 5.3; sections 4.2.1
 * and 4.2.2 of the specification): a binary name is identifiers separated by {@code /},
 * each of at least one code point and without {@code .}, {@code ;} and {@code [} — and
 * without {@code <}, {@code >} and {@code :}, which a signature can not spell inside an
 * identifier. A name under {@code java/} is refused: the packages of the platform are
 * not the mechanism's to fill. A name under {@code META-INF/versions/} is refused: its
 * canonical path would be the path of a versioned file of a multi-release jar. A name is
 * at most 65 535 bytes in modified UTF-8, the most a {@code Utf8} entry holds. A package
 * is a binary name that may be empty.
 *
 * @author Eugene Savin
 */
final class BinaryNames {

    /** The most bytes a {@code CONSTANT_Utf8_info} structure holds: its {@code length} is a {@code u2}. */
    private static final int MAX_BYTES = 0xFFFF;

    private BinaryNames() {
    }

    /**
     * Whether a binary name is one a class file can spell.
     *
     * @param name the name
     * @return {@code true} when {@link #problem(String)} finds nothing wrong with it
     */
    static boolean isValid(String name) {
        return problem(name) == null;
    }

    /**
     * What is wrong with a binary name.
     *
     * @param name the name
     * @return the reason it is not a binary name a class file can spell, or {@code null} when it is one
     */
    static String problem(String name) {
        if (name.isEmpty()) {
            return "an empty name names no class";
        }
        if (name.startsWith("META-INF/versions/")) {
            return "a class under META-INF/versions/ would be written under the path of a versioned file of a"
                    + " multi-release jar, which a virtual machine reads as the file of one runtime version only";
        }
        if (name.equals("java") || name.startsWith("java/")) {
            return "the packages under java/ are the packages of the platform, not the mechanism's to fill";
        }
        int bytes = ModifiedUtf8.byteLength(name);
        if (bytes > MAX_BYTES) {
            return "the name takes " + Texts.grouped(bytes) + " bytes in modified UTF-8, more than the " + Texts.grouped(MAX_BYTES)
                    + " a CONSTANT_Utf8_info structure can hold (the JVM specification, section 4.4.7)";
        }
        int identifierStart = 0;
        for (int i = 0; i <= name.length(); i++) {
            if (i < name.length() && name.charAt(i) != '/') {
                char c = name.charAt(i);
                if (c == '.' || c == ';' || c == '[') {
                    return "the character '" + c + "' can not stand in a binary name (the JVM specification, sections"
                            + " 4.2.1 and 4.2.2)";
                }
                if (c == '<' || c == '>' || c == ':') {
                    return "the character '" + c + "' can not stand in a binary name: a signature could not spell it"
                            + " (the JVM specification, section 4.7.9.1)";
                }
                continue;
            }
            if (i == identifierStart) {
                return "the binary name has an empty identifier" + (i == 0 ? " before its first slash" : i == name.length()
                        ? " after its last slash" : " between two slashes");
            }
            identifierStart = i + 1;
        }
        return null;
    }

    /**
     * What is wrong with a package: what is wrong with a binary name, except that the
     * empty package — the default package — is a package.
     *
     * @param aPackage the package
     * @return the reason, or {@code null} when the package is one a class file can spell
     */
    static String packageProblem(String aPackage) {
        return aPackage.isEmpty() ? null : problem(aPackage);
    }

    /**
     * What is wrong with the new name of a member: a simple name — a binary name of one
     * identifier, without a slash — that is not the name of a constructor or of a class
     * initializer, which the mechanism never gives.
     *
     * @param name the name
     * @return the reason it is not a simple name a class file can spell, or {@code null} when it is one
     */
    static String memberProblem(String name) {
        if (name.equals("<init>") || name.equals("<clinit>")) {
            return "the name of a constructor or of a class initializer is not a name the mechanism gives";
        }
        if (name.indexOf('/') >= 0) {
            return "the name of a member is a simple name, and '" + name + "' holds a slash";
        }
        return problem(name);
    }
}
