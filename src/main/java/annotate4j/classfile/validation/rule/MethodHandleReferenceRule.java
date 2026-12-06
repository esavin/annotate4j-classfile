package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.FieldRefInfo;
import annotate4j.classfile.structure.constantpool.InterfaceMethodRefInfo;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodRefInfo;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-11 (error): the {@code reference_index} of a {@code CONSTANT_MethodHandle_info}
 * must address the kind of constant pool entry its {@code reference_kind} demands (the
 * JVM specification, section 4.4.8): a {@code CONSTANT_Fieldref_info} for the kinds 1
 * ({@code REF_getField}) through 4 ({@code REF_putStatic}), a
 * {@code CONSTANT_Methodref_info} for the kinds 5 ({@code REF_invokeVirtual}) and 8
 * ({@code REF_newInvokeSpecial}), a {@code CONSTANT_InterfaceMethodref_info} for the
 * kind 9 ({@code REF_invokeInterface}); for the kinds 6 ({@code REF_invokeStatic}) and
 * 7 ({@code REF_invokeSpecial}) a {@code CONSTANT_Methodref_info} in a file below 52.0,
 * and either a {@code CONSTANT_Methodref_info} or a
 * {@code CONSTANT_InterfaceMethodref_info} from 52.0 on. The {@code reference_kind}
 * itself must be in the range 1 to 9. A reference that leads nowhere in the pool is
 * skipped: the validity of the indexes is rule S-06.
 *
 * @author Eugene Savin
 */
public class MethodHandleReferenceRule implements ValidationRule {

    /** The names of the reference kinds, from 1 to 9, as section 4.4.8 gives them. */
    private static final String[] REFERENCE_KINDS = {
            "REF_getField", "REF_getStatic", "REF_putField", "REF_putStatic", "REF_invokeVirtual",
            "REF_invokeStatic", "REF_invokeSpecial", "REF_newInvokeSpecial", "REF_invokeInterface"};

    @Override
    public String id() {
        return "V-11";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkConstantPoolEntry(int index, ConstantPoolItem entry, String location, ValidationContext context) {
        if (!(entry instanceof MethodHandleInfo handle)) {
            return;
        }
        int kind = handle.getReferenceKind() & 0xFF;
        if (kind < 1 || kind > 9) {
            context.report(this, "reference_kind is " + kind + ": the value of the reference_kind item must be in the"
                    + " range 1 to 9 (the JVM specification, section 4.4.8)", location);
            return;
        }
        ConstantPoolItem reference = context.poolEntry(handle.getReferenceIndex());
        if (reference == null) {
            return;     // the validity of the index is rule S-06
        }
        String expected = switch (kind) {
            case 1, 2, 3, 4 -> reference instanceof FieldRefInfo ? null : "a CONSTANT_Fieldref_info";
            case 5, 8 -> reference instanceof MethodRefInfo ? null : "a CONSTANT_Methodref_info";
            case 6, 7 -> {
                if (reference instanceof MethodRefInfo) {
                    yield null;
                }
                if (reference instanceof InterfaceMethodRefInfo
                        && context.version().compareTo(ClassFileVersion.JAVA_8) >= 0) {
                    yield null;     // a CONSTANT_InterfaceMethodref_info is allowed here from 52.0 on
                }
                yield context.version().compareTo(ClassFileVersion.JAVA_8) >= 0
                        ? "a CONSTANT_Methodref_info or a CONSTANT_InterfaceMethodref_info"
                        : "a CONSTANT_Methodref_info, as the class file version " + context.version() + " is less than 52.0";
            }
            default -> reference instanceof InterfaceMethodRefInfo ? null : "a CONSTANT_InterfaceMethodref_info";
        };
        if (expected != null) {
            context.report(this, "a CONSTANT_MethodHandle_info with reference_kind " + kind + " (" + REFERENCE_KINDS[kind - 1]
                    + ") refers to " + ConstantKinds.of(reference) + " at constant_pool #" + (handle.getReferenceIndex() & 0xFFFF)
                    + ", but the entry must be " + expected + " (the JVM specification, section 4.4.8)", location);
        }
    }
}
