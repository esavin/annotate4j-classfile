package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-08: the flags of a method of an interface. In a class file whose version number
 * is less than 52.0, each method of an interface must have its {@code ACC_PUBLIC} and
 * {@code ACC_ABSTRACT} flags set; in a class file whose version number is 52.0 or above,
 * each method must have exactly one of its {@code ACC_PUBLIC} and {@code ACC_PRIVATE}
 * flags set. In every version the methods of an interface may have any of the flags of
 * table 4.6-A set except {@code ACC_PROTECTED}, {@code ACC_FINAL},
 * {@code ACC_SYNCHRONIZED} and {@code ACC_NATIVE} (the JVM specification, section 4.6).
 * A class or interface initialization method is exempt from these rules about legal
 * combinations of flags.
 *
 * @author Eugene Savin
 */
public class InterfaceMethodFlagsRuleTest {

    private static final int ACC_PUBLIC = 0x0001;
    private static final int ACC_PRIVATE = 0x0002;
    private static final int ACC_PROTECTED = 0x0004;
    private static final int ACC_FINAL = 0x0010;
    private static final int ACC_SYNCHRONIZED = 0x0020;
    private static final int ACC_NATIVE = 0x0100;
    private static final int ACC_ABSTRACT = 0x0400;
    private static final int ACC_INTERFACE = 0x0200;
    private static final int ACC_STATIC = 0x0008;

    /** Interfaces as javac writes them: abstract, default, static and private methods, and an initializer. */
    private static final String VIEW = ""
            + "public interface View {\n"
            + "    String name();\n"
            + "    default String greeting() { return \"hello \" + name(); }\n"
            + "    static String version() { return \"1\"; }\n"
            + "}\n";

    private static final String PRIVATE_METHOD = ""
            + "public interface Helper {\n"
            + "    default String greeting() { return helper(); }\n"
            + "    private String helper() { return \"hello\"; }\n"
            + "}\n";

    private static final String INITIALIZED = ""
            + "public interface Constants {\n"
            + "    int ANSWER = new java.util.Random(42).nextInt();\n"
            + "}\n";

    @Test
    public void testCompiledInterfacesAreNotReported() throws Exception {
        byte[] view8 = ClassFileFixtures.compile("View", VIEW, "--release", "8");
        Assert.assertEquals(violationsFor(view8), List.of(), "52.0: public abstract, default and static methods");
        byte[] helper = ClassFileFixtures.compile("Helper", PRIVATE_METHOD, "--release", "11");
        Assert.assertEquals(violationsFor(helper), List.of(), "55.0: a private method of an interface");
        byte[] constants = ClassFileFixtures.compile("Constants", INITIALIZED, "--release", "8");
        Assert.assertEquals(violationsFor(constants), List.of(),
                "the <clinit> of an interface is exempt from the rules about legal combinations of flags");
    }

    @Test
    public void testADefaultMethodInAFileBelow520() throws Exception {
        // a default method downgraded to 51.0: not ACC_ABSTRACT, and that every method of an interface had to be
        byte[] view8 = ClassFileFixtures.compile("View", VIEW, "--release", "8");
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(view8, 51, 0));
        Assert.assertEquals(violations.size(), 2, "greeting() and version() are not abstract: " + violations);
        for (Violation violation : violations) {
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertTrue(violation.message().contains("ACC_PUBLIC"), violation.message());
            Assert.assertTrue(violation.message().contains("ACC_ABSTRACT"), violation.message());
            Assert.assertTrue(violation.message().contains("52.0"), violation.message());
        }
    }

    @Test
    public void testTheFlagsOfAnInterfaceMethodBelow520() throws Exception {
        Assert.assertEquals(violationsFor(iface(ACC_PUBLIC | ACC_ABSTRACT, 50, 0)), List.of(), "public abstract: 50.0");
        Assert.assertEquals(violationsFor(iface(ACC_PUBLIC | ACC_ABSTRACT, 51, 0)), List.of(), "51.0");
        assertOne(violationsFor(iface(ACC_ABSTRACT, 50, 0)), "ACC_PUBLIC");
        assertOne(violationsFor(iface(ACC_PUBLIC, 50, 0)), "ACC_ABSTRACT");
        assertOne(violationsFor(iface(0, 51, 0)), "ACC_PUBLIC");
    }

    @Test
    public void testTheFlagsOfAnInterfaceMethodFrom520() throws Exception {
        Assert.assertEquals(violationsFor(iface(ACC_PUBLIC, 52, 0)), List.of(), "public: 52.0");
        Assert.assertEquals(violationsFor(iface(ACC_PRIVATE, 52, 0)), List.of(), "private: 52.0");
        Assert.assertEquals(violationsFor(iface(ACC_PRIVATE, 69, 0)), List.of(), "private: 69.0");
        for (int major : new int[]{52, 69}) {
            assertOne(violationsFor(iface(ACC_PUBLIC | ACC_PRIVATE, major, 0)), "exactly one");
            assertOne(violationsFor(iface(ACC_ABSTRACT, major, 0)), "exactly one");
            assertOne(violationsFor(iface(0, major, 0)), "exactly one");
        }
    }

    @Test
    public void testTheFlagsAnInterfaceMethodMustNotHave() throws Exception {
        // ACC_PROTECTED, ACC_FINAL, ACC_SYNCHRONIZED and ACC_NATIVE are forbidden in every version; the rest of the
        // flags is what the version demands, so that only the forbidden flag is reported
        for (int major : new int[]{50, 51, 52, 69}) {
            int required = major < 52 ? ACC_PUBLIC | ACC_ABSTRACT : ACC_PUBLIC;
            assertOne(violationsFor(iface(required | ACC_PROTECTED, major, 0)), "ACC_PROTECTED");
            assertOne(violationsFor(iface(required | ACC_FINAL, major, 0)), "ACC_FINAL");
            assertOne(violationsFor(iface(required | ACC_SYNCHRONIZED, major, 0)), "ACC_SYNCHRONIZED");
            assertOne(violationsFor(iface(required | ACC_NATIVE, major, 0)), "ACC_NATIVE");
        }
    }

    @Test
    public void testTheClinitOfAnInterfaceIsExempt() throws Exception {
        for (int major : new int[]{50, 51, 52, 69}) {
            ClassFileBuilder builder = interfaceBuilder();
            builder.method(ACC_STATIC, "<clinit>", "()V").code(new byte[]{(byte) 0xb1});
            Assert.assertEquals(violationsFor(builder.build(major, 0)), List.of(), "<clinit> of an interface: " + major + ".0");
        }
    }

    @Test
    public void testTheMethodsOfAClassAreNotReported() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0, "run", "()V").code(new byte[]{(byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "a package-private method of a class");
    }

    private static void assertOne(List<Violation> violations, String clause) {
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "method #1 «m» ()");
        Assert.assertTrue(violation.message().contains(clause), "the message names " + clause + ": " + violation.message());
        Assert.assertTrue(violation.message().contains("4.6"), "the section of the specification: " + violation.message());
    }

    /** A class file of an interface with one method {@code m()V} with the given flags. */
    private static byte[] iface(int methodFlags, int major, int minor) throws Exception {
        ClassFileBuilder builder = interfaceBuilder();
        builder.method(methodFlags, "m", "()V").code(new byte[]{(byte) 0xb1});
        return builder.build(major, minor);
    }

    private static ClassFileBuilder interfaceBuilder() {
        return new ClassFileBuilder().accessFlags(0x0001 | ACC_INTERFACE | ACC_ABSTRACT);
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-08");
    }
}
