package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-06 (error): if the class file version number is 51.0 or above, then instances
 * of instructions using the {@code jsr}, {@code jsr_w} or {@code ret} opcodes must not
 * appear in a {@code code[]} array (the JVM specification, section 4.9.1): the old
 * subroutine mechanism is gone with the type-checking verifier. Below 51.0 the three
 * instructions are legal.
 *
 * @author Eugene Savin
 */
public class SubroutineInstructionRule implements ValidationRule {

    /** The opcodes of the instructions of the old subroutine mechanism. */
    private static final int JSR = 0xa8;
    private static final int RET = 0xa9;
    private static final int JSR_W = 0xc9;

    @Override
    public String id() {
        return "V-06";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
        int opcode = operation.getOpcode() & 0xFF;
        if (opcode != JSR && opcode != RET && opcode != JSR_W) {
            return;
        }
        ClassFileVersion version = context.version();
        if (version.compareTo(ClassFileVersion.JAVA_7) < 0) {
            return;     // below 51.0 the instructions of the subroutine mechanism are legal
        }
        context.report(this, operation.getMnemonic() + " (opcode " + opcode + ") in a class file of version " + version
                + ": if the class file version number is 51.0 or above, instances of instructions using the jsr, jsr_w"
                + " or ret opcodes must not appear in the code array (the JVM specification, section 4.9.1)", location);
    }
}
