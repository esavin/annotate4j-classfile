package annotate4j.classfile.link;

/**
 * A field or a method — a constructor is the method {@code <init>} — declared by a class
 * or an interface outside the class space, as the provider of external declarations read
 * it.
 *
 * @param name                the name, as the constant pool spells it
 * @param descriptor          the field or method descriptor
 * @param accessFlags         the {@code access_flags} of the member
 * @param signaturePolymorphic whether the method is signature polymorphic (the JVM specification, section 2.9.3):
 *                            declared in {@code java.lang.invoke.MethodHandle} or {@code java.lang.invoke.VarHandle}
 *                            with one parameter of {@code Object[]}, {@code ACC_NATIVE} and {@code ACC_VARARGS}
 * @author Eugene Savin
 */
public record ExternalMember(String name, String descriptor, int accessFlags, boolean signaturePolymorphic) {

    /**
     * Whether the member is a method — a constructor included — rather than a field: the
     * descriptor of a method starts with {@code (}.
     *
     * @return {@code true} for a method
     */
    public boolean isMethod() {
        return descriptor.startsWith("(");
    }

    /**
     * Whether the member has the given flag or flags set.
     *
     * @param flag the flag or flags
     * @return {@code true} when every bit is set
     */
    public boolean has(int flag) {
        return AccessFlags.has(accessFlags, flag);
    }
}
