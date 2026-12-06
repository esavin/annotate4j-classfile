package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.DoubleInfo;
import annotate4j.classfile.structure.constantpool.DynamicInfo;
import annotate4j.classfile.structure.constantpool.FloatInfo;
import annotate4j.classfile.structure.constantpool.IntegerInfo;
import annotate4j.classfile.structure.constantpool.LongInfo;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.operation.Ldc2WOperation;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.LdcWOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-10 (error): the operand of an {@code ldc} or {@code ldc_w} instruction must
 * address a constant that is loadable in the version of the file — {@code CONSTANT_Integer},
 * {@code CONSTANT_Float} and {@code CONSTANT_String} since 45.3, {@code CONSTANT_Class}
 * since 49.0, {@code CONSTANT_MethodHandle} and {@code CONSTANT_MethodType} since 51.0,
 * {@code CONSTANT_Dynamic} since 55.0 (the JVM specification, table 4.4-C) — and not a
 * {@code CONSTANT_Long}, a {@code CONSTANT_Double} or a {@code CONSTANT_Dynamic} whose
 * descriptor is {@code J} or {@code D}, which are the operands of {@code ldc2_w}. The
 * operand of {@code ldc2_w} must address a {@code CONSTANT_Long}, a
 * {@code CONSTANT_Double} or such a {@code CONSTANT_Dynamic} (section 4.9.1). An
 * operand that leads nowhere in the pool is skipped: the validity of the indexes is
 * rule S-06.
 *
 * @author Eugene Savin
 */
public class LoadableConstantRule implements ValidationRule {

    @Override
    public String id() {
        return "V-10";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
        int operand;
        boolean category2;
        if (operation instanceof LdcOperation ldc) {
            operand = ldc.getIndex() & 0xFF;
            category2 = false;
        } else if (operation instanceof LdcWOperation ldcW) {
            operand = ldcW.getIndex() & 0xFFFF;
            category2 = false;
        } else if (operation instanceof Ldc2WOperation ldc2W) {
            operand = ldc2W.getIndex() & 0xFFFF;
            category2 = true;
        } else {
            return;
        }
        ConstantPoolItem entry = context.poolEntry(operand);
        if (entry == null) {
            return;     // the validity of the index is rule S-06
        }
        if (category2) {
            checkLdc2w(entry, operand, location, context);
        } else {
            checkLdc(operation, entry, operand, location, context);
        }
    }

    /** The operand of ldc or ldc_w: loadable in the version of the file, and no constant of ldc2_w. */
    private void checkLdc(Operation operation, ConstantPoolItem entry, int operand, String location, ValidationContext context) {
        String mnemonic = operation.getMnemonic();
        if (entry instanceof LongInfo || entry instanceof DoubleInfo
                || entry instanceof DynamicInfo dynamic && isCategory2(context, dynamic)) {
            context.report(this, mnemonic + " refers to " + ConstantKinds.of(entry) + " at constant_pool #" + operand
                    + ": a CONSTANT_Long, a CONSTANT_Double and a CONSTANT_Dynamic with the descriptor J or D are the"
                    + " operands of ldc2_w, not of ldc and ldc_w (the JVM specification, section 4.9.1)", location);
            return;
        }
        ClassFileVersion loadable = loadableSince(entry);
        if (loadable == null) {
            context.report(this, mnemonic + " refers to " + ConstantKinds.of(entry) + " at constant_pool #" + operand
                    + ": the constant pool entry referenced by the operand of ldc and ldc_w must be loadable"
                    + " (the JVM specification, section 4.9.1, table 4.4-C)", location);
        } else if (context.version().compareTo(loadable) < 0) {
            context.report(this, mnemonic + " refers to " + ConstantKinds.of(entry) + " at constant_pool #" + operand
                    + ", which is loadable from class file version " + loadable + " on, but the file is "
                    + context.version() + " (the JVM specification, table 4.4-C)", location);
        }
    }

    /** The operand of ldc2_w: a CONSTANT_Long, a CONSTANT_Double or a CONSTANT_Dynamic with the descriptor J or D. */
    private void checkLdc2w(ConstantPoolItem entry, int operand, String location, ValidationContext context) {
        if (entry instanceof LongInfo || entry instanceof DoubleInfo) {
            return;
        }
        if (entry instanceof DynamicInfo dynamic && context.defines(DynamicInfo.class) && isCategory2(context, dynamic)) {
            return;     // loadable from 55.0 on, and the version of the tag itself is rule V-03
        }
        context.report(this, "ldc2_w refers to " + ConstantKinds.of(entry) + " at constant_pool #" + operand
                + ": the constant pool entry referenced by the operand of ldc2_w must be a CONSTANT_Long, a"
                + " CONSTANT_Double or a CONSTANT_Dynamic with the descriptor J or D (the JVM specification,"
                + " section 4.9.1)", location);
    }

    /** The first version of the class file format in which the kind of the entry was deemed loadable, or null. */
    private static ClassFileVersion loadableSince(ConstantPoolItem entry) {
        if (entry instanceof IntegerInfo || entry instanceof FloatInfo || entry instanceof StringInfo) {
            return ClassFileVersion.JAVA_1_4;   // 45.3: loadable in every version the project reads
        }
        if (entry instanceof ClassInfo) {
            return ClassFileVersion.JAVA_5;
        }
        if (entry instanceof MethodHandleInfo || entry instanceof MethodTypeInfo) {
            return ClassFileVersion.JAVA_7;
        }
        if (entry instanceof DynamicInfo) {
            return ClassFileVersion.JAVA_11;
        }
        return null;
    }

    /** Whether a CONSTANT_Dynamic_info references a CONSTANT_NameAndType_info with the descriptor J or D. */
    private static boolean isCategory2(ValidationContext context, DynamicInfo dynamic) {
        ConstantPoolItem nameAndType = context.poolEntry(dynamic.getNameAndTypeIndex());
        if (!(nameAndType instanceof NameAndTypeInfo info)) {
            return false;   // the index leads nowhere: rule S-06 reports it
        }
        String descriptor = context.utf8(info.getDescriptorIndex());
        return "J".equals(descriptor) || "D".equals(descriptor);
    }
}
