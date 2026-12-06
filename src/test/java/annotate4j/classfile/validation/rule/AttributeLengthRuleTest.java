package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.HasAttributeList;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule S-02: the {@code attribute_length} of a predefined attribute must have the value
 * the specification gives it — the fixed lengths of the fixed-length attributes
 * ({@code ConstantValue}, {@code Signature}, {@code SourceFile}, {@code ModuleMainClass}
 * and {@code NestHost} two, {@code EnclosingMethod} four, {@code Synthetic} and
 * {@code Deprecated} zero), and at least the bytes of the structure for the rest — for
 * all predefined attributes except the variable-length ones section 4.8 of the JVM
 * specification exempts from the proper-length check. The loader of the project already
 * refuses a file whose {@code attribute_length} disagrees with the structure it reads,
 * so the rule guards a model that was built or changed by other means: the tests load a
 * correct file and set a wrong length on its model.
 *
 * @author Eugene Savin
 */
public class AttributeLengthRuleTest {

    @Test
    public void testCompiledFilesAreNotReported() throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Plain", ""
                + "public class Plain {\n"
                + "    public static final int ANSWER = 42;\n"
                + "    public int twice(int x) { try { return 2 * x; } finally { } }\n"
                + "}\n", "--release", "8");
        Assert.assertEquals(violationsFor(ClassFileFixtures.load(classFile)), List.of(),
                "every attribute of a compiled class has its length");
    }

    @Test
    public void testTheFixedLengths() throws Exception {
        assertLength("SourceFile", 3, "two", "4.7.10");
        assertLength("Signature", 1, "two", "4.7.9");
        assertLength("EnclosingMethod", 2, "four", "4.7.7");
        assertLength("Synthetic", 1, "zero", "4.7.8");
        assertLength("Deprecated", 2, "zero", "4.7.15");
        assertLength("NestHost", 4, "two", "4.7.28");
        assertLength("ModuleMainClass", 0, "two", "4.7.27");
    }

    @Test
    public void testTheFixedLengthOfAFieldAttribute() throws Exception {
        ClassFile model = ClassFileFixtures.load(everyAttribute().build(52, 0));
        attribute(model.getFieldList().get(0), "ConstantValue").setAttributeLength(4);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "field #1 «f» / attribute «ConstantValue»");
        Assert.assertTrue(violations.get(0).message().contains("must be two"), violations.get(0).message());
    }

    @Test
    public void testTheMinimumLengths() throws Exception {
        ClassFile model = ClassFileFixtures.load(everyAttribute().build(52, 0));
        attribute(model.getMethodList().get(0), "Exceptions").setAttributeLength(0);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "method #1 «m» () / attribute «Exceptions»");
        Assert.assertTrue(violations.get(0).message().contains("at least 2"), violations.get(0).message());
    }

    @Test
    public void testTheLengthOfACodeAttribute() throws Exception {
        // the body of the attribute takes 12 bytes plus the code and the exception table
        ClassFile model = ClassFileFixtures.load(everyAttribute().build(52, 0));
        attribute(model.getMethodList().get(1), "Code").setAttributeLength(10);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "method #2 «code» () / attribute «Code»");
        Assert.assertTrue(violations.get(0).message().contains("13"), "the bytes its content takes: " + violations.get(0).message());
    }

    @Test
    public void testTheAttributesSection48ExemptsAreNotChecked() throws Exception {
        // StackMapTable and the annotations attributes are exempt from the proper-length check of section 4.8
        ClassFile model = ClassFileFixtures.load(everyAttribute().build(52, 0));
        attribute(model.getMethodList().get(1), "StackMapTable").setAttributeLength(100);
        attribute(model, "RuntimeVisibleAnnotations").setAttributeLength(77);
        Assert.assertEquals(violationsFor(model), List.of());
    }

    @Test
    public void testTheCorrectLengthsAreNotReported() throws Exception {
        Assert.assertEquals(violationsFor(ClassFileFixtures.load(everyAttribute().build(52, 0))), List.of());
        Assert.assertEquals(violationsFor(ClassFileFixtures.load(everyAttribute().build(69, 0))), List.of());
    }

    /**
     * A class file with the attributes whose lengths the rule checks, every one with its
     * correct length: the fixed-length attributes of the class, of a field and of a
     * method, an Exceptions and a Code attribute with a StackMapTable inside.
     */
    private static ClassFileBuilder everyAttribute() {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.attribute("SourceFile", new byte[]{0, 1});
        builder.attribute("Signature", new byte[]{0, 1});
        builder.attribute("EnclosingMethod", new byte[]{0, 1, 0, 1});
        builder.attribute("Synthetic", new byte[0]);
        builder.attribute("Deprecated", new byte[0]);
        builder.attribute("NestHost", new byte[]{0, 1});
        builder.attribute("ModuleMainClass", new byte[]{0, 1});
        builder.attribute("RuntimeVisibleAnnotations", new byte[]{0, 0});
        builder.field(0x0001, "f", "I").attribute("ConstantValue", new byte[]{0, 1});
        builder.method(0x0001, "m", "()V").attribute("Exceptions", new byte[]{0, 0});
        builder.method(0x0001, "code", "()V").code(new byte[]{(byte) 0xb1})
                .attribute("StackMapTable", new byte[]{0, 0});
        return builder;
    }

    private static void assertLength(String name, int length, String word, String section) throws Exception {
        ClassFile model = ClassFileFixtures.load(everyAttribute().build(52, 0));
        attribute(model, name).setAttributeLength(length);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, name + ": " + violations);
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.ruleId(), "S-02");
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "class / attribute «" + name + "»");
        Assert.assertTrue(violation.message().contains("attribute_length"), violation.message());
        Assert.assertTrue(violation.message().contains(String.valueOf(length)), "the length of the model: " + violation.message());
        Assert.assertTrue(violation.message().contains("must be " + word), violation.message());
        Assert.assertTrue(violation.message().contains(section), violation.message());
    }

    private static Attribute attribute(ClassFile classFile, String name) {
        return attribute((HasAttributeList) classFile, name);
    }

    private static Attribute attribute(HasAttributeList owner, String name) {
        for (Attribute attribute : owner.getAttributeList()) {
            if (attribute.getClass().getSimpleName().startsWith(name)) {
                return attribute;
            }
        }
        throw new AssertionError("no attribute " + name);
    }

    private static List<Violation> violationsFor(ClassFile classFile) {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "S-02");
    }
}
