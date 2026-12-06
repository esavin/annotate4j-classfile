package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.version.ClassFileVersion;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Rule V-04: in a class file of version {@code v}, an attribute with a predefined name
 * must have been defined in {@code v} or earlier (JVMS 25, section 4.7, table 4.7-B): nine
 * attributes exist since 45.3, the rest since 49.0 through 61.0. An attribute the
 * specification does not define is never checked — a name outside the table is read into
 * {@code UnknownAttribute} and may appear in any version.
 *
 * @author Eugene Savin
 */
public class PredefinedAttributeRuleTest {

    /** The attributes of table 4.7-B that were defined after 45.3. */
    private static final List<String> AFTER_453 = List.of("EnclosingMethod", "Signature", "SourceDebugExtension",
            "LocalVariableTypeTable", "RuntimeVisibleAnnotations", "RuntimeInvisibleAnnotations",
            "RuntimeVisibleParameterAnnotations", "RuntimeInvisibleParameterAnnotations", "AnnotationDefault",
            "StackMapTable", "BootstrapMethods", "MethodParameters", "RuntimeVisibleTypeAnnotations",
            "RuntimeInvisibleTypeAnnotations", "Module", "ModulePackages", "ModuleMainClass", "NestHost", "NestMembers",
            "Record", "PermittedSubclasses");

    /** The attributes of table 4.7-B that exist since 45.3. */
    private static final List<String> SINCE_453 = List.of("ConstantValue", "Code", "Exceptions", "SourceFile",
            "LineNumberTable", "LocalVariableTable", "InnerClasses", "Synthetic", "Deprecated");

    /** A name outside the specification. */
    private static final String UNKNOWN = "Vendor/Debug";

    private static final String ATTRIBUTED = ""
            + "public class Attributed<T> {\n"
            + "    private final T value;\n"
            + "    public Attributed(T value) { this.value = value; }\n"
            + "    public T value() { return value; }\n"
            + "    public Runnable task() { return () -> { }; }\n"
            + "    public static int pick(String s) { return s == null ? 0 : s.length(); }\n"
            + "    public class Inner { }\n"
            + "}\n";

    private static final String POINT = "public record Point(int x, int y) { }\n";

    private static final Map<String, String> SHAPES = Map.of("Sealed.java", ""
            + "sealed interface Shape permits Circle, Square { }\n"
            + "record Circle(double r) implements Shape { }\n"
            + "record Square(double s) implements Shape { }\n");

    private static byte[] everyAttribute;
    private static byte[] attributed;
    private static byte[] point;
    private static byte[] shape;

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        everyAttribute = classFileWithEveryAttribute();
        attributed = ClassFileFixtures.compile("Attributed", ATTRIBUTED, "--release", "17", "-g", "-parameters");
        point = ClassFileFixtures.compile("Point", POINT, "--release", "16");
        Path classes = ClassFileFixtures.compileDirectory(SHAPES, "--release", "17");
        shape = Files.readAllBytes(classes.resolve("Shape.class"));
    }

    @Test
    public void testAClassFileOf61OrAboveHasEveryPredefinedAttribute() throws Exception {
        for (int[] version : new int[][]{{61, 0}, {69, 0}, {69, 65535}, {70, 0}}) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(everyAttribute, version[0], version[1])), List.of(),
                    version[0] + "." + version[1]);
        }
    }

    @Test
    public void testExactlyTheAttributesAfter453AreReportedInAFileOf453() throws Exception {
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(everyAttribute, 45, 3));
        Set<String> reported = new TreeSet<String>();
        for (Violation violation : violations) {
            Assert.assertEquals(violation.ruleId(), "V-04");
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertTrue(violation.location().startsWith("class / attribute «"), violation.location());
            reported.add(between(violation.location(), "attribute «", "»"));
            Assert.assertTrue(violation.message().contains("45.3"), violation.message());
        }
        Assert.assertEquals(reported, new TreeSet<String>(AFTER_453), "the twenty-one attributes of table 4.7-B after 45.3");
        Assert.assertEquals(violations.size(), AFTER_453.size(), "each once: " + violations);
        for (String name : SINCE_453) {
            Assert.assertFalse(reported.contains(name), name + " exists since 45.3");
        }
        Assert.assertFalse(reported.contains(UNKNOWN), "an attribute the specification does not define is never checked");
    }

    @Test
    public void testEveryVersionBetween() throws Exception {
        // table 4.7-B: 49.0 nine attributes, 50.0 StackMapTable, 51.0 BootstrapMethods, 52.0 three, 53.0 three, 55.0 two, 60.0 Record, 61.0 PermittedSubclasses
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 48, 0))), names(violationsFor(
                ClassFileFixtures.withVersion(everyAttribute, 45, 3))), "48.0 defines nothing new");
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 49, 0))).size(), 12, "the 21 minus the nine of 49.0");
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 50, 0))).size(), 11);
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 51, 0))).size(), 10);
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 52, 0))).size(), 7);
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 53, 0))).size(), 4);
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 55, 0))), Set.of("Record", "PermittedSubclasses"));
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 60, 0))), Set.of("PermittedSubclasses"));
        Assert.assertEquals(names(violationsFor(ClassFileFixtures.withVersion(everyAttribute, 59, 0))), Set.of("Record", "PermittedSubclasses"));
    }

    @Test
    public void testAPreviewClassFileDefinesTheAttributesOfTheNextTwoReleases() throws Exception {
        // decision D7 of the plan, as the corpus research corrected it: Record was preview in Java 14 and 15 before it is
        // final in 60.0, sealed classes in Java 15 and 16 before 61.0 — the window of a preview class file (major M) is the
        // structures of the releases up to M + 2, and a final format defines nothing beyond its own release
        for (int[] version : new int[][]{{58, 65535}, {59, 65535}, {60, 0}, {60, 65535}, {61, 0}}) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(point, version[0], version[1])), List.of(),
                    "Record in " + version[0] + "." + version[1]);
        }
        for (int[] version : new int[][]{{57, 65535}, {55, 65535}, {58, 0}, {58, 1}, {59, 0}}) {
            List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(point, version[0], version[1]));
            Assert.assertEquals(names(violations), Set.of("Record"), "Record in " + version[0] + "." + version[1]);
            Assert.assertEquals(violations.get(0).severity(), Violation.Severity.ERROR);
            Assert.assertEquals(violations.get(0).location(), "class / attribute «Record»", "the address of the attribute");
        }
        for (int[] version : new int[][]{{59, 65535}, {60, 65535}, {61, 0}, {61, 65535}, {65, 65535}}) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(shape, version[0], version[1])), List.of(),
                    "PermittedSubclasses in " + version[0] + "." + version[1]);
        }
        for (int[] version : new int[][]{{58, 65535}, {55, 65535}, {60, 0}, {59, 0}}) {
            List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(shape, version[0], version[1]));
            Assert.assertEquals(names(violations), Set.of("PermittedSubclasses"), "PermittedSubclasses in " + version[0] + "." + version[1]);
            Assert.assertEquals(violations.get(0).severity(), Violation.Severity.ERROR, "three releases early, or a final format");
        }
        Assert.assertTrue(ClassFileFixtures.load(point).getAttributeList().stream().anyMatch(a -> a instanceof RecordAttribute),
                "the file has the Record attribute; the class files were read, not rebuilt");
    }

    @Test
    public void testEveryAttributeAfter453OfACompiledClassIsReportedWhereItIs() throws Exception {
        ClassFile classFile = ClassFileFixtures.load(attributed);
        Assert.assertEquals(violationsFor(attributed), List.of(), "as compiled, for Java 17");
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(attributed, 48, 0));
        Assert.assertEquals(violations.size(), attributesAfter453(classFile), "every predefined attribute after 45.3, wherever it is");
        Set<String> locations = new TreeSet<String>();
        for (Violation violation : violations) {
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertTrue(violation.message().contains("48.0"), violation.message());
            locations.add(violation.location());
        }
        for (String location : locations) {
            String name = location.substring(location.lastIndexOf("attribute «") + "attribute «".length(), location.length() - 1);
            Assert.assertTrue(AFTER_453.contains(name), "only the attributes after 45.3: " + location);
        }
        for (String expected : List.of(
                "class / attribute «Signature»",
                "class / attribute «NestMembers»",
                "class / attribute «BootstrapMethods»",
                "field #1 «value» / attribute «Signature»",
                "method #" + (indexOfMethod(classFile, "<init>") + 1) + " «<init>» (Ljava/lang/Object;) / attribute «Signature»",
                "method #" + (indexOfMethod(classFile, "<init>") + 1) + " «<init>» (Ljava/lang/Object;) / attribute «MethodParameters»",
                "method #" + (indexOfMethod(classFile, "pick") + 1) + " «pick» (Ljava/lang/String;) / attribute «Code» / attribute «StackMapTable»")) {
            Assert.assertTrue(locations.contains(expected), expected + " among " + locations);
        }
        for (String name : SINCE_453) {
            Assert.assertFalse(locations.stream().anyMatch(l -> l.endsWith("attribute «" + name + "»")), name + " exists since 45.3: " + locations);
        }
    }

    @Test
    public void testAViolationNamesTheAttributeAndBothVersions() throws Exception {
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(point, 58, 0));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.ruleId(), "V-04");
        String message = violation.message();
        Assert.assertTrue(message.contains("Record") && message.contains("60.0") && message.contains("58.0") && message.contains("4.7-B"), message);
    }

    private static Set<String> names(List<Violation> violations) {
        Set<String> names = new TreeSet<String>();
        for (Violation violation : violations) {
            names.add(between(violation.location(), "attribute «", "»"));
        }
        return names;
    }

    private static String between(String text, String open, String close) {
        int start = text.lastIndexOf(open) + open.length();
        return text.substring(start, text.indexOf(close, start));
    }

    private static int indexOfMethod(ClassFile classFile, String name) {
        for (int i = 0; i < classFile.getMethodList().size(); i++) {
            Method method = classFile.getMethodList().get(i);
            if (method.getConstantPoolList().get(method.getNameIndex() - 1).toString().equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException("no method " + name);
    }

    /** How many predefined attributes after 45.3 the class file has, at every level. */
    private static int attributesAfter453(Attribute... attributes) {
        int count = 0;
        for (Attribute attribute : attributes) {
            if (ClassFileVersion.introducedIn(attribute.getClass()) != null) {
                count++;
            }
            if (attribute instanceof CodeAttribute code) {
                count += attributesAfter453(code.getAttributeList().toArray(new Attribute[0]));
            }
        }
        return count;
    }

    private static int attributesAfter453(ClassFile classFile) {
        int count = attributesAfter453(classFile.getAttributeList().toArray(new Attribute[0]));
        for (Field field : classFile.getFieldList()) {
            count += attributesAfter453(field.getAttributeList().toArray(new Attribute[0]));
        }
        for (Method method : classFile.getMethodList()) {
            count += attributesAfter453(method.getAttributeList().toArray(new Attribute[0]));
        }
        return count;
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-04");
    }

    /**
     * A class file of version 69.0 with all thirty predefined attributes in the attribute
     * table of the class and one the specification does not define, each with the shortest
     * body its structure allows.
     */
    private static byte[] classFileWithEveryAttribute() throws IOException {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.attribute("ConstantValue", u2(0));
        builder.attribute("Code", concat(u2(0, 0), u4(1), new byte[]{(byte) 0xB1}, u2(0, 0)));       // max_stack, max_locals, code_length, return, exception_table_length, attributes_count
        builder.attribute("StackMapTable", u2(0));
        builder.attribute("Exceptions", u2(0));
        builder.attribute("InnerClasses", u2(0));
        builder.attribute("EnclosingMethod", u2(0, 0));
        builder.attribute("Synthetic", new byte[0]);
        builder.attribute("Signature", u2(0));
        builder.attribute("SourceFile", u2(0));
        builder.attribute("SourceDebugExtension", new byte[]{1, 2, 3});
        builder.attribute("LineNumberTable", u2(0));
        builder.attribute("LocalVariableTable", u2(0));
        builder.attribute("LocalVariableTypeTable", u2(0));
        builder.attribute("Deprecated", new byte[0]);
        builder.attribute("RuntimeVisibleAnnotations", u2(0));
        builder.attribute("RuntimeInvisibleAnnotations", u2(0));
        builder.attribute("RuntimeVisibleParameterAnnotations", new byte[]{0});       // num_parameters
        builder.attribute("RuntimeInvisibleParameterAnnotations", new byte[]{0});     // num_parameters
        builder.attribute("RuntimeVisibleTypeAnnotations", u2(0));
        builder.attribute("RuntimeInvisibleTypeAnnotations", u2(0));
        builder.attribute("AnnotationDefault", concat(new byte[]{'B'}, u2(0)));
        builder.attribute("BootstrapMethods", u2(0));
        builder.attribute("MethodParameters", new byte[]{0});                         // parameters_count
        builder.attribute("Module", u2(0, 0, 0, 0, 0, 0, 0, 0));
        builder.attribute("ModulePackages", u2(0));
        builder.attribute("ModuleMainClass", u2(0));
        builder.attribute("NestHost", u2(0));
        builder.attribute("NestMembers", u2(0));
        builder.attribute("Record", u2(0));
        builder.attribute("PermittedSubclasses", u2(0));
        builder.attribute(UNKNOWN, new byte[]{1});
        return builder.build(69, 0);
    }

    private static byte[] u2(int... values) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        for (int value : values) {
            data.writeShort(value);
        }
        return out.toByteArray();
    }

    private static byte[] u4(int value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DataOutputStream(out).writeInt(value);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }
}
