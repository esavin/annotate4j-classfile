package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-01: the major version of the file is one the project supports, 48.0 through 69.0
 * (JVMS 25, section 4.1: a virtual machine of Java SE 25 supports the major versions 45
 * through 69). Below 48.0 the model reads the file without guarantee — those versions are
 * not covered by the tests of the project; above 69.0 the file is newer than the
 * specification the model is built from. Either is a warning, never an error: the model
 * reads the file all the same.
 *
 * @author Eugene Savin
 */
public class MajorVersionRangeRuleTest {

    private static final String SOURCE = ""
            + "public class Versioned {\n"
            + "    public static void main(String[] args) { System.out.println(\"version\"); }\n"
            + "}\n";

    private static byte[] classFile;

    @BeforeClass
    public void compileTheClassFile() throws Exception {
        classFile = ClassFileFixtures.compile("Versioned", SOURCE, "--release", "8");
    }

    @Test
    public void testAClassFileOfASupportedVersionHasNoViolation() throws Exception {
        for (int major = 48; major <= 69; major++) {
            Assert.assertEquals(ClassFileFixtures.ofRule(ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, major, 0)), "V-01"),
                    List.of(), major + ".0 is supported");
        }
    }

    @Test
    public void testAPreviewClassFileOfASupportedReleaseHasNoViolation() throws Exception {
        for (int major = 56; major <= 69; major++) {
            Assert.assertEquals(ClassFileFixtures.ofRule(ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, major, 65535)), "V-01"),
                    List.of(), major + ".65535 is a preview class file of a supported release");
        }
    }

    @Test
    public void testAMajorVersionBelow48IsAWarning() throws Exception {
        for (int major : new int[]{0, 45, 46, 47}) {
            List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, major, 0)), "V-01");
            Assert.assertEquals(violations.size(), 1, "one warning for " + major + ".0: " + violations);
            Assert.assertEquals(violations.get(0).severity(), Violation.Severity.WARNING, "the model reads the file, the guarantee is what is missing");
            Assert.assertEquals(violations.get(0).location(), "class", "the version is an item of the class file");
            String message = violations.get(0).message();
            Assert.assertTrue(message.contains("major_version " + major), message);
            Assert.assertTrue(message.contains("not covered by the project's tests"), message);
            Assert.assertTrue(message.contains("48.0"), message);
        }
    }

    @Test
    public void testAMajorVersionAbove69IsAWarning() throws Exception {
        for (int major : new int[]{70, 71, 65535}) {
            List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, major, 0)), "V-01");
            Assert.assertEquals(violations.size(), 1, "one warning for " + major + ".0: " + violations);
            Assert.assertEquals(violations.get(0).severity(), Violation.Severity.WARNING);
            Assert.assertEquals(violations.get(0).location(), "class");
            String message = violations.get(0).message();
            Assert.assertTrue(message.contains("major_version " + major), message);
            Assert.assertTrue(message.contains("newer than the specification the model is built from"), message);
            Assert.assertTrue(message.contains("69.0"), message);
        }
    }

    @Test
    public void testOnlyTheMajorVersionDecides() throws Exception {
        // a minor version outside the supported range is no concern of this rule
        Assert.assertEquals(ClassFileFixtures.ofRule(ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, 52, 65535)), "V-01"), List.of());
        Assert.assertEquals(ClassFileFixtures.ofRule(ClassFileFixtures.validate(ClassFileFixtures.withVersion(classFile, 47, 65535)), "V-01").size(), 1);
    }

    @Test
    public void testAClassFileOfTheRunningJdkIsValidated() throws Exception {
        // the model is built from the specification of Java SE 25: on a newer JDK its own class files are newer than that
        int feature = Runtime.version().feature();
        byte[] own = ClassFileFixtures.compile("Versioned", SOURCE);
        ClassFile loaded = ClassFileFixtures.load(own);
        List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(loaded), "V-01");
        if (feature + 44 <= 69) {
            Assert.assertEquals(violations, List.of(), "Java " + feature);
        } else {
            Assert.assertEquals(violations.size(), 1, "Java " + feature + " is newer than the specification");
        }
        Assert.assertEquals(loaded.getMajorVersion() & 0xFFFF, feature + 44);
    }

    @Test
    public void testABareModelHasTheOldestVersion() throws Exception {
        // a hand-built model that was never read from a file: major 0, minor 0
        List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(new ClassFile()), "V-01");
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).message().contains("major_version 0"), violations.get(0).message());
    }
}
