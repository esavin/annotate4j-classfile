package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.List;
import java.util.Map;

/**
 * Rule S-01: an attribute must be in an attribute table its name is defined for — table
 * 4.7-C of the JVM specification names the tables of the class file, the fields, the
 * methods, the {@code Code} attributes and the record components — and must not occur
 * twice in one table where the specification allows at most one. An attribute whose name
 * the specification does not define is free (section 4.7.1).
 *
 * @author Eugene Savin
 */
public class AttributeLocationRuleTest {

    private static final String RECORD = ""
            + "import java.lang.annotation.ElementType;\n"
            + "import java.lang.annotation.Retention;\n"
            + "import java.lang.annotation.RetentionPolicy;\n"
            + "import java.lang.annotation.Target;\n"
            + "@Target(ElementType.TYPE_USE) @Retention(RetentionPolicy.RUNTIME) @interface Marked { }\n"
            + "public record Box<@Marked T>(@Marked T content, java.util.List<@Marked String> tags) { }\n";

    @Test
    public void testCompiledFilesAreNotReported() throws Exception {
        // a record with generic and annotated components: attributes in all five tables of table 4.7-C
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(Map.of("Box.java", RECORD), "--release", "16");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(classes)) {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files::iterator) {
                if (file.toString().endsWith(".class")) {
                    Assert.assertEquals(violationsFor(java.nio.file.Files.readAllBytes(file)), List.of(), file.toString());
                }
            }
        }
        byte[] sample = ClassFileFixtures.compile("Plain", "public class Plain { public int f; public void m() { } }", "--release", "8");
        Assert.assertEquals(violationsFor(sample), List.of(), "a plain class of 52.0");
    }

    @Test
    public void testAnAttributeInAForbiddenTable() throws Exception {
        // Code in the table of the class file, ConstantValue in the table of a method, SourceFile in the table of a field
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.attribute("Code", codeBody(new byte[]{(byte) 0xb1}));
        builder.field(0x0001, "f", "I").attribute("SourceFile", new byte[]{0, 1});
        builder.method(0x0001, "m", "()V").code(new byte[]{(byte) 0xb1}).attribute("ConstantValue", new byte[]{0, 1});
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 3, String.valueOf(violations));
        assertMisplaced(violations.get(0), "field #1 «f» / attribute «SourceFile»", "SourceFile", "ClassFile");
        assertMisplaced(violations.get(1), "method #1 «m» () / attribute «ConstantValue»", "ConstantValue", "field_info");
        assertMisplaced(violations.get(2), "class / attribute «Code»", "Code", "method_info");
    }

    @Test
    public void testAnAttributeOfTheCodeTableElsewhere() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.attribute("LineNumberTable", new byte[]{0, 0});
        builder.method(0x0001, "m", "()V").attribute("StackMapTable", new byte[]{0, 0});
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 2, String.valueOf(violations));
        assertMisplaced(violations.get(0), "method #1 «m» () / attribute «StackMapTable»", "StackMapTable", "Code");
        assertMisplaced(violations.get(1), "class / attribute «LineNumberTable»", "LineNumberTable", "Code");
    }

    @Test
    public void testAnAttributeDefinedForEveryTableIsReportedNowhere() throws Exception {
        // RuntimeVisibleTypeAnnotations is defined for all five tables of table 4.7-C
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.field(0x0001, "f", "I").attribute("RuntimeVisibleTypeAnnotations", new byte[]{0, 0});
        builder.method(0x0001, "m", "()V").code(new byte[]{(byte) 0xb1}).attribute("RuntimeVisibleTypeAnnotations", new byte[]{0, 0});
        builder.attribute("RuntimeVisibleTypeAnnotations", new byte[]{0, 0});
        Assert.assertEquals(violationsFor(builder.build(52, 0)), List.of());
    }

    @Test
    public void testAnAttributeTheSpecificationDoesNotDefineIsFree() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.field(0x0001, "f", "I").attribute("com.example.Vendor", new byte[]{1, 2, 3});
        builder.method(0x0001, "m", "()V").attribute("com.example.Vendor", new byte[]{1});
        builder.attribute("com.example.Vendor", new byte[0]);
        builder.attribute("com.example.Vendor", new byte[0]);
        Assert.assertEquals(violationsFor(builder.build(52, 0)), List.of(), "section 4.7.1: any table, any number");
    }

    @Test
    public void testADuplicateOfAnAttributeThatMayOccurOnce() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.attribute("SourceFile", new byte[]{0, 1});
        builder.attribute("SourceFile", new byte[]{0, 1});
        builder.field(0x0001, "f", "I").attribute("ConstantValue", new byte[]{0, 1}).attribute("ConstantValue", new byte[]{0, 1});
        builder.method(0x0001, "m", "()V").code(new byte[]{(byte) 0xb1}).code(new byte[]{(byte) 0xb1});
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 3, "the second occurrence of each: " + violations);
        Assert.assertEquals(violations.get(0).location(), "field #1 «f» / attribute «ConstantValue»");
        Assert.assertEquals(violations.get(1).location(), "method #1 «m» () / attribute «Code»");
        Assert.assertEquals(violations.get(2).location(), "class / attribute «SourceFile»");
        for (Violation violation : violations) {
            Assert.assertTrue(violation.message().contains("at most one"), violation.message());
        }
    }

    @Test
    public void testADuplicateInsideCode() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0001, "m", "()V").attribute("Code", codeBody(new byte[]{(byte) 0xb1},
                attributeBytes(builder, "StackMapTable", new byte[]{0, 0}),
                attributeBytes(builder, "StackMapTable", new byte[]{0, 0}),
                attributeBytes(builder, "LineNumberTable", new byte[]{0, 0}),
                attributeBytes(builder, "LineNumberTable", new byte[]{0, 0})));
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 1, "a second StackMapTable; two LineNumberTable attributes are allowed: " + violations);
        Assert.assertEquals(violations.get(0).location(), "method #1 «m» () / attribute «Code» / attribute «StackMapTable»");
    }

    @Test
    public void testSyntheticAndDeprecatedMayOccurTwice() throws Exception {
        // the JVM specification, 25th edition, gives no "at most one" for Synthetic and Deprecated
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.attribute("Synthetic", new byte[0]);
        builder.attribute("Synthetic", new byte[0]);
        builder.attribute("Deprecated", new byte[0]);
        builder.attribute("Deprecated", new byte[0]);
        Assert.assertEquals(violationsFor(builder.build(52, 0)), List.of());
    }

    private static void assertMisplaced(Violation violation, String location, String name, String definedFor) {
        Assert.assertEquals(violation.ruleId(), "S-01");
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), location);
        Assert.assertTrue(violation.message().contains("«" + name + "»"), violation.message());
        Assert.assertTrue(violation.message().contains(definedFor), "the table the attribute is defined for: " + violation.message());
        Assert.assertTrue(violation.message().contains("4.7-C"), violation.message());
    }

    /** The body of a Code attribute: max_stack, max_locals, the code, no exception table, the given attributes. */
    private static byte[] codeBody(byte[] code, byte[]... attributes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeShort(8);
        data.writeShort(8);
        data.writeInt(code.length);
        data.write(code);
        data.writeShort(0);
        data.writeShort(attributes.length);
        for (byte[] attribute : attributes) {
            data.write(attribute);
        }
        return out.toByteArray();
    }

    /** The bytes of an attribute: its name added to the constant pool of the builder, its length, its body. */
    private static byte[] attributeBytes(ClassFileBuilder builder, String name, byte[] info) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeShort(builder.utf8(name));
        data.writeInt(info.length);
        data.write(info);
        return out.toByteArray();
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "S-01");
    }
}
