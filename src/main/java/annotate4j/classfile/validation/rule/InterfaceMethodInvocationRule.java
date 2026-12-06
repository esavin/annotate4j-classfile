package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.InterfaceMethodRefInfo;
import annotate4j.classfile.structure.operation.InvokespecialOperation;
import annotate4j.classfile.structure.operation.InvokestaticOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-12 (error): the indexbyte operands of an {@code invokespecial} or
 * {@code invokestatic} instruction must address a {@code CONSTANT_Methodref_info} in a
 * class file whose version number is less than 52.0; if the version number is 52.0 or
 * above, the entry may also be a {@code CONSTANT_InterfaceMethodref_info} (the JVM
 * specification, section 4.9.1). An operand that leads nowhere in the pool is skipped:
 * the validity of the indexes is rule S-06.
 *
 * @author Eugene Savin
 */
public class InterfaceMethodInvocationRule implements ValidationRule {

    @Override
    public String id() {
        return "V-12";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
        int operand;
        if (operation instanceof InvokespecialOperation invokespecial) {
            operand = invokespecial.getIndex() & 0xFFFF;
        } else if (operation instanceof InvokestaticOperation invokestatic) {
            operand = invokestatic.getIndex() & 0xFFFF;
        } else {
            return;
        }
        if (context.version().compareTo(ClassFileVersion.JAVA_8) >= 0) {
            return;     // from 52.0 on the entry may be a CONSTANT_InterfaceMethodref_info
        }
        ConstantPoolItem entry = context.poolEntry(operand);
        if (entry == null || !(entry instanceof InterfaceMethodRefInfo)) {
            return;     // an entry that leads nowhere is rule S-06; another kind is not the clause of this rule
        }
        context.report(this, operation.getMnemonic() + " refers to a CONSTANT_InterfaceMethodref_info at constant_pool #"
                + operand + " in a class file of version " + context.version() + ": if the class file version number is"
                + " less than 52.0, the constant pool entry referenced by the indexbyte operands of invokespecial and"
                + " invokestatic must be of kind CONSTANT_Methodref (the JVM specification, section 4.9.1)", location);
    }
}
