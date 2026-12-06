package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-15 (error): if a class file has a version number that is 51.0 or above, and
 * has an {@code InnerClasses} attribute, then for all entries in the {@code classes}
 * array of the attribute the value of the {@code outer_class_info_index} item must be
 * zero if the value of the {@code inner_name_index} item is zero — the entry of an
 * anonymous class names no outer class (the JVM specification, section 4.7.6). Below
 * 51.0 the combination is not constrained.
 *
 * @author Eugene Savin
 */
public class InnerClassesOuterClassRule implements ValidationRule {

    @Override
    public String id() {
        return "V-15";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkInnerClass(InnerClassesAttribute innerClasses, int index, InnerClass innerClass, String location,
                                ValidationContext context) {
        if (context.version().compareTo(ClassFileVersion.JAVA_7) < 0) {
            return;     // the clause of section 4.7.6 is for a class file of 51.0 or above
        }
        if (innerClass.getInnerNameIndex() == 0 && innerClass.getOuterClassInfoIndex() != 0) {
            context.report(this, "an InnerClasses entry with inner_name_index 0, the entry of an anonymous class, whose"
                    + " outer_class_info_index is " + (innerClass.getOuterClassInfoIndex() & 0xFFFF) + " in a class file of"
                    + " version " + context.version() + ": from 51.0 on the value of the outer_class_info_index item must"
                    + " be zero if the value of the inner_name_index item is zero (the JVM specification, section 4.7.6)",
                    location);
        }
    }
}
