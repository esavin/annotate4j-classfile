package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.validation.AttributeSite;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static annotate4j.classfile.validation.AttributeSite.CLASS_FILE;
import static annotate4j.classfile.validation.AttributeSite.CODE;
import static annotate4j.classfile.validation.AttributeSite.FIELD;
import static annotate4j.classfile.validation.AttributeSite.METHOD;
import static annotate4j.classfile.validation.AttributeSite.RECORD_COMPONENT;

/**
 * Rule S-01 (error, structural): an attribute must stand in an attribute table its
 * name is defined for, and must not occur in one table more often than the
 * specification allows. Table 4.7-C of the JVM specification names the tables each
 * predefined attribute is defined for — the class file, the fields, the methods, the
 * {@code Code} attributes and the record components — and the sections of the
 * attributes say where at most one attribute of a name may occur. An attribute whose
 * name the specification does not define is free to stand anywhere, any number of
 * times (section 4.7.1). {@code Synthetic} and {@code Deprecated} are not in the set of
 * the names that may occur once: the 25th edition of the specification gives no
 * "at most one" for them. The rule does not depend on the version of the file: the
 * version of an attribute is rule V-04.
 *
 * @author Eugene Savin
 */
public class AttributeLocationRule implements ValidationRule {

    /** The tables of table 4.7-C each predefined attribute is defined for. */
    private static final Map<String, Set<AttributeSite>> LOCATIONS = Map.ofEntries(
            Map.entry("SourceFile", Set.of(CLASS_FILE)),
            Map.entry("InnerClasses", Set.of(CLASS_FILE)),
            Map.entry("EnclosingMethod", Set.of(CLASS_FILE)),
            Map.entry("SourceDebugExtension", Set.of(CLASS_FILE)),
            Map.entry("BootstrapMethods", Set.of(CLASS_FILE)),
            Map.entry("Module", Set.of(CLASS_FILE)),
            Map.entry("ModulePackages", Set.of(CLASS_FILE)),
            Map.entry("ModuleMainClass", Set.of(CLASS_FILE)),
            Map.entry("NestHost", Set.of(CLASS_FILE)),
            Map.entry("NestMembers", Set.of(CLASS_FILE)),
            Map.entry("Record", Set.of(CLASS_FILE)),
            Map.entry("PermittedSubclasses", Set.of(CLASS_FILE)),
            Map.entry("ConstantValue", Set.of(FIELD)),
            Map.entry("Code", Set.of(METHOD)),
            Map.entry("Exceptions", Set.of(METHOD)),
            Map.entry("RuntimeVisibleParameterAnnotations", Set.of(METHOD)),
            Map.entry("RuntimeInvisibleParameterAnnotations", Set.of(METHOD)),
            Map.entry("AnnotationDefault", Set.of(METHOD)),
            Map.entry("MethodParameters", Set.of(METHOD)),
            Map.entry("Synthetic", Set.of(CLASS_FILE, FIELD, METHOD)),
            Map.entry("Deprecated", Set.of(CLASS_FILE, FIELD, METHOD)),
            Map.entry("Signature", Set.of(CLASS_FILE, FIELD, METHOD, RECORD_COMPONENT)),
            Map.entry("RuntimeVisibleAnnotations", Set.of(CLASS_FILE, FIELD, METHOD, RECORD_COMPONENT)),
            Map.entry("RuntimeInvisibleAnnotations", Set.of(CLASS_FILE, FIELD, METHOD, RECORD_COMPONENT)),
            Map.entry("LineNumberTable", Set.of(CODE)),
            Map.entry("LocalVariableTable", Set.of(CODE)),
            Map.entry("LocalVariableTypeTable", Set.of(CODE)),
            Map.entry("StackMapTable", Set.of(CODE)),
            Map.entry("RuntimeVisibleTypeAnnotations", Set.of(CLASS_FILE, FIELD, METHOD, CODE, RECORD_COMPONENT)),
            Map.entry("RuntimeInvisibleTypeAnnotations", Set.of(CLASS_FILE, FIELD, METHOD, CODE, RECORD_COMPONENT)));

    /**
     * The names that may occur at most once in one table: the attributes whose sections
     * say "at most one" — {@code Code} and {@code InnerClasses} say "exactly one" under
     * their condition — of the JVM specification.
     */
    private static final Set<String> AT_MOST_ONE = Set.of(
            "ConstantValue", "Code", "StackMapTable", "Exceptions", "InnerClasses", "EnclosingMethod", "Signature",
            "SourceFile", "SourceDebugExtension", "RuntimeVisibleAnnotations", "RuntimeInvisibleAnnotations",
            "RuntimeVisibleParameterAnnotations", "RuntimeInvisibleParameterAnnotations", "RuntimeVisibleTypeAnnotations",
            "RuntimeInvisibleTypeAnnotations", "AnnotationDefault", "BootstrapMethods", "MethodParameters", "Module",
            "ModulePackages", "ModuleMainClass", "NestHost", "NestMembers", "Record", "PermittedSubclasses");

    /** The names of the tables in the terms of the specification, for the messages. */
    private static final Map<AttributeSite, String> SITE_NAMES = Map.of(
            CLASS_FILE, "ClassFile", FIELD, "field_info", METHOD, "method_info", CODE, "Code",
            RECORD_COMPONENT, "record_component_info");

    @Override
    public String id() {
        return "S-01";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkAttributes(AttributeSite site, List<Attribute> attributes, String location, ValidationContext context) {
        Set<String> seen = new HashSet<String>();
        for (Attribute attribute : attributes) {
            if (attribute == null) {
                continue;
            }
            String name = context.attributeName(attribute);
            Set<AttributeSite> defined = LOCATIONS.get(name);
            if (defined == null) {
                continue;   // a name the specification does not define is free (section 4.7.1)
            }
            String attributeLocation = context.attributeLocation(location, attribute);
            if (!defined.contains(site)) {
                context.report(this, "attribute «" + name + "» in the attributes table of " + SITE_NAMES.get(site)
                        + ": table 4.7-C of the JVM specification defines it for " + tables(defined), attributeLocation);
            }
            if (AT_MOST_ONE.contains(name) && !seen.add(name)) {
                context.report(this, "a second attribute «" + name + "» in one attributes table: there may be at most"
                        + " one (the JVM specification, section 4.7)", attributeLocation);
            }
        }
    }

    /** The names of the tables of a set, in the order of table 4.7-C: "ClassFile and field_info". */
    private static String tables(Set<AttributeSite> sites) {
        StringBuilder names = new StringBuilder();
        for (AttributeSite site : AttributeSite.values()) {
            if (sites.contains(site)) {
                if (names.length() > 0) {
                    names.append(" and ");
                }
                names.append(SITE_NAMES.get(site));
            }
        }
        return names.toString();
    }
}
