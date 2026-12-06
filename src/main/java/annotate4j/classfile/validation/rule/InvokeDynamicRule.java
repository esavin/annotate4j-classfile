package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.InvokeDynamicInfo;
import annotate4j.classfile.structure.operation.InvokeDynamicOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-05 (error): the unsigned index of an {@code invokedynamic} instruction must
 * address a {@code CONSTANT_InvokeDynamic_info} structure of the constant pool — an
 * entry of any other kind is an error in every version. And the tag
 * {@code CONSTANT_InvokeDynamic} is first defined in version 51.0 of the class file
 * format, so the instruction is an error in a file below 51.0 (the JVM specification,
 * sections 4.4 and 6.5 {@code invokedynamic}). An operand that leads nowhere in the
 * pool is skipped: the validity of the indexes is rule S-06.
 *
 * @author Eugene Savin
 */
public class InvokeDynamicRule implements ValidationRule {

    @Override
    public String id() {
        return "V-05";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
        if (!(operation instanceof InvokeDynamicOperation invokedynamic)) {
            return;
        }
        ClassFileVersion version = context.version();
        if (version.compareTo(ClassFileVersion.JAVA_7) < 0) {
            context.report(this, "invokedynamic in a class file of version " + version + ": the instruction and the"
                    + " CONSTANT_InvokeDynamic_info it refers to are first defined in version 51.0 of the class file"
                    + " format (the JVM specification, sections 4.4 and 6.5)", location);
        }
        ConstantPoolItem entry = context.poolEntry(invokedynamic.getIndex());
        if (entry != null && !(entry instanceof InvokeDynamicInfo)) {
            context.report(this, "invokedynamic refers to " + ConstantKinds.of(entry) + " at constant_pool #"
                    + (invokedynamic.getIndex() & 0xFFFF) + ", but the entry must be a CONSTANT_InvokeDynamic_info"
                    + " (the JVM specification, sections 4.4 and 6.5)", location);
        }
    }
}
