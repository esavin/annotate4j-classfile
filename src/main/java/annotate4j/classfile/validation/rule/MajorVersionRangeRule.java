package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-01 (warning): the major version of the file is one the project supports. A
 * virtual machine of Java SE 25 supports the class file format from 45.0 to 69.0 (the
 * JVM specification, section 4.1); the model is built for 48.0 through 69.0 (decision D4
 * of the plan). A file below 48.0 is read without guarantee — those versions are not
 * covered by the tests of the project; a file above 69.0 is newer than the specification
 * the model is built from. Neither is an error: the model reads the file all the same,
 * which is why the rule is a warning and addresses the class file as a whole.
 *
 * @author Eugene Savin
 */
public class MajorVersionRangeRule implements ValidationRule {

    @Override
    public String id() {
        return "V-01";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.WARNING;
    }

    @Override
    public void checkClassFile(ClassFile classFile, String location, ValidationContext context) {
        ClassFileVersion version = context.version();
        if (version.isSupported()) {
            return;
        }
        if (version.major() < ClassFileVersion.JAVA_1_4.major()) {
            context.report(this, "major_version " + version.major() + ": a class file of version " + version
                    + " is below the 48.0 the model is built for; it is read without guarantee, as versions below 48.0"
                    + " are not covered by the project's tests (the JVM specification, section 4.1)", location);
        } else {
            context.report(this, "major_version " + version.major() + ": a class file of version " + version
                    + " is newer than the specification the model is built from (Java SE 25, class file version 69.0;"
                    + " the JVM specification, section 4.1)", location);
        }
    }
}
