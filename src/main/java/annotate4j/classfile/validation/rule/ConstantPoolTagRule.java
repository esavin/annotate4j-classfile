package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;

import java.util.Map;

/**
 * Rule V-03 (error): in a class file of version {@code v}, every entry of the constant
 * pool must have a tag that was first defined in {@code v} or earlier of the class file
 * format (the JVM specification, section 4.4, table 4.4-B): the tags 15, 16 and 18 since
 * 51.0, the tags 19 and 20 since 53.0, the tag 17 since 55.0, the rest since 45.3. The
 * version of a kind is the {@code @Since} of the class the tag is read into; the
 * comparison with the version of the file is {@link ClassFileVersion#defines}, which also
 * knows that a preview class file uses the constants of the next two releases.
 *
 * @author Eugene Savin
 */
public class ConstantPoolTagRule implements ValidationRule {

    /** The names of the seventeen kinds of constant by tag, as table 4.4-A spells them. */
    private static final Map<Integer, String> CONSTANT_KINDS = Map.ofEntries(
            Map.entry(1, "CONSTANT_Utf8"),
            Map.entry(3, "CONSTANT_Integer"),
            Map.entry(4, "CONSTANT_Float"),
            Map.entry(5, "CONSTANT_Long"),
            Map.entry(6, "CONSTANT_Double"),
            Map.entry(7, "CONSTANT_Class"),
            Map.entry(8, "CONSTANT_String"),
            Map.entry(9, "CONSTANT_Fieldref"),
            Map.entry(10, "CONSTANT_Methodref"),
            Map.entry(11, "CONSTANT_InterfaceMethodref"),
            Map.entry(12, "CONSTANT_NameAndType"),
            Map.entry(15, "CONSTANT_MethodHandle"),
            Map.entry(16, "CONSTANT_MethodType"),
            Map.entry(17, "CONSTANT_Dynamic"),
            Map.entry(18, "CONSTANT_InvokeDynamic"),
            Map.entry(19, "CONSTANT_Module"),
            Map.entry(20, "CONSTANT_Package"));

    @Override
    public String id() {
        return "V-03";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkConstantPoolEntry(int index, ConstantPoolItem entry, String location, ValidationContext context) {
        if (context.defines(entry.getClass())) {
            return;
        }
        int tag = entry.getTag() & 0xFF;
        String kind = CONSTANT_KINDS.get(tag);
        context.report(this, (kind == null ? "A constant of tag " + tag : kind + "_info (tag " + tag + ")")
                + " is first defined in class file version " + ClassFileVersion.introducedIn(entry.getClass())
                + ", but the file is " + context.version() + " (the JVM specification, section 4.4, table 4.4-B)", location);
    }
}
