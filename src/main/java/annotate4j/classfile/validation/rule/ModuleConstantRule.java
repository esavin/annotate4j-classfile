package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

/**
 * Rule V-14 (error): a {@code CONSTANT_Module_info} or {@code CONSTANT_Package_info}
 * structure is permitted only in the constant pool of a class file that declares a module,
 * that is, whose {@code access_flags} have the {@code ACC_MODULE} flag set (the JVM
 * specification, sections 4.4.11 and 4.4.12). In every other class file the structure is
 * illegal. The rule holds in every version of the class file format. Every offending entry
 * is reported at its index; a file with no flags at all, as a hand-built model may be, is
 * a file without {@code ACC_MODULE}.
 *
 * @author Eugene Savin
 */
public class ModuleConstantRule implements ValidationRule {

    /** The flag of a class file that declares a module. */
    private static final int ACC_MODULE = 0x8000;

    @Override
    public String id() {
        return "V-14";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkConstantPoolEntry(int index, ConstantPoolItem entry, String location, ValidationContext context) {
        if ((context.classFlags() & ACC_MODULE) != 0) {
            return;
        }
        if (entry instanceof ModuleInfo) {
            context.report(this, "CONSTANT_Module_info is permitted only in the constant pool of a class file that declares"
                    + " a module, that is, has the ACC_MODULE flag (0x8000) set in access_flags; in this file the flag is not"
                    + " set (the JVM specification, section 4.4.11)", location);
        } else if (entry instanceof PackageInfo) {
            context.report(this, "CONSTANT_Package_info is permitted only in the constant pool of a class file that declares"
                    + " a module, that is, has the ACC_MODULE flag (0x8000) set in access_flags; in this file the flag is not"
                    + " set (the JVM specification, section 4.4.12)", location);
        }
    }
}
