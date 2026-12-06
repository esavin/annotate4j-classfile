package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.MethodParametersAttribute;
import annotate4j.classfile.structure.attribute.Parameter;
import annotate4j.classfile.structure.attribute.module.Exports;
import annotate4j.classfile.structure.attribute.module.Opens;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.validation.AttributeSite;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

/**
 * Rule V-16 (warning): an access flag that is not assigned in the version of the file.
 * The JVM specification defines no table of the versions the flags were assigned in;
 * the dates here are the releases that introduced the constructs the flags belong to:
 * {@code ACC_SYNTHETIC}, {@code ACC_ANNOTATION}, {@code ACC_ENUM}, {@code ACC_BRIDGE}
 * and {@code ACC_VARARGS} came with Java 5 (class file 49.0), {@code ACC_MANDATED} of a
 * method parameter with the {@code MethodParameters} attribute of Java 8 (52.0), and
 * {@code ACC_MODULE} and the {@code ACC_SYNTHETIC} and {@code ACC_MANDATED} flags of
 * the {@code Module} attribute with Java 9 (53.0). In an earlier version the bit is
 * reserved: nothing rejects the file and a virtual machine ignores it, but what the
 * flag stands for is not in effect — a warning. The value {@code 0x0800} of a method is
 * rule V-09. There is no {@code ACC_RECORD} row: table 4.1-B of the specification knows
 * no such flag — a record class is marked by the {@code Record} attribute, and
 * {@code 0x10000} does not fit the {@code u2} of {@code access_flags}.
 *
 * @author Eugene Savin
 */
public class UnassignedAccessFlagRule implements ValidationRule {

    /** An access flag with the version of the class file format that first assigned it. */
    private record Flag(int value, String name, ClassFileVersion since) {
    }

    private static final ClassFileVersion JAVA_5 = ClassFileVersion.JAVA_5;
    private static final ClassFileVersion JAVA_8 = ClassFileVersion.JAVA_8;
    private static final ClassFileVersion JAVA_9 = ClassFileVersion.JAVA_9;

    /** The flags of the class file that were assigned after 45.3 (the JVM specification, table 4.1-B). */
    private static final Flag[] CLASS_FLAGS = {
            new Flag(0x1000, "ACC_SYNTHETIC", JAVA_5), new Flag(0x2000, "ACC_ANNOTATION", JAVA_5),
            new Flag(0x4000, "ACC_ENUM", JAVA_5), new Flag(0x8000, "ACC_MODULE", JAVA_9)};

    /** The flags of a field that were assigned after 45.3 (table 4.5-A). */
    private static final Flag[] FIELD_FLAGS = {
            new Flag(0x1000, "ACC_SYNTHETIC", JAVA_5), new Flag(0x4000, "ACC_ENUM", JAVA_5)};

    /** The flags of a method that were assigned after 45.3 (table 4.6-A); 0x0800 is rule V-09. */
    private static final Flag[] METHOD_FLAGS = {
            new Flag(0x0040, "ACC_BRIDGE", JAVA_5), new Flag(0x0080, "ACC_VARARGS", JAVA_5),
            new Flag(0x1000, "ACC_SYNTHETIC", JAVA_5)};

    /** The flags of the parameters of a MethodParameters attribute (section 4.7.24). */
    private static final Flag[] PARAMETER_FLAGS = {new Flag(0x8000, "ACC_MANDATED", JAVA_8)};

    /** The flags of a requires, exports or opens entry of a Module attribute (sections 4.7.25 through 4.7.27). */
    private static final Flag[] MODULE_DIRECTIVE_FLAGS = {
            new Flag(0x1000, "ACC_SYNTHETIC", JAVA_9), new Flag(0x8000, "ACC_MANDATED", JAVA_9)};

    /** The nested class access flags of an InnerClasses entry (table 4.7.6-A). */
    private static final Flag[] INNER_CLASS_FLAGS = {
            new Flag(0x1000, "ACC_SYNTHETIC", JAVA_5), new Flag(0x2000, "ACC_ANNOTATION", JAVA_5),
            new Flag(0x4000, "ACC_ENUM", JAVA_5)};

    @Override
    public String id() {
        return "V-16";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.WARNING;
    }

    @Override
    public void checkClassFile(ClassFile classFile, String location, ValidationContext context) {
        checkFlags("access_flags", context.classFlags(), CLASS_FLAGS, "section 4.1", location, context);
    }

    @Override
    public void checkField(int index, Field field, String location, ValidationContext context) {
        checkFlags("access_flags", context.fieldFlags(field), FIELD_FLAGS, "section 4.5", location, context);
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        checkFlags("access_flags", context.methodFlags(method), METHOD_FLAGS, "section 4.6", location, context);
    }

    @Override
    public void checkAttribute(AttributeSite site, int index, Attribute attribute, String location, ValidationContext context) {
        if (!(attribute instanceof MethodParametersAttribute methodParameters) || methodParameters.getParameters() == null) {
            return;
        }
        for (int i = 0; i < methodParameters.getParameters().size(); i++) {
            Parameter parameter = methodParameters.getParameters().get(i);
            if (parameter != null) {
                checkFlags("access_flags of parameters[" + i + "]", parameter.getAccessFlags() & 0xFFFF, PARAMETER_FLAGS,
                        "section 4.7.24", location, context);
            }
        }
    }

    @Override
    public void checkRequires(annotate4j.classfile.structure.attribute.ModuleAttribute module, int index, Requires requires,
                              String location, ValidationContext context) {
        checkFlags("requires_flags", requires.getRequiresFlags() & 0xFFFF, MODULE_DIRECTIVE_FLAGS, "section 4.7.25", location, context);
    }

    @Override
    public void checkExports(annotate4j.classfile.structure.attribute.ModuleAttribute module, int index, Exports exports,
                             String location, ValidationContext context) {
        checkFlags("exports_flags", exports.getExportsFlags() & 0xFFFF, MODULE_DIRECTIVE_FLAGS, "section 4.7.26", location, context);
    }

    @Override
    public void checkOpens(annotate4j.classfile.structure.attribute.ModuleAttribute module, int index, Opens opens,
                           String location, ValidationContext context) {
        checkFlags("opens_flags", opens.getOpensFlags() & 0xFFFF, MODULE_DIRECTIVE_FLAGS, "section 4.7.27", location, context);
    }

    @Override
    public void checkInnerClass(annotate4j.classfile.structure.attribute.InnerClassesAttribute innerClasses, int index,
                                InnerClass innerClass, String location, ValidationContext context) {
        checkFlags("inner_class_access_flags", innerClass.getInnerClassAccessFlags() & 0xFFFF, INNER_CLASS_FLAGS,
                "table 4.7.6-A", location, context);
    }

    /** Reports every flag of the table the value has set that the version of the file does not assign. */
    private void checkFlags(String item, int flags, Flag[] table, String section, String location, ValidationContext context) {
        for (Flag flag : table) {
            if ((flags & flag.value()) == 0 || context.version().compareTo(flag.since()) >= 0) {
                continue;
            }
            context.report(this, item + " has " + flag.name() + " (0x" + Integer.toHexString(flag.value()) + ") set, but"
                    + " that flag is first assigned in class file version " + flag.since() + ": in a class file of version "
                    + context.version() + " the bit is reserved, should be set to zero and is ignored by a virtual machine"
                    + " (the JVM specification, " + section + ")", location);
        }
    }
}
