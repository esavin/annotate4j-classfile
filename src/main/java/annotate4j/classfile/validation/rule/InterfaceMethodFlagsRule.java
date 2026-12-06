package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.Method;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

import java.util.ArrayList;
import java.util.List;

/**
 * Rule V-08 (error): the flags of a method of an interface, where the class file has the
 * {@code ACC_INTERFACE} flag set — an annotation interface included. In a class file
 * whose version number is less than 52.0, each method of an interface must have its
 * {@code ACC_PUBLIC} and {@code ACC_ABSTRACT} flags set; in a class file whose version
 * number is 52.0 or above, each method must have exactly one of its {@code ACC_PUBLIC}
 * and {@code ACC_PRIVATE} flags set. In every version, methods of interfaces may have
 * any of the flags of table 4.6-A set except {@code ACC_PROTECTED}, {@code ACC_FINAL},
 * {@code ACC_SYNCHRONIZED} and {@code ACC_NATIVE} (the JVM specification, section 4.6).
 * A class or interface initialization method is exempt: the value of its
 * {@code access_flags} is ignored except for {@code ACC_STATIC} (section 4.6, the rules
 * about legal combinations of flags; {@code ACC_STATIC} itself is rule V-07).
 *
 * @author Eugene Savin
 */
public class InterfaceMethodFlagsRule implements ValidationRule {

    private static final int ACC_PUBLIC = 0x0001;
    private static final int ACC_PRIVATE = 0x0002;
    private static final int ACC_ABSTRACT = 0x0400;
    private static final int ACC_INTERFACE = 0x0200;

    /** The flags a method of an interface must not have in any version, with the names table 4.6-A gives them. */
    private static final int[] FORBIDDEN = {0x0004, 0x0010, 0x0020, 0x0100};
    private static final String[] FORBIDDEN_NAMES = {"ACC_PROTECTED", "ACC_FINAL", "ACC_SYNCHRONIZED", "ACC_NATIVE"};

    @Override
    public String id() {
        return "V-08";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        if ((context.classFlags() & ACC_INTERFACE) == 0) {
            return;     // the rules are about the methods of an interface
        }
        if ("<clinit>".equals(context.methodName(method))) {
            return;     // a class or interface initialization method is exempt from the rules about legal combinations of flags
        }
        int flags = context.methodFlags(method);
        String forbidden = forbiddenFlags(flags);
        if (!forbidden.isEmpty()) {
            context.report(this, "a method of an interface with " + forbidden + " set: methods of interfaces may have any"
                    + " of the flags of table 4.6-A set except ACC_PROTECTED, ACC_FINAL, ACC_SYNCHRONIZED and ACC_NATIVE"
                    + " (the JVM specification, section 4.6)", location);
        }
        ClassFileVersion version = context.version();
        if (version.compareTo(ClassFileVersion.JAVA_8) < 0) {
            if ((flags & ACC_PUBLIC) == 0 || (flags & ACC_ABSTRACT) == 0) {
                context.report(this, "a method of an interface in a class file of version " + version + ": in a class"
                        + " file whose version number is less than 52.0, each method of an interface must have its"
                        + " ACC_PUBLIC and ACC_ABSTRACT flags set (the JVM specification, section 4.6)", location);
            }
        } else if (((flags & ACC_PUBLIC) != 0) == ((flags & ACC_PRIVATE) != 0)) {
            context.report(this, "a method of an interface in a class file of version " + version + ": in a class file"
                    + " whose version number is 52.0 or above, each method of an interface must have exactly one of its"
                    + " ACC_PUBLIC and ACC_PRIVATE flags set (the JVM specification, section 4.6)", location);
        }
    }

    /** The names of the forbidden flags the given flags have set, {@code "ACC_FINAL and ACC_NATIVE"}. */
    private static String forbiddenFlags(int flags) {
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < FORBIDDEN.length; i++) {
            if ((flags & FORBIDDEN[i]) != 0) {
                names.add(FORBIDDEN_NAMES[i]);
            }
        }
        return String.join(" and ", names);
    }
}
