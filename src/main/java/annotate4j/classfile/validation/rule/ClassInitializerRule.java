package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.Method;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-07 (error): a method whose name is {@code <clinit>} must have its
 * {@code ACC_STATIC} flag set in a class file whose version number is 51.0 or above
 * (the JVM specification, section 4.6), and must take no arguments in a class file of
 * version 53.0 or above. Section 2.9.2 dates the two requirements: the one for
 * {@code ACC_STATIC} was introduced in Java SE 7 (class file 51.0), the one for taking
 * no arguments in Java SE 9 (class file 53.0); the wording of section 4.6 ties both to
 * the class file version 51.0, and the rule follows the dating of section 2.9.2 and the
 * plan of the project, so an argument list is reported from 53.0 on. In a file of 50.0
 * or below a method named {@code <clinit>} that is void is the class or interface
 * initialization method regardless of its flag and its arguments.
 *
 * @author Eugene Savin
 */
public class ClassInitializerRule implements ValidationRule {

    /** The flag a class or interface initialization method must have from class file version 51.0 on. */
    private static final int ACC_STATIC = 0x0008;

    /** The name of the class or interface initialization method. */
    private static final String CLINIT = "<clinit>";

    @Override
    public String id() {
        return "V-07";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        if (!CLINIT.equals(context.methodName(method))) {
            return;
        }
        ClassFileVersion version = context.version();
        if (version.compareTo(ClassFileVersion.JAVA_7) >= 0 && (context.methodFlags(method) & ACC_STATIC) == 0) {
            context.report(this, "a method named <clinit> without the ACC_STATIC flag (0x0008) in a class file of version "
                    + version + ": in a class file whose version number is 51.0 or above, a method whose name is <clinit>"
                    + " must have its ACC_STATIC flag set (the JVM specification, sections 4.6 and 2.9.2)", location);
        }
        if (version.compareTo(ClassFileVersion.JAVA_9) >= 0 && takesArguments(context.methodDescriptor(method))) {
            context.report(this, "a method named <clinit> that takes arguments in a class file of version " + version
                    + ": from Java SE 9, class file version 53.0, a class or interface initialization method takes no"
                    + " arguments (the JVM specification, section 2.9.2)", location);
        }
    }

    /** Whether a method descriptor declares at least one argument; a descriptor that can not be read takes none. */
    private static boolean takesArguments(String descriptor) {
        return descriptor != null && descriptor.length() > 1 && descriptor.charAt(0) == '(' && descriptor.charAt(1) != ')';
    }
}
