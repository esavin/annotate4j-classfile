package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

import java.util.List;

/**
 * Rule S-03 (error, structural): if the method is either {@code native} or
 * {@code abstract}, and is not a class or interface initialization method, then its
 * {@code method_info} structure must not have a {@code Code} attribute in its
 * attributes table; otherwise, its {@code method_info} structure must have exactly one
 * {@code Code} attribute (the JVM specification, section 4.7.3). The rule does not
 * depend on the version of the file.
 *
 * @author Eugene Savin
 */
public class CodeAttributeRule implements ValidationRule {

    private static final int ACC_NATIVE = 0x0100;
    private static final int ACC_ABSTRACT = 0x0400;

    @Override
    public String id() {
        return "S-03";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        int codeAttributes = 0;
        List<Attribute> attributes = method.getAttributeList();
        for (int i = 0; attributes != null && i < attributes.size(); i++) {
            if (attributes.get(i) != null && "Code".equals(context.attributeName(attributes.get(i)))) {
                codeAttributes++;
            }
        }
        int flags = context.methodFlags(method);
        boolean withoutImplementation = (flags & (ACC_NATIVE | ACC_ABSTRACT)) != 0
                && !"<clinit>".equals(context.methodName(method));
        if (withoutImplementation && codeAttributes != 0) {
            context.report(this, "a method with the " + ((flags & ACC_ABSTRACT) != 0 ? "ACC_ABSTRACT" : "ACC_NATIVE")
                    + " flag that is not a class or interface initialization method must not have a Code attribute in"
                    + " its attributes table (the JVM specification, section 4.7.3)", location);
        } else if (!withoutImplementation && codeAttributes != 1) {
            context.report(this, "a method that is neither native nor abstract must have exactly one Code attribute"
                    + " in its attributes table, and it has " + codeAttributes
                    + " (the JVM specification, section 4.7.3)", location);
        }
    }
}
