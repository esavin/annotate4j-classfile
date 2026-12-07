package annotate4j.classfile.link;

/**
 * How a place in a file of the class space uses a member (plan task 3.5). The kinds tell
 * a resolution from a selection apart, and a member reference from the places that name
 * a member without a reference to it.
 *
 * @author Eugene Savin
 */
public enum UsageKind {
    /** A member reference — a {@code CONSTANT_Fieldref_info}, {@code CONSTANT_Methodref_info} or {@code CONSTANT_InterfaceMethodref_info} entry — resolves to the member in a view. */
    RESOLUTION,
    /** A member reference resolves to a set the specification lets a virtual machine choose from, and the member is one of the candidates. */
    CANDIDATE,
    /** A {@code invokevirtual} or {@code invokeinterface} selects the member for a run-time class of the space. */
    SELECTION,
    /** An {@code invokespecial} or {@code invokestatic} resolves to the member: the instruction invokes it. */
    INVOCATION,
    /** An {@code EnclosingMethod} attribute names the method as the one a class is declared in. */
    ENCLOSING_METHOD,
    /** The element of an annotation is the method of the annotation type that declares it. */
    ANNOTATION_ELEMENT,
    /** The constant of an enumeration is named by the {@code enum_const_value} of an annotation element. */
    ENUM_CONSTANT,
    /** A {@code CONSTANT_MethodHandle_info} — a bootstrap method, or an argument of one — refers to the member. */
    METHOD_HANDLE,
    /** The file has a {@code code[]} the model can not decode: whether its instructions use the member can not be told. */
    UNKNOWN;

    /**
     * Whether the use is decided by the rules of the specification in a runtime view —
     * resolution, candidate, selection, invocation — rather than being a fact of the file.
     *
     * @return {@code true} for a use that depends on the view
     */
    public boolean dependsOnView() {
        return this == RESOLUTION || this == CANDIDATE || this == SELECTION || this == INVOCATION || this == METHOD_HANDLE
                || this == UNKNOWN;
    }
}
