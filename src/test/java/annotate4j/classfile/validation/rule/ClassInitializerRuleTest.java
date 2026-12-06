package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-07: a method named {@code <clinit>} must have its {@code ACC_STATIC} flag set
 * in a class file of version 51.0 or above, and must take no arguments in a class file
 * of version 53.0 or above — the JVM specification, section 4.6, and section 2.9.2,
 * which dates the two requirements to Java SE 7 and Java SE 9. In a file of 50.0 or
 * below a method named {@code <clinit>} that is void is the class or interface
 * initialization method regardless of its flag and its arguments.
 *
 * @author Eugene Savin
 */
public class ClassInitializerRuleTest {

    private static final int ACC_STATIC = 0x0008;
    private static final int ACC_PUBLIC = 0x0001;

    private static final String STATIC_INITIALIZER = ""
            + "public class Initialized {\n"
            + "    public static final int ANSWER;\n"
            + "    static { ANSWER = 42; }\n"
            + "}\n";

    @Test
    public void testACompiledClassInitializerIsNotReported() throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Initialized", STATIC_INITIALIZER, "--release", "8");
        for (int major = 51; major <= 69; major += 6) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(classFile, major, 0)), List.of(), major + ".0");
        }
    }

    @Test
    public void testAClassInitializerWithoutAccStaticIsAnErrorFrom510() throws Exception {
        Assert.assertEquals(violationsFor(clinit(ACC_PUBLIC, "()V", 50, 0)), List.of(),
                "below 51.0 the flag is ignored: the method is the class initializer regardless");
        for (int major : new int[]{51, 52, 53, 61, 69}) {
            List<Violation> violations = violationsFor(clinit(ACC_PUBLIC, "()V", major, 0));
            Assert.assertEquals(violations.size(), 1, major + ".0: " + violations);
            Violation violation = violations.get(0);
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertEquals(violation.location(), "method #1 «<clinit>» ()");
            Assert.assertTrue(violation.message().contains("<clinit>"), violation.message());
            Assert.assertTrue(violation.message().contains("ACC_STATIC"), violation.message());
            Assert.assertTrue(violation.message().contains("51.0"), "the version the requirement is tied to: " + violation.message());
            Assert.assertTrue(violation.message().contains(major + ".0"), "the version of the file: " + violation.message());
        }
    }

    @Test
    public void testAClassInitializerWithArgumentsIsAnErrorFrom530() throws Exception {
        // section 2.9.2: the requirement for taking no arguments was introduced in Java SE 9 (class file 53.0)
        Assert.assertEquals(violationsFor(clinit(ACC_STATIC, "(I)V", 51, 0)), List.of(), "51.0");
        Assert.assertEquals(violationsFor(clinit(ACC_STATIC, "(I)V", 52, 0)), List.of(), "52.0");
        for (int major : new int[]{53, 61, 69}) {
            List<Violation> violations = violationsFor(clinit(ACC_STATIC, "(I)V", major, 0));
            Assert.assertEquals(violations.size(), 1, major + ".0: " + violations);
            Violation violation = violations.get(0);
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertEquals(violation.location(), "method #1 «<clinit>» (I)");
            Assert.assertTrue(violation.message().contains("<clinit>"), violation.message());
            Assert.assertTrue(violation.message().contains("argument"), violation.message());
            Assert.assertTrue(violation.message().contains("53.0"), "the version the requirement is tied to: " + violation.message());
        }
    }

    @Test
    public void testBothClausesOfAClassInitializerAreReported() throws Exception {
        List<Violation> violations = violationsFor(clinit(0, "(I)V", 69, 0));
        Assert.assertEquals(violations.size(), 2, "no ACC_STATIC and an argument: " + violations);
    }

    @Test
    public void testAMethodNotNamedClinitIsNotReported() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(ACC_PUBLIC, "initialize", "(I)V").code(new byte[]{(byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "the rules are about the name <clinit>");
    }

    /** A class file with one method named {@code <clinit>} with the given flags and descriptor. */
    private static byte[] clinit(int accessFlags, String descriptor, int major, int minor) throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(accessFlags, "<clinit>", descriptor).code(new byte[]{(byte) 0xb1});
        return builder.build(major, minor);
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-07");
    }
}
