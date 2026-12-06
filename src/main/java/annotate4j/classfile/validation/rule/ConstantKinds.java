package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;

/**
 * The names of the kinds of constant of the constant pool, as table 4.4-A of the JVM
 * specification spells them, for the messages of the rules that report what kind of
 * entry an index addresses.
 *
 * @author Eugene Savin
 */
final class ConstantKinds {

    private ConstantKinds() {
    }

    /**
     * The name of the kind of a constant pool entry, {@code "CONSTANT_Methodref_info"}
     * for a {@code CONSTANT_Methodref_info} structure.
     *
     * @param entry the entry
     * @return the name of its kind, or {@code "a constant of tag <i>n</i>"} for a tag
     * outside table 4.4-A
     */
    static String of(ConstantPoolItem entry) {
        String kind = switch (entry.getTag() & 0xFF) {
            case 1 -> "CONSTANT_Utf8";
            case 3 -> "CONSTANT_Integer";
            case 4 -> "CONSTANT_Float";
            case 5 -> "CONSTANT_Long";
            case 6 -> "CONSTANT_Double";
            case 7 -> "CONSTANT_Class";
            case 8 -> "CONSTANT_String";
            case 9 -> "CONSTANT_Fieldref";
            case 10 -> "CONSTANT_Methodref";
            case 11 -> "CONSTANT_InterfaceMethodref";
            case 12 -> "CONSTANT_NameAndType";
            case 15 -> "CONSTANT_MethodHandle";
            case 16 -> "CONSTANT_MethodType";
            case 17 -> "CONSTANT_Dynamic";
            case 18 -> "CONSTANT_InvokeDynamic";
            case 19 -> "CONSTANT_Module";
            case 20 -> "CONSTANT_Package";
            default -> null;
        };
        return kind != null ? kind + "_info" : "a constant of tag " + (entry.getTag() & 0xFF);
    }
}
