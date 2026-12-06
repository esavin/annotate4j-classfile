package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

import java.util.List;

/**
 * Rule S-05 (error, structural): only instances of the instructions documented in
 * section 6.5 of the JVM specification may appear in a {@code code[]} array; instances
 * of instructions using the reserved opcodes — {@code breakpoint} (202),
 * {@code impdep1} (254) and {@code impdep2} (255) of section 6.2 — or any opcodes not
 * documented in the specification must not appear there (section 4.9.1). An undefined
 * opcode makes the {@code code[]} array undecodable for the model, so such an array —
 * {@code CodeAttribute.getOperationList()} is {@code null} while the attribute has its
 * {@code code[]} bytes — is reported at the address of its method. The rule does not
 * depend on the version of the file; the opcodes of the old subroutine mechanism are
 * rule V-06.
 *
 * @author Eugene Savin
 */
public class ReservedOpcodeRule implements ValidationRule {

    /** The opcodes section 6.2 of the specification reserves, with the names of their instructions. */
    private static final int BREAKPOINT = 202;
    private static final int IMPDEP1 = 254;
    private static final int IMPDEP2 = 255;

    /** The last opcode section 6.5 documents: jsr_w, 201. */
    private static final int LAST_DEFINED = 201;

    @Override
    public String id() {
        return "S-05";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        List<Attribute> attributes = method.getAttributeList();
        for (int i = 0; attributes != null && i < attributes.size(); i++) {
            if (attributes.get(i) instanceof CodeAttribute code && code.getCode() != null && code.getOperationList() == null) {
                context.report(this, "the code[] array of the method, " + code.getCode().length + " bytes, could not be"
                        + " decoded into instructions: only instances of the instructions documented in section 6.5 of"
                        + " the JVM specification may appear in the code array (section 4.9.1)", location);
            }
        }
    }

    @Override
    public void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
        int opcode = operation.getOpcode() & 0xFF;
        if (opcode == BREAKPOINT || opcode == IMPDEP1 || opcode == IMPDEP2) {
            context.report(this, operation.getMnemonic() + " (opcode " + opcode + ") is a reserved opcode: instances of"
                    + " instructions using the reserved opcodes must not appear in the code array (the JVM"
                    + " specification, sections 4.9.1 and 6.2)", location);
        } else if (opcode > LAST_DEFINED) {
            context.report(this, "opcode " + opcode + " is not documented in section 6.5 of the JVM specification:"
                    + " only instances of the instructions documented there may appear in the code array"
                    + " (section 4.9.1)", location);
        }
    }
}
