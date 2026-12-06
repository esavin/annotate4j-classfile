package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-02 (error): for a class file whose {@code major_version} is 56 or above, the
 * {@code minor_version} must be 0 or 65535 — 65535 marks a preview class file (the JVM
 * specification, section 4.1). Below 56 the minor version may be any value, so nothing is
 * reported there.
 *
 * @author Eugene Savin
 */
public class MinorVersionRule implements ValidationRule {

    @Override
    public String id() {
        return "V-02";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkClassFile(ClassFile classFile, String location, ValidationContext context) {
        ClassFileVersion version = context.version();
        if (version.major() >= ClassFileVersion.JAVA_12.major() && version.minor() != 0 && !version.isPreview()) {
            context.report(this, "major_version " + version.major() + ", minor_version " + version.minor()
                    + ": for a class file whose major_version is 56 or above, the minor_version must be 0 or 65535"
                    + " (the JVM specification, section 4.1)", location);
        }
    }
}
