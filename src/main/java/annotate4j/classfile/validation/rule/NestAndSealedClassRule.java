package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.validation.AttributeSite;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

import java.util.List;

/**
 * Rule S-04 (error, structural): the attributes table of a {@code ClassFile} structure
 * must not contain both a {@code NestMembers} attribute and a {@code NestHost}
 * attribute — a nest host is implicitly a member of the nest it hosts (the JVM
 * specification, section 4.7.29) — and must contain no {@code PermittedSubclasses}
 * attribute if the {@code access_flags} of the class have the {@code ACC_FINAL} flag
 * set: a sealed class has a list of authorized subclasses, a final class has no
 * subclasses (section 4.7.31). The rule does not depend on the version of the file.
 *
 * @author Eugene Savin
 */
public class NestAndSealedClassRule implements ValidationRule {

    private static final int ACC_FINAL = 0x0010;

    @Override
    public String id() {
        return "S-04";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkAttributes(AttributeSite site, List<Attribute> attributes, String location, ValidationContext context) {
        if (site != AttributeSite.CLASS_FILE) {
            return;
        }
        Attribute nestHost = null;
        Attribute nestMembers = null;
        Attribute permittedSubclasses = null;
        for (Attribute attribute : attributes) {
            if (attribute == null) {
                continue;
            }
            switch (context.attributeName(attribute)) {
                case "NestHost" -> nestHost = attribute;
                case "NestMembers" -> nestMembers = attribute;
                case "PermittedSubclasses" -> permittedSubclasses = attribute;
                default -> { }
            }
        }
        if (nestHost != null && nestMembers != null) {
            context.report(this, "the attributes table of the class file contains both a NestHost and a NestMembers"
                    + " attribute: it must not contain both, as a nest host is implicitly a member of the nest it hosts"
                    + " (the JVM specification, section 4.7.29)", context.attributeLocation(location, nestMembers));
        }
        if (permittedSubclasses != null && (context.classFlags() & ACC_FINAL) != 0) {
            context.report(this, "a PermittedSubclasses attribute in the attributes table of a class file whose"
                    + " access_flags have the ACC_FINAL flag (0x0010) set: a class file may have the attribute or the"
                    + " flag, but not both (the JVM specification, section 4.7.31)",
                    context.attributeLocation(location, permittedSubclasses));
        }
    }
}
