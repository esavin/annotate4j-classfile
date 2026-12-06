package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-13 (error): unless the current module is {@code java.base}, exactly one entry of
 * the {@code requires} table of the {@code Module} attribute must name {@code java.base}
 * without the {@code ACC_STATIC_PHASE} flag — in a class file of version 54.0 or above
 * (the JVM specification, section 4.7.25): the dependence on {@code java.base} is
 * mandatory at run time too, not only at compile time. Below 54.0 the flag was allowed.
 * An entry whose {@code requires_index} leads to no module is skipped: the validity of
 * the indexes is a rule of its own.
 *
 * @author Eugene Savin
 */
public class JavaBaseRequiresRule implements ValidationRule {

    /** The flag of a {@code requires} entry that makes the dependence mandatory in the static phase only. */
    private static final int ACC_STATIC_PHASE = 0x0040;

    @Override
    public String id() {
        return "V-13";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkRequires(ModuleAttribute module, int index, Requires requires, String location, ValidationContext context) {
        if (context.version().compareTo(ClassFileVersion.JAVA_10) < 0) {
            return;     // the rule of the specification is for 54.0 or above
        }
        String current = context.moduleName(module.getModuleNameIndex());
        if ("java.base".equals(current)) {
            return;     // "Unless the current module is java.base": its requires table is empty; an unknown module name is no exemption
        }
        if (!"java.base".equals(context.moduleName(requires.getRequiresIndex())) || (requires.getRequiresFlags() & ACC_STATIC_PHASE) == 0) {
            return;
        }
        context.report(this, "requires java.base with the ACC_STATIC_PHASE flag (0x0040) set in a class file of version "
                + context.version() + ": from 54.0 on the dependence on java.base must not have the flag, as it is mandatory"
                + " at run time too (the JVM specification, section 4.7.25)", location);
    }
}
