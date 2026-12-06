package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-06: if the class file version number is 51.0 or above, instances of
 * instructions using the {@code jsr}, {@code jsr_w} or {@code ret} opcodes must not
 * appear in a {@code code[]} array (the JVM specification, section 4.9.1). Below 51.0
 * the instructions of the old subroutine mechanism are legal.
 *
 * @author Eugene Savin
 */
public class SubroutineInstructionRuleTest {

    /**
     * The bytes of a method body with the three instructions of the old subroutine
     * mechanism: jsr 0 at code[0], ret 0 at code[3], jsr_w 0 at code[5], return at
     * code[10].
     */
    private static final byte[] SUBROUTINES = new byte[]{
            (byte) 0xa8, 0, 0,                          // jsr 0
            (byte) 0xa9, 0,                             // ret 0
            (byte) 0xc9, 0, 0, 0, 0,                    // jsr_w 0
            (byte) 0xb1};                               // return

    private static final String TRY_FINALLY = ""
            + "public class Finally {\n"
            + "    public static int half(int x) {\n"
            + "        try { return x / 2; } finally { System.out.flush(); }\n"
            + "    }\n"
            + "}\n";

    @Test
    public void testTheSubroutineInstructionsAreNotReportedBelow510() throws Exception {
        Assert.assertEquals(violationsFor(build(SUBROUTINES, 48, 0)), List.of(), "48.0");
        Assert.assertEquals(violationsFor(build(SUBROUTINES, 50, 0)), List.of(), "50.0");
    }

    @Test
    public void testTheSubroutineInstructionsAreAnErrorFrom510() throws Exception {
        for (int major : new int[]{51, 52, 61, 69}) {
            List<Violation> violations = violationsFor(build(SUBROUTINES, major, 0));
            Assert.assertEquals(violations.size(), 3, major + ".0: one violation per instruction: " + violations);
            assertViolation(violations.get(0), "jsr", "code[0]", major);
            assertViolation(violations.get(1), "ret", "code[3]", major);
            assertViolation(violations.get(2), "jsr_w", "code[5]", major);
        }
    }

    @Test
    public void testTheMinorVersionDoesNotMatter() throws Exception {
        Assert.assertEquals(violationsFor(build(SUBROUTINES, 50, 65535)).size(), 0, "50.65535 is below 51.0");
        Assert.assertEquals(violationsFor(build(SUBROUTINES, 56, 65535)).size(), 3, "a preview class file of 56.65535 is 51.0 or above");
    }

    @Test
    public void testACompiledTryFinallyIsNotReported() throws Exception {
        // javac compiles finally without jsr: nothing is reported in any version
        byte[] classFile = ClassFileFixtures.compile("Finally", TRY_FINALLY, "--release", "8");
        Assert.assertEquals(violationsFor(classFile), List.of(), "as compiled, 52.0");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(classFile, 50, 0)), List.of(), "downgraded to 50.0");
    }

    private static void assertViolation(Violation violation, String mnemonic, String code, int major) {
        Assert.assertEquals(violation.ruleId(), "V-06");
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "method #1 «m» () / attribute «Code» / " + code);
        Assert.assertTrue(violation.message().contains(mnemonic), "the mnemonic: " + violation.message());
        Assert.assertTrue(violation.message().contains("51.0"), "the version that forbids it: " + violation.message());
        Assert.assertTrue(violation.message().contains(major + ".0"), "the version of the file: " + violation.message());
    }

    private static byte[] build(byte[] code, int major, int minor) throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()V").code(code);
        return builder.build(major, minor);
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-06");
    }
}
