package annotate4j.classfile.link;

/**
 * The access flags of the JVM specification, section 4.1, 4.5, 4.6 and 4.7.25, as the
 * class file keeps them, and the questions the reference linker asks of them.
 *
 * @author Eugene Savin
 */
public final class AccessFlags {

    /** {@code ACC_PUBLIC}. */
    public static final int PUBLIC = 0x0001;
    /** {@code ACC_PRIVATE}. */
    public static final int PRIVATE = 0x0002;
    /** {@code ACC_PROTECTED}. */
    public static final int PROTECTED = 0x0004;
    /** {@code ACC_STATIC}. */
    public static final int STATIC = 0x0008;
    /** {@code ACC_FINAL}. */
    public static final int FINAL = 0x0010;
    /** {@code ACC_SUPER} of a class; {@code ACC_SYNCHRONIZED} of a method is the same bit. */
    public static final int SUPER = 0x0020;
    /** {@code ACC_SYNCHRONIZED} of a method. */
    public static final int SYNCHRONIZED = 0x0020;
    /** {@code ACC_VOLATILE} of a field; {@code ACC_BRIDGE} of a method is the same bit. */
    public static final int VOLATILE = 0x0040;
    /** {@code ACC_BRIDGE} of a method (section 4.6). */
    public static final int BRIDGE = 0x0040;
    /** {@code ACC_VARARGS} of a method (section 4.6). */
    public static final int VARARGS = 0x0080;
    /** {@code ACC_NATIVE} of a method (section 4.6). */
    public static final int NATIVE = 0x0100;
    /** {@code ACC_INTERFACE}. */
    public static final int INTERFACE = 0x0200;
    /** {@code ACC_ABSTRACT}. */
    public static final int ABSTRACT = 0x0400;
    /** {@code ACC_STRICT}, {@code strictfp} in the major versions 46 through 60. */
    public static final int STRICT = 0x0800;
    /** {@code ACC_SYNTHETIC}. */
    public static final int SYNTHETIC = 0x1000;
    /** {@code ACC_ANNOTATION}. */
    public static final int ANNOTATION = 0x2000;
    /** {@code ACC_ENUM}. */
    public static final int ENUM = 0x4000;
    /** {@code ACC_MODULE}. */
    public static final int MODULE = 0x8000;

    /** The flags of an access level: exactly one of them is set on a member the specification defines. */
    private static final int ACCESS_LEVEL = PUBLIC | PRIVATE | PROTECTED;

    private AccessFlags() {
    }

    /**
     * Whether the flags have the given one set.
     *
     * @param flags the flags
     * @param flag  the flag or flags, all of which must be set
     * @return {@code true} when every bit of {@code flag} is set
     */
    public static boolean has(int flags, int flag) {
        return (flags & flag) == flag;
    }

    /**
     * The access level of the flags: {@link #PUBLIC}, {@link #PRIVATE}, {@link #PROTECTED},
     * or 0 for the default access of a package.
     *
     * @param flags the flags of a member
     * @return the access level
     */
    public static int level(int flags) {
        return flags & ACCESS_LEVEL;
    }

    /**
     * The flags as text, for the messages of the reports: {@code public static final}.
     *
     * @param flags the flags
     * @return the names of the flags that are set, separated by spaces; {@code ""} for 0
     */
    public static String describe(int flags) {
        StringBuilder text = new StringBuilder();
        flag(text, flags, PUBLIC, "public");
        flag(text, flags, PRIVATE, "private");
        flag(text, flags, PROTECTED, "protected");
        flag(text, flags, STATIC, "static");
        flag(text, flags, FINAL, "final");
        flag(text, flags, SUPER, "super");
        flag(text, flags, SYNCHRONIZED, "synchronized");
        flag(text, flags, VOLATILE, "volatile");
        flag(text, flags, BRIDGE, "bridge");
        flag(text, flags, VARARGS, "varargs");
        flag(text, flags, NATIVE, "native");
        flag(text, flags, INTERFACE, "interface");
        flag(text, flags, ABSTRACT, "abstract");
        flag(text, flags, STRICT, "strictfp");
        flag(text, flags, SYNTHETIC, "synthetic");
        flag(text, flags, ANNOTATION, "annotation");
        flag(text, flags, ENUM, "enum");
        flag(text, flags, MODULE, "module");
        return text.toString();
    }

    private static void flag(StringBuilder text, int flags, int flag, String name) {
        if (has(flags, flag)) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(name);
        }
    }
}
