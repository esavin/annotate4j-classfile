package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.validation.AttributeSite;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-04 (error): in a class file of version {@code v}, an attribute with a
 * predefined name must have been defined in {@code v} or earlier of the class file format
 * (the JVM specification, section 4.7, table 4.7-B): nine attributes exist since 45.3, the
 * other twenty-one since 49.0 through 61.0. The version of an attribute is the
 * {@code @Since} of the class its name is read into; the comparison with the version of
 * the file is {@link ClassFileVersion#defines}, which also knows that a preview class file
 * uses the attributes of the next two releases. An attribute the specification does not define
 * is read into {@code UnknownAttribute}, which carries no {@code @Since}: it is defined in
 * every version and never reported.
 *
 * @author Eugene Savin
 */
public class PredefinedAttributeRule implements ValidationRule {

    @Override
    public String id() {
        return "V-04";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkAttribute(AttributeSite site, int index, Attribute attribute, String location, ValidationContext context) {
        if (context.defines(attribute.getClass())) {
            return;
        }
        context.report(this, "attribute «" + context.attributeName(attribute) + "» is first defined in class file version "
                + ClassFileVersion.introducedIn(attribute.getClass()) + ", but the file is " + context.version()
                + " (the JVM specification, section 4.7, table 4.7-B)", location);
    }
}
