package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Rule V-09: the value {@code 0x0800} of the {@code access_flags} of a method is the
 * {@code ACC_STRICT} flag only in a class file whose major version is 46 through 60 (JVMS
 * 25, section 4.6); below 46 and above 60 it is unassigned, and a virtual machine ignores
 * it. A method of such a file with the bit set is a warning: the file is read, the
 * {@code strictfp} it stands for is not in effect.
 *
 * @author Eugene Savin
 */
public class AccStrictFlagRuleTest {

    /** Every method of a {@code strictfp} class is strictfp: javac sets 0x0800 on all of them for release 8. */
    private static final String STRICT = ""
            + "public strictfp class Strict {\n"
            + "    private double ratio(double a, double b) { return a / b; }\n"
            + "    public static double half(double x) { return x / 2; }\n"
            + "    public void nothing() { }\n"
            + "    public static void main(String[] args) { }\n"
            + "}\n";

    private static byte[] strict;
    private static byte[] notStrict;

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        strict = ClassFileFixtures.compile("Strict", STRICT, "--release", "8", "-Xlint:-options");
        // since Java 17 every floating-point expression is strict and javac ignores the keyword
        notStrict = ClassFileFixtures.compile("Strict", STRICT, "--release", "17", "-Xlint:-strictfp");
    }

    @Test
    public void testTheFlagInAClassFileOf46Through60IsNoViolation() throws Exception {
        for (int major = 46; major <= 60; major++) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(strict, major, 0)), List.of(), major + ".0");
        }
        Assert.assertEquals(violationsFor(strict), List.of(), "as compiled, for Java 8");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(strict, 60, 65535)), List.of(), "the preview class file of Java 16");
    }

    @Test
    public void testTheFlagInAClassFileAbove60IsAWarning() throws Exception {
        for (int major : new int[]{61, 65, 69}) {
            List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(strict, major, 0));
            ClassFile classFile = ClassFileFixtures.load(strict);
            Assert.assertEquals(violations.size(), classFile.getMethodList().size(), "one per method: " + violations);
            List<String> locations = new ArrayList<String>();
            for (Violation violation : violations) {
                Assert.assertEquals(violation.ruleId(), "V-09");
                Assert.assertEquals(violation.severity(), Violation.Severity.WARNING, "the specification ignores the bit, nothing rejects the file");
                locations.add(violation.location());
                String message = violation.message();
                Assert.assertTrue(message.contains("0x0800") && message.contains("ACC_STRICT"), message);
                Assert.assertTrue(message.contains("46") && message.contains("60"), "the range of the flag: " + message);
                Assert.assertTrue(message.contains(major + ".0"), "the version of the file: " + message);
                Assert.assertTrue(message.contains("4.6"), "the section of the specification: " + message);
            }
            Assert.assertTrue(locations.contains("method #" + (indexOf(classFile, "half") + 1) + " «half» (D)D"), String.valueOf(locations));
            Assert.assertTrue(locations.contains("method #" + (indexOf(classFile, "ratio") + 1) + " «ratio» (DD)D"), String.valueOf(locations));
            Assert.assertTrue(locations.contains("method #" + (indexOf(classFile, "nothing") + 1) + " «nothing» ()"), String.valueOf(locations));
        }
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(strict, 61, 65535)).size(), ClassFileFixtures.load(strict).getMethodList().size(),
                "the preview class file of Java 17");
    }

    @Test
    public void testTheFlagInAClassFileBelow46IsAWarning() throws Exception {
        for (int major : new int[]{45, 0}) {
            List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(strict, major, major == 45 ? 3 : 0));
            Assert.assertEquals(violations.size(), ClassFileFixtures.load(strict).getMethodList().size(), major + ": one per method: " + violations);
            for (Violation violation : violations) {
                Assert.assertEquals(violation.severity(), Violation.Severity.WARNING);
                Assert.assertTrue(violation.message().contains("below 46"), violation.message());
            }
        }
    }

    @Test
    public void testAMethodWithoutTheFlagIsNotReportedInAnyVersion() throws Exception {
        ClassFile classFile = ClassFileFixtures.load(notStrict);
        for (Method method : classFile.getMethodList()) {
            Assert.assertEquals(method.getAccessFlags() & 0x0800, 0, "javac of Java 17 does not set the flag: " + method);
        }
        for (int[] version : new int[][]{{45, 3}, {46, 0}, {52, 0}, {61, 0}, {69, 65535}}) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(notStrict, version[0], version[1])), List.of(),
                    version[0] + "." + version[1]);
        }
        // a class compiled for Java 8 without strictfp
        byte[] plain = ClassFileFixtures.compile("Plain", "public class Plain { public static double half(double x) { return x / 2; } }\n",
                "--release", "8", "-Xlint:-options");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(plain, 61, 0)), List.of());
    }

    @Test
    public void testAHandBuiltMethodWithTheFlag() throws Exception {
        // the model itself: a method with 0x0800 set, in a file of 61.0 and in a file of 46.0
        for (int[] versionAndViolations : new int[][]{{61, 1}, {46, 0}, {60, 0}, {45, 1}}) {
            ClassFile classFile = new ClassFile();
            classFile.setMajorVersion((short) versionAndViolations[0]);
            Method method = new Method();
            method.setAccessFlags((short) 0x0800);
            classFile.setMethodList(List.of(method));
            List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-09");
            Assert.assertEquals(violations.size(), versionAndViolations[1], "major " + versionAndViolations[0] + ": " + violations);
            if (!violations.isEmpty()) {
                Assert.assertEquals(violations.get(0).location(), "method #1", "a method without a name");
            }
        }
    }

    private static int indexOf(ClassFile classFile, String name) {
        for (int i = 0; i < classFile.getMethodList().size(); i++) {
            Method method = classFile.getMethodList().get(i);
            if (method.getConstantPoolList().get(method.getNameIndex() - 1).toString().equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException("no method " + name);
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-09");
    }
}
