package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-02: for a class file whose {@code major_version} is 56 or above, the
 * {@code minor_version} must be 0 or 65535 (JVMS 25, section 4.1) — 65535 marks a preview
 * class file. Below 56 the minor version may be any value.
 *
 * @author Eugene Savin
 */
public class MinorVersionRuleTest {

    private static final String SOURCE = ""
            + "public class Minored {\n"
            + "    public static void main(String[] args) { System.out.println(\"minor\"); }\n"
            + "}\n";

    private static byte[] classFile;

    @BeforeClass
    public void compileTheClassFile() throws Exception {
        classFile = ClassFileFixtures.compile("Minored", SOURCE, "--release", "8");
    }

    @Test
    public void testAMinorVersionOf0Or65535IsNoViolation() throws Exception {
        for (int major = 56; major <= 70; major++) {
            for (int minor : new int[]{0, 65535}) {
                assertNoViolation(major, minor);
            }
        }
    }

    @Test
    public void testAnyOtherMinorVersionOfMajor56OrAboveIsAnError() throws Exception {
        for (int major : new int[]{56, 57, 60, 65, 69}) {
            for (int minor : new int[]{1, 2, 32767, 32768, 65534}) {
                List<Violation> violations = ClassFileFixtures.ofRule(
                        ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, major, minor)), "V-02");
                Assert.assertEquals(violations.size(), 1, major + "." + minor + ": " + violations);
                Violation violation = violations.get(0);
                Assert.assertEquals(violation.severity(), Violation.Severity.ERROR, "a virtual machine of the specification rejects the file");
                Assert.assertEquals(violation.location(), "class", "the version is an item of the class file");
                String message = violation.message();
                Assert.assertTrue(message.contains("minor_version " + minor), message);
                Assert.assertTrue(message.contains("major_version " + major), message);
                Assert.assertTrue(message.contains("0 or 65535"), message);
                Assert.assertTrue(message.contains("4.1"), "the section of the specification: " + message);
            }
        }
    }

    @Test
    public void testAMajorVersionBelow56MayHaveAnyMinorVersion() throws Exception {
        // "For a class file whose major_version is between 45 and 55 inclusive, the minor_version may be any value."
        for (int major : new int[]{45, 46, 47, 48, 49, 50, 51, 52, 53, 54, 55}) {
            for (int minor : new int[]{0, 1, 2, 3, 6, 31, 32768, 65534, 65535}) {
                assertNoViolation(major, minor);
            }
        }
    }

    @Test
    public void testAPreviewClassFileCompiledByTheRunningJdkHasMinor65535() throws Exception {
        int feature = Runtime.version().feature();
        if (feature < 21 || feature + 44 > 69) {
            // the string template is a preview feature of Java 21 and 22, a primitive pattern in instanceof of 23 through 25
            return;
        }
        String source = feature >= 23
                ? "public class Previewed { public static String describe(Object o) { if (o instanceof int i) { return \"int \" + i; } return \"other\"; } }\n"
                : "public class Previewed { public static String describe(Object o) { int i = 1; return \"int \\{i}\"; } }\n";
        byte[] preview = ClassFileFixtures.compile("Previewed", source, "--release", Integer.toString(feature), "--enable-preview");
        Assert.assertEquals(ClassFileFixtures.load(preview).getMinorVersion(), (short) -1, "the preview class file of Java " + feature);
        assertNoViolation(preview);
    }

    private static void assertNoViolation(int major, int minor) throws Exception {
        assertNoViolation(ClassFileFixtures.withVersion(classFile, major, minor));
    }

    private static void assertNoViolation(byte[] bytes) throws Exception {
        Assert.assertEquals(ClassFileFixtures.ofRule(ClassFileFixtures.validate(bytes), "V-02"), List.of(),
                "no violation of V-02 for " + (ClassFileFixtures.u2(bytes, 6) & 0xFFFF) + "." + (ClassFileFixtures.u2(bytes, 4) & 0xFFFF));
    }
}
