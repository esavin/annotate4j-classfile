package annotate4j.classfile.version;

import annotate4j.classfile.structure.ClassFile;

/**
 * The version of the class file format of one class file: its {@code minor_version} and
 * {@code major_version} items (the JVM specification, section 4.1), written
 * {@code major.minor} — {@code 52.0} is the format of Java 8, {@code 58.65535} a preview
 * class file of Java 14. The specification of Java SE 25 defines the major versions 45
 * through 69; the model is built for 48.0 through 69.0 ({@link #isSupported()}) and reads
 * the others without guarantee. A class file of major version 56 or above has the minor
 * version 0, or 65535 when it depends on the preview features of its release
 * ({@link #isPreview()}).
 * <p>
 * The model keeps both items as a {@code short}; {@link #of(ClassFile)} reads them as the
 * unsigned {@code u2} they are.
 *
 * @param major the {@code major_version} item: the number of the Java SE release plus 44
 * @param minor the {@code minor_version} item: 0, or 65535 for a preview class file
 * @author Eugene Savin
 */
public record ClassFileVersion(int major, int minor) implements Comparable<ClassFileVersion> {

    /** The {@code minor_version} of a preview class file (the JVM specification, section 4.1). */
    public static final int PREVIEW_MINOR = 65535;

    /**
     * How many releases before the one a feature is final in its structures appear in
     * preview class files: two, as the preview class files of the JDK 14, 15 and 16
     * compilers show (see {@link #defines}).
     */
    private static final int PREVIEW_WINDOW = 2;

    /** Java 1.4: the oldest version the model is built for. */
    public static final ClassFileVersion JAVA_1_4 = new ClassFileVersion(48, 0);
    public static final ClassFileVersion JAVA_5 = new ClassFileVersion(49, 0);
    public static final ClassFileVersion JAVA_6 = new ClassFileVersion(50, 0);
    public static final ClassFileVersion JAVA_7 = new ClassFileVersion(51, 0);
    public static final ClassFileVersion JAVA_8 = new ClassFileVersion(52, 0);
    public static final ClassFileVersion JAVA_9 = new ClassFileVersion(53, 0);
    public static final ClassFileVersion JAVA_10 = new ClassFileVersion(54, 0);
    public static final ClassFileVersion JAVA_11 = new ClassFileVersion(55, 0);
    /** Java 12: the first release with preview class files. */
    public static final ClassFileVersion JAVA_12 = new ClassFileVersion(56, 0);
    public static final ClassFileVersion JAVA_13 = new ClassFileVersion(57, 0);
    public static final ClassFileVersion JAVA_14 = new ClassFileVersion(58, 0);
    public static final ClassFileVersion JAVA_15 = new ClassFileVersion(59, 0);
    public static final ClassFileVersion JAVA_16 = new ClassFileVersion(60, 0);
    public static final ClassFileVersion JAVA_17 = new ClassFileVersion(61, 0);
    public static final ClassFileVersion JAVA_18 = new ClassFileVersion(62, 0);
    public static final ClassFileVersion JAVA_19 = new ClassFileVersion(63, 0);
    public static final ClassFileVersion JAVA_20 = new ClassFileVersion(64, 0);
    public static final ClassFileVersion JAVA_21 = new ClassFileVersion(65, 0);
    public static final ClassFileVersion JAVA_22 = new ClassFileVersion(66, 0);
    public static final ClassFileVersion JAVA_23 = new ClassFileVersion(67, 0);
    public static final ClassFileVersion JAVA_24 = new ClassFileVersion(68, 0);
    /** Java 25: the release the specification the model is built from describes. */
    public static final ClassFileVersion JAVA_25 = new ClassFileVersion(69, 0);

    /**
     * Both items are {@code u2} of the file: a value outside 0 through 65535 is not a
     * version of the class file format.
     */
    public ClassFileVersion {
        requireU2(major, "major");
        requireU2(minor, "minor");
    }

    /**
     * The version of a class file as the model read it. The model keeps a {@code u2} in a
     * {@code short}, so the minor version 65535 of a preview class file is the negative
     * {@code -1} there; here both items are the unsigned values of the file.
     *
     * @param classFile a loaded class file
     * @return its {@code major_version} and {@code minor_version}
     */
    public static ClassFileVersion of(ClassFile classFile) {
        return new ClassFileVersion(classFile.getMajorVersion() & 0xFFFF, classFile.getMinorVersion() & 0xFFFF);
    }

    /**
     * Whether this is a preview class file: its {@code minor_version} is 65535 and the file
     * depends on the preview features of its release (the JVM specification, section 4.1).
     *
     * @return {@code true} when the minor version is 65535
     */
    public boolean isPreview() {
        return minor == PREVIEW_MINOR;
    }

    /**
     * Whether the file is of a version the model is built for: from {@link #JAVA_1_4} to
     * {@link #JAVA_25}. The range is one of major versions, so the preview class files of
     * its releases belong to it as well; a file below it is read without guarantee, a file
     * above it is newer than the specification the model is built from.
     *
     * @return {@code true} from 48.0 through 69.0 and its preview class files
     */
    public boolean isSupported() {
        return major >= JAVA_1_4.major && major <= JAVA_25.major;
    }

    /**
     * Whether this version of the class file format defines a structure that first appeared
     * in {@code since}: the tables of the specification give, for every constant, attribute
     * and instruction, the version that first defined it, and in a class file of version
     * {@code v} each of them must have been defined in {@code v} or earlier (the JVM
     * specification, sections 4.4, 4.7 and 6.5).
     * <p>
     * One case is not in the tables: a preview class file of a release uses the structures
     * of a feature that is preview in that release and becomes final in a later one. The
     * preview class files of the JDK 14, 15 and 16 compilers show how far that reaches:
     * {@code Record} is 60.0 in the tables and present in 58.65535 and 59.65535,
     * {@code PermittedSubclasses} is 61.0 and present in 59.65535 and 60.65535 — a preview
     * feature was seen up to two releases before it is final (decision D7 of the plan). A
     * preview class file of major version {@code M}, that is one with the minor version
     * 65535 and major 56 or above (section 4.1), therefore defines every structure of the
     * releases up to {@code M + 2}. Below major 56 a minor version of 65535 does not mark
     * a preview class file, and nothing is allowed beyond the tables.
     *
     * @param since the version that first defined the structure
     * @return {@code true} when a class file of this version may contain the structure
     */
    public boolean defines(ClassFileVersion since) {
        if (compareTo(since) >= 0) {
            return true;
        }
        return isPreview() && major >= JAVA_12.major && since.major <= major + PREVIEW_WINDOW;
    }

    /**
     * The version a structure of the model first appeared in: the {@link Since} its class
     * carries, or {@code null} when it carries none — everything that exists since 45.3,
     * which is defined in every version of the class file format.
     *
     * @param structureType the class of a structure of the model
     * @return the {@code @Since} of the class as a version, or {@code null}
     */
    public static ClassFileVersion introducedIn(Class<?> structureType) {
        Since since = structureType.getAnnotation(Since.class);
        return since == null ? null : new ClassFileVersion(since.major(), since.minor());
    }

    /**
     * Whether this version of the class file format defines a structure of the given class:
     * {@link #defines(ClassFileVersion)} of the version the class is marked with, and true
     * for a class that is not marked at all. This is the one comparison the validator makes
     * between a structure and the version of the file.
     *
     * @param structureType the class of a structure of the model
     * @return {@code true} when a class file of this version may contain the structure
     */
    public boolean defines(Class<?> structureType) {
        ClassFileVersion since = introducedIn(structureType);
        return since == null || defines(since);
    }

    /**
     * The order of the versions: by major version, then by minor version, so that a preview
     * class file comes after the final format of its release and before the next release —
     * {@code 58.0 < 58.65535 < 59.0}.
     */
    @Override
    public int compareTo(ClassFileVersion other) {
        int byMajor = Integer.compare(major, other.major);
        return byMajor != 0 ? byMajor : Integer.compare(minor, other.minor);
    }

    /**
     * The version as {@code major.minor}, the way the specification writes it: {@code 52.0},
     * {@code 58.65535}.
     */
    @Override
    public String toString() {
        return major + "." + minor;
    }

    private static void requireU2(int value, String item) {
        if (value < 0 || value > 0xFFFF) {
            throw new IllegalArgumentException(item + "_version " + value + " is not a u2: the item is an unsigned 16-bit number");
        }
    }
}
