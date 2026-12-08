package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

/**
 * One place of a class file where a number that can address the constant pool is stored:
 * the field of the model that holds it, the value it holds, and where it is. A site is
 * what the renaming mechanism redirects — the index of a reference to a class, a member or
 * a text — and what its reports address.
 * <p>
 * A site is a scalar field of a structure ({@code element} is {@link #NO_ELEMENT}) or one
 * element of an array or a list of indexes (the position of the element). The site of an
 * instruction — the operand of an {@code ldc}, an {@code invoke}, a {@code new} — is
 * distinguished by its offset in {@code code[]}; its owner is the instruction.
 * <p>
 * The index is read as the unsigned {@code u1} or {@code u2} it is: the model keeps an
 * index in a signed {@code short} or {@code byte}.
 *
 * @param entry            the class file the site is in
 * @param kind             what the number addresses
 * @param owner            the structure or the instruction that holds the field
 * @param field            the name of the field of the model
 * @param element          the position of the element in its array or list, or {@link #NO_ELEMENT}
 * @param index            the value as an unsigned number
 * @param instructionOffset the offset of the opcode of the instruction in {@code code[]}, or {@link #NO_INSTRUCTION}
 * @param address          where the owner stands in the file
 * @author Eugene Savin
 */
public record ReferenceSite(ClassFileEntry entry, SiteKind kind, Object owner, String field, int element, int index,
                            int instructionOffset, SiteAddress address) {

    /** The element of a scalar field: no position in an array or a list. */
    public static final int NO_ELEMENT = -1;
    /** A field of a structure: not an instruction operand. */
    public static final int NO_INSTRUCTION = -1;

    /**
     * Whether the site is the operand of an instruction.
     *
     * @return {@code true} for an operand of an instruction
     */
    public boolean isInstruction() {
        return instructionOffset != NO_INSTRUCTION;
    }

    /**
     * Where the site is: the binary name of the class with its multi-release identity, the
     * source it comes from, and the address of the structure in the file —
     * {@code org/yaml/snakeyaml/nodes/Node@base (<source>!<path>) / method #3 «tag» ()V / attribute «Code» / code[4]};
     * the element of a list or an array of indexes adds its position:
     * {@code ... / attribute «Module» / uses_index[0]}.
     *
     * @return the address of the site
     */
    public String location() {
        String where = where(entry()) + " / " + address.suffix();
        // the element of a list or an array of indexes stands out by its position: uses_index[0], bootstrap_arguments[2]
        return element == NO_ELEMENT ? where : where + " / " + itemName(field) + "[" + element + "]";
    }

    /**
     * The class file a location starts with: the binary name of the class with its
     * multi-release identity and the place it comes from.
     *
     * @param entry a class file of a space
     * @return {@code org/yaml/snakeyaml/nodes/Node@base (<source>!<path>)}, or
     *         {@code com/x/Foo@base (added by hand)} for a model that was added by hand
     */
    public static String where(ClassFileEntry entry) {
        return entry.binaryName() + "@" + (entry.version() == 0 ? "base" : Integer.toString(entry.version()))
                + (entry.source().isPresent() ? " (" + entry.location() + ")" : " " + entry.location());
    }

    /**
     * The name of a field of the model the way the specification writes the item:
     * {@code usesIndex} is {@code uses_index}, {@code exceptionIndexTable} is
     * {@code exception_index_table}, {@code interfaceIndexList} is {@code interface_index}.
     */
    static String itemName(String field) {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < field.length(); i++) {
            char c = field.charAt(i);
            if (Character.isUpperCase(c)) {
                name.append('_').append(Character.toLowerCase(c));
            } else {
                name.append(c);
            }
        }
        if (name.toString().endsWith("_list")) {
            name.setLength(name.length() - "_list".length());
        }
        return name.toString();
    }

    /**
     * The nearest structure on the path of the site that is an instance of the class.
     *
     * @param type a class of the model
     * @return the nearest structure of that class, or {@code null}
     */
    public <T> T enclosing(Class<T> type) {
        return address.enclosing(type);
    }

    @Override
    public String toString() {
        return location();
    }
}
