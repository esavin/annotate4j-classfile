package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule S-03: if a method is {@code native} or {@code abstract}, and is not a class or
 * interface initialization method, its {@code method_info} structure must not have a
 * {@code Code} attribute; otherwise it must have exactly one (the JVM specification,
 * section 4.7.3).
 *
 * @author Eugene Savin
 */
public class CodeAttributeRuleTest {

    private static final int ACC_NATIVE = 0x0100;
    private static final int ACC_ABSTRACT = 0x0400;
    private static final int ACC_PUBLIC = 0x0001;

    private static final String ABSTRACT = ""
            + "public abstract class Shapes {\n"
            + "    public abstract double area();\n"
            + "    public native int platform();\n"
            + "    public double twice(double x) { return 2 * area() + x; }\n"
            + "}\n";

    @Test
    public void testACompiledClassIsNotReported() throws Exception {
        // an abstract and a native method without Code, the rest with exactly one
        byte[] classFile = ClassFileFixtures.compile("Shapes", ABSTRACT, "--release", "8");
        Assert.assertEquals(violationsFor(classFile), List.of(), "52.0");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(classFile, 48, 0)), List.of(),
                "the rule does not depend on the version of the file");
    }

    @Test
    public void testAnAbstractOrNativeMethodWithCode() throws Exception {
        for (int flags : new int[]{ACC_PUBLIC | ACC_ABSTRACT, ACC_PUBLIC | ACC_NATIVE}) {
            ClassFileBuilder builder = new ClassFileBuilder();
            builder.method(flags, "m", "()V").code(new byte[]{(byte) 0xb1});
            List<Violation> violations = violationsFor(builder.build(52, 0));
            Assert.assertEquals(violations.size(), 1, "flags 0x" + Integer.toHexString(flags) + ": " + violations);
            Violation violation = violations.get(0);
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertEquals(violation.location(), "method #1 «m» ()");
            Assert.assertTrue(violation.message().contains("must not have a Code attribute"), violation.message());
            Assert.assertTrue(violation.message().contains("4.7.3"), violation.message());
        }
    }

    @Test
    public void testAMethodWithoutCode() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(ACC_PUBLIC, "m", "()V");
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "method #1 «m» ()");
        Assert.assertTrue(violations.get(0).message().contains("exactly one Code attribute"), violations.get(0).message());
    }

    @Test
    public void testAMethodWithTwoCodeAttributes() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(ACC_PUBLIC, "m", "()V").code(new byte[]{(byte) 0xb1}).code(new byte[]{(byte) 0xb1});
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).message().contains("exactly one Code attribute"), violations.get(0).message());
        Assert.assertTrue(violations.get(0).message().contains("2"), "the number of Code attributes: " + violations.get(0).message());
    }

    @Test
    public void testAClinitWithTheAbstractFlagIsNoException() throws Exception {
        // "either native or abstract, and is not a class or interface initialization method":
        // an abstract <clinit> is not exempt from "exactly one Code attribute"
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0008 | ACC_ABSTRACT, "<clinit>", "()V");
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).message().contains("exactly one Code attribute"), violations.get(0).message());
    }

    @Test
    public void testTheVersionDoesNotMatter() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(ACC_PUBLIC, "m", "()V");
        for (int major : new int[]{48, 51, 55, 61, 69}) {
            Assert.assertEquals(violationsFor(builder.build(major, 0)).size(), 1, major + ".0");
        }
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "S-03");
    }
}
