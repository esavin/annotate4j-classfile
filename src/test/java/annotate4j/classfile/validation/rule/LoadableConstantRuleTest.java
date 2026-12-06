package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-10: the operand of an {@code ldc} or {@code ldc_w} instruction must address a
 * loadable constant of the version of the file — {@code CONSTANT_Integer},
 * {@code CONSTANT_Float} and {@code CONSTANT_String} always, {@code CONSTANT_Class}
 * from 49.0, {@code CONSTANT_MethodHandle} and {@code CONSTANT_MethodType} from 51.0,
 * {@code CONSTANT_Dynamic} from 55.0 — and not a {@code CONSTANT_Long},
 * {@code CONSTANT_Double} or a {@code CONSTANT_Dynamic} with the descriptor
 * {@code J} or {@code D}. The operand of {@code ldc2_w} must address a
 * {@code CONSTANT_Long}, a {@code CONSTANT_Double} or such a {@code CONSTANT_Dynamic}
 * (the JVM specification, section 4.9.1 and table 4.4-C).
 *
 * @author Eugene Savin
 */
public class LoadableConstantRuleTest {

    private static final String CONSTANTS = ""
            + "public class Constants {\n"
            + "    public static String greeting() { return \"hello\"; }\n"
            + "    public static int answer() { return 123456; }\n"
            + "    public static float half() { return 0.5f; }\n"
            + "    public static long big() { return 123456789012345L; }\n"
            + "    public static double ratio() { return 0.25d; }\n"
            + "    public static Class<?> type() { return String.class; }\n"
            + "}\n";

    @Test
    public void testCompiledConstantsAreNotReported() throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Constants", CONSTANTS, "--release", "8");
        Assert.assertEquals(violationsFor(classFile), List.of(), "52.0: ldc of a String, an Integer, a Float and a Class, ldc2_w of a Long and a Double");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(classFile, 49, 0)), List.of(),
                "49.0: CONSTANT_Class is loadable from 49.0 on");
    }

    @Test
    public void testTheClassLiteralInAFileBelow490() throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Constants", CONSTANTS, "--release", "8");
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(classFile, 48, 0));
        Assert.assertEquals(violations.size(), 1, "only the ldc of the CONSTANT_Class: " + violations);
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertTrue(violation.location().startsWith("method #") && violation.location().contains("«type» () / attribute «Code» / code["),
                "the address of the instruction: " + violation.location());
        Assert.assertTrue(violation.message().contains("CONSTANT_Class"), violation.message());
        Assert.assertTrue(violation.message().contains("49.0"), "the version the constant became loadable in: " + violation.message());
        Assert.assertTrue(violation.message().contains("48.0"), "the version of the file: " + violation.message());
    }

    @Test
    public void testTheVersionsOfTheLoadableConstants() throws Exception {
        // one method per kind of constant; each constant is loadable from its version of table 4.4-C on
        ClassFileBuilder builder = new ClassFileBuilder();
        int string = builder.string(builder.utf8("hello"));
        int integer = builder.constant(3, 42);
        int floatConstant = builder.constant(4, Float.floatToRawIntBits(0.5f));
        int aClass = builder.classEntry(builder.utf8("sample/Other"));
        int methodRef = builder.reference(10, aClass, builder.nameAndType(builder.utf8("toString"), builder.utf8("()Ljava/lang/String;")));
        int methodHandle = builder.methodHandle(5, methodRef);
        int methodType = builder.methodType(builder.utf8("()V"));
        int dynamic = builder.dynamic(17, 0, builder.nameAndType(builder.utf8("D"), builder.utf8("I")));
        builder.method(0x0009, "m", "()V").code(new byte[]{
                (byte) 0x13, (byte) (string >>> 8), (byte) string,
                (byte) 0x13, (byte) (integer >>> 8), (byte) integer,
                (byte) 0x13, (byte) (floatConstant >>> 8), (byte) floatConstant,
                (byte) 0x13, (byte) (aClass >>> 8), (byte) aClass,
                (byte) 0x13, (byte) (methodHandle >>> 8), (byte) methodHandle,
                (byte) 0x13, (byte) (methodType >>> 8), (byte) methodType,
                (byte) 0x13, (byte) (dynamic >>> 8), (byte) dynamic,
                (byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(48, 0)).size(), 4, "Class, MethodHandle, MethodType and Dynamic are not loadable in 48.0");
        Assert.assertEquals(violationsFor(builder.build(49, 0)).size(), 3, "MethodHandle, MethodType and Dynamic are not loadable in 49.0");
        Assert.assertEquals(violationsFor(builder.build(50, 0)).size(), 3, "50.0");
        Assert.assertEquals(violationsFor(builder.build(51, 0)).size(), 1, "Dynamic is not loadable in 51.0");
        Assert.assertEquals(violationsFor(builder.build(54, 0)).size(), 1, "54.0");
        Assert.assertEquals(violationsFor(builder.build(55, 0)), List.of(), "55.0 loades every kind");
        List<Violation> violations = violationsFor(builder.build(50, 0));
        for (Violation violation : violations) {
            Assert.assertTrue(violation.message().contains("table 4.4-C"), violation.message());
        }
    }

    @Test
    public void testLongAndDoubleAreNotLoadedWithLdc() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int longConstant = builder.wideConstant(5, 1L);
        int doubleConstant = builder.wideConstant(6, Double.doubleToRawLongBits(0.5));
        builder.method(0x0009, "m", "()V").code(new byte[]{
                (byte) 0x13, (byte) (longConstant >>> 8), (byte) longConstant,
                (byte) 0x13, (byte) (doubleConstant >>> 8), (byte) doubleConstant,
                (byte) 0xb1});
        for (int major : new int[]{48, 55, 69}) {
            List<Violation> violations = violationsFor(builder.build(major, 0));
            Assert.assertEquals(violations.size(), 2, major + ".0: " + violations);
            for (Violation violation : violations) {
                Assert.assertTrue(violation.message().contains("ldc2_w"), "the instruction for a Long or a Double: " + violation.message());
            }
        }
    }

    @Test
    public void testAConstantThatIsNotLoadableAtAll() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int utf8 = builder.utf8("not a constant");
        int methodRef = builder.reference(10, builder.classEntry(builder.utf8("sample/Other")),
                builder.nameAndType(builder.utf8("toString"), builder.utf8("()Ljava/lang/String;")));
        builder.method(0x0009, "m", "()V").code(new byte[]{
                (byte) 0x12, (byte) utf8,
                (byte) 0x13, (byte) (methodRef >>> 8), (byte) methodRef,
                (byte) 0xb1});
        List<Violation> violations = violationsFor(builder.build(69, 0));
        Assert.assertEquals(violations.size(), 2, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).message().contains("CONSTANT_Utf8_info"), violations.get(0).message());
        Assert.assertTrue(violations.get(0).message().contains("loadable"), violations.get(0).message());
        Assert.assertTrue(violations.get(1).message().contains("CONSTANT_Methodref_info"), violations.get(1).message());
    }

    @Test
    public void testLdc2w() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int longConstant = builder.wideConstant(5, 1L);
        int doubleConstant = builder.wideConstant(6, Double.doubleToRawLongBits(0.5));
        int dynamicLong = builder.dynamic(17, 0, builder.nameAndType(builder.utf8("DL"), builder.utf8("J")));
        int dynamicInt = builder.dynamic(17, 0, builder.nameAndType(builder.utf8("DI"), builder.utf8("I")));
        int integer = builder.constant(3, 42);
        builder.method(0x0009, "m", "()V").code(new byte[]{
                (byte) 0x14, (byte) (longConstant >>> 8), (byte) longConstant,
                (byte) 0x14, (byte) (doubleConstant >>> 8), (byte) doubleConstant,
                (byte) 0x14, (byte) (dynamicLong >>> 8), (byte) dynamicLong,
                (byte) 0x14, (byte) (dynamicInt >>> 8), (byte) dynamicInt,
                (byte) 0x14, (byte) (integer >>> 8), (byte) integer,
                (byte) 0xb1});
        List<Violation> violations = violationsFor(builder.build(55, 0));
        Assert.assertEquals(violations.size(), 2, "a Dynamic with the descriptor I and an Integer are no operands of ldc2_w: " + violations);
        Assert.assertTrue(violations.get(0).message().contains("CONSTANT_Dynamic"), violations.get(0).message());
        Assert.assertTrue(violations.get(1).message().contains("CONSTANT_Integer"), violations.get(1).message());
        Assert.assertEquals(violationsFor(builder.build(54, 0)).size(), 3, "a Dynamic is no operand at all below 55.0");
        Assert.assertEquals(violationsFor(builder.build(48, 0)).size(), 3, "48.0");
    }

    @Test
    public void testADynamicLongIsNotLoadedWithLdc() throws Exception {
        // section 4.9.1: the operand of ldc must not be a CONSTANT_Dynamic with the descriptor J or D
        ClassFileBuilder builder = new ClassFileBuilder();
        int dynamicLong = builder.dynamic(17, 0, builder.nameAndType(builder.utf8("DL"), builder.utf8("J")));
        int dynamicInt = builder.dynamic(17, 0, builder.nameAndType(builder.utf8("DI"), builder.utf8("I")));
        builder.method(0x0009, "m", "()V").code(new byte[]{
                (byte) 0x13, (byte) (dynamicLong >>> 8), (byte) dynamicLong,
                (byte) 0x13, (byte) (dynamicInt >>> 8), (byte) dynamicInt,
                (byte) 0xb1});
        List<Violation> violations = violationsFor(builder.build(55, 0));
        Assert.assertEquals(violations.size(), 1, "only the Dynamic with the descriptor J: " + violations);
        Assert.assertTrue(violations.get(0).message().contains("ldc2_w"), violations.get(0).message());
    }

    @Test
    public void testAnOperandThatLeadsNowhereIsLeftToTheIndexRule() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()V").code(new byte[]{(byte) 0x13, (byte) 0x7f, (byte) 0xff, (byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "the validity of the index is the rule S-06, not V-10");
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-10");
    }
}
