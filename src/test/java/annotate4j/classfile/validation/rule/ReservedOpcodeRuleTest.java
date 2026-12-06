package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule S-05: only instances of the instructions documented in section 6.5 of the JVM
 * specification may appear in a {@code code[]} array; instances of instructions using
 * the reserved opcodes — {@code breakpoint} (202), {@code impdep1} (254),
 * {@code impdep2} (255) — or any opcodes not documented in the specification must not
 * appear there (sections 4.9.1 and 6.2). A {@code code[]} array the model could not
 * decode into instructions is reported at the address of its method.
 *
 * @author Eugene Savin
 */
public class ReservedOpcodeRuleTest {

    @Test
    public void testCompiledFilesAreNotReported() throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Plain", ""
                + "public class Plain {\n"
                + "    public static int sum(int[] values) { int s = 0; for (int v : values) { s += v; } return s; }\n"
                + "}\n", "--release", "8");
        Assert.assertEquals(violationsFor(classFile), List.of(), "52.0");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(classFile, 48, 0)), List.of(),
                "the rule does not depend on the version of the file");
    }

    @Test
    public void testTheReservedOpcodes() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()V").code(new byte[]{
                (byte) 0xca,                    // breakpoint at code[0]
                (byte) 0xfe,                    // impdep1 at code[1]
                (byte) 0xff,                    // impdep2 at code[2]
                (byte) 0xb1});                  // return at code[3]
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 3, String.valueOf(violations));
        assertReserved(violations.get(0), "breakpoint", 202, "code[0]");
        assertReserved(violations.get(1), "impdep1", 254, "code[1]");
        assertReserved(violations.get(2), "impdep2", 255, "code[2]");
    }

    @Test
    public void testAnUndefinedOpcode() throws Exception {
        // the opcode 203 is not documented in section 6.5: the model can not decode the array at all
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()V").code(new byte[]{0, (byte) 0xcb, (byte) 0xb1});
        List<Violation> violations = violationsFor(builder.build(52, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "method #1 «m» ()", "the address of the method");
        Assert.assertTrue(violation.message().contains("6.5"), violation.message());
        Assert.assertTrue(violation.message().contains("4.9.1"), violation.message());
    }

    @Test
    public void testADecodableArrayIsNotReported() throws Exception {
        // nop, iconst_0, ireturn: every opcode is documented in section 6.5
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()I").code(new byte[]{0, 3, (byte) 0xac});
        Assert.assertEquals(violationsFor(builder.build(52, 0)), List.of());
        ClassFileBuilder empty = new ClassFileBuilder();
        empty.method(0x0101, "n", "()V");   // native: no Code attribute at all
        Assert.assertEquals(violationsFor(empty.build(52, 0)), List.of());
    }

    private static void assertReserved(Violation violation, String mnemonic, int opcode, String code) {
        Assert.assertEquals(violation.ruleId(), "S-05");
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "method #1 «m» () / attribute «Code» / " + code);
        Assert.assertTrue(violation.message().contains(mnemonic), violation.message());
        Assert.assertTrue(violation.message().contains(String.valueOf(opcode)), violation.message());
        Assert.assertTrue(violation.message().contains("reserved"), violation.message());
        Assert.assertTrue(violation.message().contains("4.9.1"), violation.message());
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "S-05");
    }
}
