package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.Method;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-09 (warning): the value {@code 0x0800} of the {@code access_flags} of a method
 * is the {@code ACC_STRICT} flag only in a class file whose major version is 46 through 60
 * (the JVM specification, section 4.6). Below 46 and above 60 the value is unassigned:
 * nothing rejects the file, a virtual machine ignores the bit, but the {@code strictfp} it
 * stands for is not in effect — a warning.
 *
 * @author Eugene Savin
 */
public class AccStrictFlagRule implements ValidationRule {

    /** The value of the {@code access_flags} of a method that is ACC_STRICT in major versions 46 through 60. */
    private static final int ACC_STRICT = 0x0800;

    @Override
    public String id() {
        return "V-09";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.WARNING;
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        if ((context.methodFlags(method) & ACC_STRICT) == 0) {
            return;
        }
        ClassFileVersion version = context.version();
        if (version.major() >= 46 && version.major() <= 60) {
            return;
        }
        String where = version.major() < 46 ? "below 46" : "above 60";
        context.report(this, "access_flags has 0x0800 set, but that value is the ACC_STRICT flag only in class files whose major"
                + " version is 46 through 60: in a class file of version " + version + ", " + where + ", it is unassigned and"
                + " a virtual machine ignores it (the JVM specification, section 4.6)", location);
    }
}
