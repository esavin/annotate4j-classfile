package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.validation.AttributeSite;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

import java.util.Map;

/**
 * Rule S-02 (error, structural): the {@code attribute_length} of a predefined attribute
 * must have the value the JVM specification gives it. The fixed-length attributes have
 * a fixed value — {@code ConstantValue}, {@code Signature}, {@code SourceFile},
 * {@code ModuleMainClass} and {@code NestHost} two, {@code EnclosingMethod} four,
 * {@code Synthetic} and {@code Deprecated} zero — and a variable-length attribute is at
 * least as long as the fixed part of its structure, its counters and, for {@code Code},
 * its {@code code[]} array and exception table. Section 4.8 of the specification exempts
 * {@code StackMapTable} and the annotations attributes from the proper-length check,
 * and an attribute the specification does not define is free (section 4.7.1). The
 * loader of the project refuses a file whose {@code attribute_length} disagrees with
 * the structure it reads, so the rule guards a model that was built or changed by other
 * means. The rule does not depend on the version of the file.
 *
 * @author Eugene Savin
 */
public class AttributeLengthRule implements ValidationRule {

    /** The length constraint of a predefined attribute: the exact value, or the minimum of a variable-length one. */
    private record Length(Integer exact, long minimum, String section) {

        static Length exact(int exact, String section) {
            return new Length(exact, exact, section);
        }

        static Length atLeast(long minimum, String section) {
            return new Length(null, minimum, section);
        }
    }

    /** The constraint of every predefined attribute whose length the specification constrains. */
    private static final Map<String, Length> LENGTHS = Map.ofEntries(
            Map.entry("ConstantValue", Length.exact(2, "4.7.2")),
            Map.entry("Code", Length.atLeast(12, "4.7.3")),
            Map.entry("Exceptions", Length.atLeast(2, "4.7.5")),
            Map.entry("InnerClasses", Length.atLeast(2, "4.7.6")),
            Map.entry("EnclosingMethod", Length.exact(4, "4.7.7")),
            Map.entry("Synthetic", Length.exact(0, "4.7.8")),
            Map.entry("Signature", Length.exact(2, "4.7.9")),
            Map.entry("SourceFile", Length.exact(2, "4.7.10")),
            Map.entry("LineNumberTable", Length.atLeast(2, "4.7.12")),
            Map.entry("LocalVariableTable", Length.atLeast(2, "4.7.13")),
            Map.entry("LocalVariableTypeTable", Length.atLeast(2, "4.7.14")),
            Map.entry("Deprecated", Length.exact(0, "4.7.15")),
            Map.entry("BootstrapMethods", Length.atLeast(2, "4.7.23")),
            Map.entry("MethodParameters", Length.atLeast(1, "4.7.24")),
            Map.entry("Module", Length.atLeast(16, "4.7.25")),
            Map.entry("ModulePackages", Length.atLeast(2, "4.7.26")),
            Map.entry("ModuleMainClass", Length.exact(2, "4.7.27")),
            Map.entry("NestHost", Length.exact(2, "4.7.28")),
            Map.entry("NestMembers", Length.atLeast(2, "4.7.29")),
            Map.entry("Record", Length.atLeast(2, "4.7.30")),
            Map.entry("PermittedSubclasses", Length.atLeast(2, "4.7.31")));

    @Override
    public String id() {
        return "S-02";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkAttribute(AttributeSite site, int index, Attribute attribute, String location, ValidationContext context) {
        Length length = LENGTHS.get(context.attributeName(attribute));
        if (length == null) {
            return;     // the attributes of section 4.8 with no proper length, and the names it does not define
        }
        long declared = Integer.toUnsignedLong(attribute.getAttributeLength());
        long minimum = length.minimum();
        if (attribute instanceof CodeAttribute code) {
            // the fixed part of the structure, the code[] array and the exception table
            minimum = 12L + Integer.toUnsignedLong(code.getCodeLength()) + 8L * (code.getExceptionTableLength() & 0xFFFF);
        }
        if (length.exact() != null && declared != length.exact()) {
            context.report(this, "attribute «" + context.attributeName(attribute) + "» has attribute_length " + declared
                    + ": the value of the attribute_length item must be " + inWords(length.exact())
                    + " (the JVM specification, section " + length.section() + ")", location);
        } else if (declared < minimum) {
            context.report(this, "attribute «" + context.attributeName(attribute) + "» has attribute_length " + declared
                    + ", but its content takes at least " + minimum + " bytes (the JVM specification, section "
                    + length.section() + ")", location);
        }
    }

    /** The fixed lengths as the specification words them: "two", "four", "zero". */
    private static String inWords(int exact) {
        return switch (exact) {
            case 0 -> "zero";
            case 2 -> "two";
            case 4 -> "four";
            default -> String.valueOf(exact);
        };
    }
}
