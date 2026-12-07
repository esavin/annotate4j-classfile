package annotate4j.classfile.link;

/**
 * What a field of the model that holds a number of the width of a {@code u2} is: the
 * classification of every ordered field of the type {@code short}, {@code short[]} or
 * {@code List<Short>} of the model (plan task 3.1). An index of the constant pool is
 * always a {@code u2}, so only a field of one of these types can be one; a field of the
 * type {@code byte}, {@code int} or {@code long} is never an index. The kind says what
 * the entry at the index is, and — for a {@link #CLASS_INDEX} — which entry the index
 * leads to:
 * <ul>
 * <li>{@link #NOT_POOL} — a counter, a length, a flag word, a version, an offset, a slot
 *     of a local variable: a {@code u2} that is not an index into the constant pool;</li>
 * <li>the kinds of an index into the constant pool, which say what the entry at the index
 *     must be: {@link #CLASS_INDEX} a {@code CONSTANT_Class_info}, {@link #NAT_INDEX} a
 *     {@code CONSTANT_NameAndType_info}, {@link #MEMBER_REF_INDEX} a {@code CONSTANT_Fieldref_info},
 *     {@code CONSTANT_Methodref_info} or {@code CONSTANT_InterfaceMethodref_info},
 *     {@link #METHOD_HANDLE_INDEX} a {@code CONSTANT_MethodHandle_info},
 *     {@link #CONSTANT_INDEX} a loadable constant or a dynamic constant,
 *     {@link #MODULE_INDEX} a {@code CONSTANT_Module_info}, {@link #PACKAGE_INDEX} a
 *     {@code CONSTANT_Package_info};</li>
 * <li>the roles of a {@code CONSTANT_Utf8_info} entry — what the text at the index is:
 *     {@link #CLASS_NAME} a binary name or the descriptor of an array type,
 *     {@link #DESCRIPTOR} a field, method or return descriptor, {@link #SIGNATURE} a
 *     generic signature, {@link #MEMBER_NAME} the name of a field, a method or a record
 *     component, {@link #ANNOTATION_ELEMENT} the name of an element of an annotation,
 *     {@link #ENUM_CONSTANT} the name of a constant of an enumeration,
 *     {@link #INNER_NAME} the simple name of a nested class, {@link #STRING} the value of
 *     a string constant, {@link #ANNOTATION_STRING} the string value of an element of an
 *     annotation, {@link #TEXT} any other text.</li>
 * </ul>
 * The roles of a {@code Utf8} entry are the kinds of every field that points at it.
 *
 * @author Eugene Savin
 */
public enum SiteKind {
    /** An index of a {@code CONSTANT_Class_info} entry. */
    CLASS_INDEX,
    /** A {@code CONSTANT_Utf8_info} that is a binary name, or the descriptor of an array type. */
    CLASS_NAME,
    /** A {@code CONSTANT_Utf8_info} that is a descriptor. */
    DESCRIPTOR,
    /** A {@code CONSTANT_Utf8_info} that is a signature. */
    SIGNATURE,
    /** A {@code CONSTANT_Utf8_info} that is the name of a field, a method or a record component. */
    MEMBER_NAME,
    /** A {@code CONSTANT_Utf8_info} that is the name of an element of an annotation type. */
    ANNOTATION_ELEMENT,
    /** A {@code CONSTANT_Utf8_info} that is the name of a constant of an enumeration. */
    ENUM_CONSTANT,
    /** A {@code CONSTANT_Utf8_info} that is the simple name of a nested class. */
    INNER_NAME,
    /** A {@code CONSTANT_Utf8_info} that is the value of a string constant. */
    STRING,
    /** A {@code CONSTANT_Utf8_info} that is the string value of an element of an annotation. */
    ANNOTATION_STRING,
    /** A {@code CONSTANT_Utf8_info} that is any other text: an attribute name, a source file name, a module name. */
    TEXT,
    /** An index of a {@code CONSTANT_NameAndType_info} entry. */
    NAT_INDEX,
    /** An index of a {@code CONSTANT_Fieldref_info}, {@code CONSTANT_Methodref_info} or {@code CONSTANT_InterfaceMethodref_info}. */
    MEMBER_REF_INDEX,
    /** An index of a {@code CONSTANT_MethodHandle_info} entry. */
    METHOD_HANDLE_INDEX,
    /**
     * An index of a constant the tag of the entry at it selects: {@code CONSTANT_Integer_info},
     * {@code CONSTANT_Float_info}, {@code CONSTANT_Long_info}, {@code CONSTANT_Double_info},
     * {@code CONSTANT_String_info}, {@code CONSTANT_Class_info}, {@code CONSTANT_MethodHandle_info},
     * {@code CONSTANT_MethodType_info}, {@code CONSTANT_Dynamic_info} or
     * {@code CONSTANT_InvokeDynamic_info}.
     */
    CONSTANT_INDEX,
    /** An index of a {@code CONSTANT_Module_info} entry. */
    MODULE_INDEX,
    /** An index of a {@code CONSTANT_Package_info} entry. */
    PACKAGE_INDEX,
    /** Not an index into the constant pool: a counter, a length, a flag word, a version, an offset, a slot. */
    NOT_POOL;

    /**
     * Whether a field of this kind holds an index into the constant pool.
     *
     * @return {@code true} for every kind but {@link #NOT_POOL}
     */
    public boolean isPoolIndex() {
        return this != NOT_POOL;
    }

    /**
     * Whether this is one of the three type roles — {@link #CLASS_NAME}, {@link #DESCRIPTOR}
     * and {@link #SIGNATURE} — the texts that name classes by the grammar of the
     * specification and that the renaming mechanism rewrites.
     *
     * @return {@code true} for a type role
     */
    public boolean isTypeRole() {
        return this == CLASS_NAME || this == DESCRIPTOR || this == SIGNATURE;
    }

    /**
     * Whether a field of this kind points at a {@code CONSTANT_Utf8_info} entry, and so
     * gives that entry one of its roles.
     *
     * @return {@code true} when the entry at the index is a {@code Utf8} constant
     */
    public boolean isUtf8Role() {
        return isTypeRole() || this == MEMBER_NAME || this == ANNOTATION_ELEMENT || this == ENUM_CONSTANT
                || this == INNER_NAME || this == STRING || this == ANNOTATION_STRING || this == TEXT;
    }
}
