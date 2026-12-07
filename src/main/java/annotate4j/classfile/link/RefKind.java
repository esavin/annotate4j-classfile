package annotate4j.classfile.link;

/**
 * The kind of a symbolic reference to a member of a class or an interface: the tag of the
 * constant pool entry it is (the JVM specification, section 4.4.2), which selects the rule
 * it resolves by.
 *
 * @author Eugene Savin
 */
public enum RefKind {
    /** {@code CONSTANT_Fieldref_info}, tag 9: field resolution, section 5.4.3.2. */
    FIELD,
    /** {@code CONSTANT_Methodref_info}, tag 10: method resolution, section 5.4.3.3. */
    METHOD,
    /** {@code CONSTANT_InterfaceMethodref_info}, tag 11: interface method resolution, section 5.4.3.4. */
    INTERFACE_METHOD;

    /**
     * The kind of a reference to a member with that descriptor: a method descriptor starts
     * with {@code (}.
     *
     * @param descriptor the descriptor of the member
     * @return {@link #FIELD} for a field descriptor, {@link #METHOD} for a method descriptor
     */
    public static RefKind ofDescriptor(String descriptor) {
        return descriptor.startsWith("(") ? METHOD : FIELD;
    }

    /**
     * Whether the reference is to a method.
     *
     * @return {@code true} for a method reference
     */
    public boolean isMethod() {
        return this != FIELD;
    }
}
