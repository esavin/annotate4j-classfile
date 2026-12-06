package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.Map;
import java.util.List;

/**
 * Rule V-12: the indexbyte operands of an {@code invokespecial} or {@code invokestatic}
 * instruction must address a {@code CONSTANT_Methodref_info} in a class file whose
 * version number is less than 52.0; from 52.0 on the entry may also be a
 * {@code CONSTANT_InterfaceMethodref_info} (the JVM specification, section 4.9.1).
 *
 * @author Eugene Savin
 */
public class InterfaceMethodInvocationRuleTest {

    private static final String GREETER = ""
            + "public interface Greeter {\n"
            + "    static String hi() { return \"hi\"; }\n"
            + "    default String name() { return \"greeter\"; }\n"
            + "}\n";

    private static final String IMPL = ""
            + "public class Impl implements Greeter {\n"
            + "    public String name() { return Greeter.super.name(); }\n"
            + "    public static String call() { return Greeter.hi(); }\n"
            + "}\n";

    private static byte[] impl;

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        // Greeter.super.name() is an invokespecial of a CONSTANT_InterfaceMethodref_info,
        // Greeter.hi() an invokestatic of one
        impl = java.nio.file.Files.readAllBytes(
                ClassFileFixtures.compileDirectory(Map.of("Greeter.java", GREETER, "Impl.java", IMPL), "--release", "8")
                        .resolve("Impl.class"));
    }

    @Test
    public void testInterfaceInvocationsAsCompiledAreNotReported() throws Exception {
        Assert.assertEquals(violationsFor(impl), List.of(), "52.0 allows both instructions to address a CONSTANT_InterfaceMethodref_info");
    }

    @Test
    public void testInterfaceInvocationsInAFileBelow520() throws Exception {
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(impl, 51, 0));
        Assert.assertEquals(violations.size(), 2, "the invokespecial and the invokestatic: " + violations);
        for (Violation violation : violations) {
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertTrue(violation.location().matches("method #\\d+ «\\w+» \\(\\) / attribute «Code» / code\\[\\d+\\]"),
                    "the address of the instruction: " + violation.location());
            Assert.assertTrue(violation.message().contains("CONSTANT_InterfaceMethodref_info"), violation.message());
            Assert.assertTrue(violation.message().contains("CONSTANT_Methodref"), violation.message());
            Assert.assertTrue(violation.message().contains("52.0"), violation.message());
            Assert.assertTrue(violation.message().contains("51.0"), "the version of the file: " + violation.message());
        }
        Assert.assertTrue(violations.get(0).message().contains("invokespecial")
                || violations.get(0).message().contains("invokestatic"), violations.get(0).message());
    }

    @Test
    public void testAHandBuiltInvokestaticOfAnInterfaceMethod() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int aClass = builder.classEntry(builder.utf8("sample/Other"));
        int interfaceMethod = builder.reference(11, aClass, builder.nameAndType(builder.utf8("m"), builder.utf8("()V")));
        builder.method(0x0009, "m", "()V").code(new byte[]{(byte) 0xb8, (byte) (interfaceMethod >>> 8), (byte) interfaceMethod, (byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(52, 0)), List.of(), "52.0");
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "69.0");
        Assert.assertEquals(violationsFor(builder.build(51, 0)).size(), 1, "51.0");
        Assert.assertEquals(violationsFor(builder.build(48, 0)).size(), 1, "48.0");
    }

    @Test
    public void testAClassMethodInvocationIsNotReported() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int aClass = builder.classEntry(builder.utf8("sample/Other"));
        int method = builder.reference(10, aClass, builder.nameAndType(builder.utf8("m"), builder.utf8("()V")));
        builder.method(0x0009, "m", "()V").code(new byte[]{(byte) 0xb8, (byte) (method >>> 8), (byte) method, (byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(48, 0)), List.of(), "a CONSTANT_Methodref_info is the entry below 52.0");
    }

    @Test
    public void testAnOperandThatLeadsNowhereIsLeftToTheIndexRule() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()V").code(new byte[]{(byte) 0xb7, (byte) 0x7f, (byte) 0xff, (byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(51, 0)), List.of(), "the validity of the index is the rule S-06, not V-12");
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-12");
    }
}
