package annotate4j.classfile.version;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.TreeMap;

/**
 * The version of a class file format is the pair {@code major_version.minor_version} of the
 * {@code ClassFile} structure (JVMS 25, section 4.1): {@code 52.0} for a class compiled for
 * Java 8, {@code 58.65535} for a preview class file of Java 14. The model keeps both items as
 * a {@code short}, so a minor version of 65535 is the negative {@code -1} there. A structure
 * that appeared after 45.3 is defined in a file when the file is at least as old as the
 * structure, or — for a preview class file — when the structure is one of the next two
 * releases.
 *
 * @author Eugene Savin
 */
public class ClassFileVersionTest {

    private static final String SOURCE = ""
            + "public class VersionSample {\n"
            + "    public static void main(String[] args) { System.out.println(\"version\"); }\n"
            + "}\n";

    /**
     * {@code annotate4j.classfile.version.ClassFileVersion}, addressed by name: the test was
     * written before the type existed and keeps compiling against the code without it.
     */
    private static final String CLASS_FILE_VERSION = "annotate4j.classfile.version.ClassFileVersion";

    @Test
    public void testTheOrderIsMajorThenMinor() throws Exception {
        Object[] ascending = {version(45, 3), version(48, 0), version(52, 0), version(58, 0), version(58, 1),
                version(58, 65535), version(59, 0), version(59, 65535), version(60, 0), version(69, 0),
                version(69, 65535)};
        for (int i = 0; i < ascending.length; i++) {
            for (int j = i + 1; j < ascending.length; j++) {
                Assert.assertTrue(compareTo(ascending[i], ascending[j]) < 0, ascending[i] + " < " + ascending[j]);
                Assert.assertTrue(compareTo(ascending[j], ascending[i]) > 0, ascending[j] + " > " + ascending[i]);
                Assert.assertNotEquals(ascending[i], ascending[j], "different versions are not equal");
            }
            int major = (Integer) call(ascending[i], "major");
            int minor = (Integer) call(ascending[i], "minor");
            Object twin = version(major, minor);
            Assert.assertEquals(ascending[i], twin, ascending[i] + " equals its twin");
            Assert.assertEquals(compareTo(ascending[i], twin), 0, ascending[i] + " compares equal to its twin");
        }
        Assert.assertTrue(compareTo(version(58, 0), version(58, 65535)) < 0, "58.0 < 58.65535");
        Assert.assertTrue(compareTo(version(58, 65535), version(59, 0)) < 0, "58.65535 < 59.0");
    }

    @Test
    public void testThereIsAConstantPerSupportedRelease() throws Exception {
        // 48.0 (Java 1.4) through 69.0 (Java 25) is twenty-two releases, each major exactly once
        TreeMap<Integer, String> names = new TreeMap<Integer, String>();
        for (Field field : versionType().getFields()) {
            if (field.getType() == versionType()) {
                Object constant = field.get(null);
                names.put((Integer) call(constant, "major"), field.getName());
                Assert.assertEquals(call(constant, "minor"), 0, field.getName() + " is a final release");
            }
        }
        Assert.assertEquals(names.size(), 22, "one constant per supported release: " + names);
        Assert.assertEquals(names.firstKey(), 48, "the supported range starts at 48.0");
        Assert.assertEquals(names.get(48), "JAVA_1_4");
        Assert.assertEquals(names.get(49), "JAVA_5");
        Assert.assertEquals(names.get(52), "JAVA_8");
        Assert.assertEquals(names.get(55), "JAVA_11");
        Assert.assertEquals(names.get(61), "JAVA_17");
        Assert.assertEquals(names.lastKey(), 69, "the supported range ends at 69.0");
        Assert.assertEquals(names.get(69), "JAVA_25");
    }

    @Test
    public void testToString() throws Exception {
        Assert.assertEquals(version(52, 0).toString(), "52.0");
        Assert.assertEquals(version(58, 65535).toString(), "58.65535");
        Assert.assertEquals(version(45, 3).toString(), "45.3");
        Assert.assertEquals(version(56, 1).toString(), "56.1");
    }

    @Test
    public void testIsPreview() throws Exception {
        Assert.assertTrue(isPreview(version(58, 65535)), "58.65535 is a preview class file of Java 14");
        Assert.assertTrue(isPreview(version(69, 65535)), "69.65535 is a preview class file of Java 25");
        Assert.assertFalse(isPreview(version(58, 0)), "58.0 is the final class file format of Java 14");
        Assert.assertFalse(isPreview(version(58, 1)), "only 65535 marks a preview class file");
        Assert.assertFalse(isPreview(version(69, 0)));
    }

    @Test
    public void testIsSupported() throws Exception {
        for (int major = 48; major <= 69; major++) {
            Assert.assertTrue(isSupported(version(major, 0)), major + ".0 is supported");
        }
        Assert.assertFalse(isSupported(version(47, 0)), "below 48.0 the model gives no guarantees");
        Assert.assertFalse(isSupported(version(45, 3)));
        Assert.assertFalse(isSupported(version(45, 65535)));
        Assert.assertFalse(isSupported(version(70, 0)), "above 69.0 is newer than the specification");
        Assert.assertFalse(isSupported(version(65535, 65535)));
    }

    @Test
    public void testTheSupportedRangeIncludesThePreviewClassFilesOfItsReleases() throws Exception {
        // the corpus of plan task 4.1 has the preview class files 58.65535, 59.65535, 60.65535,
        // 65.65535 and 69.65535: a preview class file is read and written like the final one
        Assert.assertTrue(isSupported(version(58, 65535)));
        Assert.assertTrue(isSupported(version(65, 65535)));
        Assert.assertTrue(isSupported(version(69, 65535)));
        Assert.assertFalse(isSupported(version(70, 65535)));
    }

    @Test
    public void testTheVersionOfAClassCompiledForJava8() throws Exception {
        ClassFile classFile = ClassFileFixtures.load(ClassFileFixtures.compile("VersionSample", SOURCE, "--release", "8"));
        Object version = versionOf(classFile);
        Assert.assertEquals(call(version, "major"), 52);
        Assert.assertEquals(call(version, "minor"), 0);
        Assert.assertEquals(version.toString(), "52.0");
        Assert.assertEquals(version, constant("JAVA_8"));
        Assert.assertFalse(isPreview(version));
    }

    @Test
    public void testTheVersionOfAClassCompiledByTheRunningJdk() throws Exception {
        // without --release javac compiles for the platform it belongs to
        int feature = Runtime.version().feature();
        ClassFile classFile = ClassFileFixtures.load(ClassFileFixtures.compile("VersionSample", SOURCE));
        Object version = versionOf(classFile);
        Assert.assertEquals(call(version, "major"), feature + 44, "the major version of Java " + feature);
        Assert.assertEquals(call(version, "minor"), 0);
        Assert.assertEquals(version.toString(), (feature + 44) + ".0");
        if (feature + 44 > 69) {
            throw new SkipException("the running JDK is newer than the specification the model is built from");
        }
        Assert.assertEquals(version, constant("JAVA_" + feature));
    }

    @Test
    public void testAPreviewClassFileCompiledByTheRunningJdk() throws Exception {
        // a preview feature of the running release makes the file <major>.65535
        int feature = Runtime.version().feature();
        ClassFile classFile = ClassFileFixtures.load(ClassFileFixtures.compile("PreviewSample", previewSource(feature),
                "--release", Integer.toString(feature), "--enable-preview"));
        Assert.assertEquals(classFile.getMinorVersion(), (short) -1, "the preview class file of Java " + feature);
        Object version = versionOf(classFile);
        Assert.assertEquals(version.toString(), (feature + 44) + ".65535");
        Assert.assertTrue(isPreview(version));
    }

    @Test
    public void testANegativeShortIsReadAsTheUnsignedValue() throws Exception {
        // a hand-built stream with minor_version FFFF and major_version FFFB: the model reads
        // both into a short as -1 and -5, the version is 65531.65535
        ClassFile classFile = ClassFileFixtures.load(ClassFileFixtures.minimalClassFile(65531, 65535));
        Assert.assertEquals(classFile.getMinorVersion(), (short) -1, "the model keeps u2 in a short");
        Assert.assertEquals(classFile.getMajorVersion(), (short) -5);
        Object version = versionOf(classFile);
        Assert.assertEquals(call(version, "minor"), 65535);
        Assert.assertEquals(call(version, "major"), 65531);
        Assert.assertEquals(version.toString(), "65531.65535");
        Assert.assertTrue(isPreview(version));

        // the same through the setters: minor = -1 stored in a short is 65535
        ClassFile handBuilt = new ClassFile();
        handBuilt.setMinorVersion((short) -1);
        handBuilt.setMajorVersion((short) 58);
        Object ofHandBuilt = versionOf(handBuilt);
        Assert.assertEquals(ofHandBuilt.toString(), "58.65535");
        Assert.assertEquals(ofHandBuilt, version(58, 65535));
    }

    @Test
    public void testAVersionOutsideTheRangeOfU2IsRejected() throws Exception {
        // the items are u2: a version is made of the same range, or not at all
        assertRejected(65536, 0);
        assertRejected(-1, 0);
        assertRejected(48, 65536);
        assertRejected(48, -1);
    }

    @Test
    public void testAStructureIsDefinedInAFileOfItsReleaseOrLater() throws Exception {
        // Record is first defined in 60.0 (table 4.7-B), CONSTANT_Dynamic in 55.0 (table 4.4-B)
        Assert.assertFalse(defines(version(59, 0), version(60, 0)), "59.0 predates Record");
        Assert.assertTrue(defines(version(60, 0), version(60, 0)), "the release of the structure itself");
        Assert.assertTrue(defines(version(61, 0), version(60, 0)));
        Assert.assertTrue(defines(version(69, 65535), version(60, 0)));
        Assert.assertFalse(defines(version(54, 0), version(55, 0)), "54.0 predates CONSTANT_Dynamic");
        Assert.assertTrue(defines(version(55, 0), version(55, 0)));
        Assert.assertTrue(defines(version(52, 0), version(45, 3)), "everything of 45.3 is defined everywhere");
        Assert.assertFalse(defines(version(47, 0), version(48, 0)));
    }

    @Test
    public void testAPreviewClassFileDefinesTheStructuresOfTheNextTwoReleases() throws Exception {
        // decision D7 of the plan, as the corpus research of the real preview class files of the JDK 14, 15 and 16 compilers
        // corrected it: Record is final in 60.0 and was preview in 58.65535 and 59.65535, PermittedSubclasses is final in
        // 61.0 and was preview in 59.65535 and 60.65535 — a preview feature was seen up to two releases before it is final
        int record = 60;
        Assert.assertTrue(defines(version(58, 65535), version(record, 0)), "Record in 58.65535: two releases early");
        Assert.assertTrue(defines(version(59, 65535), version(record, 0)), "Record in 59.65535: the release before");
        Assert.assertFalse(defines(version(57, 65535), version(record, 0)), "three releases early: records were not previewed in Java 13");
        Assert.assertFalse(defines(version(56, 65535), version(record, 0)));
        Assert.assertFalse(defines(version(58, 0), version(record, 0)), "the final 58.0 does not define it");
        Assert.assertFalse(defines(version(59, 0), version(record, 0)), "the final 59.0 does not define it");
        Assert.assertFalse(defines(version(58, 1), version(record, 0)), "only minor 65535 is a preview class file");
        Assert.assertFalse(defines(version(55, 65535), version(record, 0)),
                "below major 56 a minor of 65535 is no preview class file (section 4.1)");
        Assert.assertFalse(defines(version(45, 65535), version(record, 0)));
        int permittedSubclasses = 61;
        Assert.assertTrue(defines(version(59, 65535), version(permittedSubclasses, 0)),
                "PermittedSubclasses in 59.65535: two releases early");
        Assert.assertTrue(defines(version(60, 65535), version(permittedSubclasses, 0)),
                "PermittedSubclasses in 60.65535: the release before");
        Assert.assertFalse(defines(version(58, 65535), version(permittedSubclasses, 0)),
                "three releases early: sealed classes were not previewed in Java 14");
        Assert.assertFalse(defines(version(60, 0), version(permittedSubclasses, 0)), "the final 60.0");
        // the window is two releases: a preview class file defines its own release and the next two, nothing beyond
        Assert.assertTrue(defines(version(56, 65535), version(56, 0)), "a preview class file defines its own release");
        Assert.assertTrue(defines(version(56, 65535), version(56, 65535)));
        Assert.assertTrue(defines(version(56, 65535), version(58, 0)), "the second release after it");
        Assert.assertFalse(defines(version(56, 65535), version(59, 0)), "the third release after it");
    }

    /**
     * A source that uses a preview feature of the given release: a primitive type in an
     * {@code instanceof} pattern from Java 23 on, a string template in Java 21 and 22.
     */
    private static String previewSource(int feature) {
        if (feature >= 23) {
            return ""
                    + "public class PreviewSample {\n"
                    + "    public static String describe(Object o) {\n"
                    + "        if (o instanceof int i) { return \"int \" + i; }\n"
                    + "        return \"other\";\n"
                    + "    }\n"
                    + "}\n";
        }
        return ""
                + "public class PreviewSample {\n"
                + "    public static String describe(Object o) {\n"
                + "        int i = 1;\n"
                + "        return \"int \\{i}\";\n"
                + "    }\n"
                + "}\n";
    }

    private static void assertRejected(int major, int minor) throws Exception {
        try {
            version(major, minor);
            Assert.fail(major + "." + minor + " is not a version of the class file format: the items are u2");
        } catch (InvocationTargetException e) {
            Assert.assertTrue(e.getCause() instanceof IllegalArgumentException, String.valueOf(e.getCause()));
        }
    }

    /** The version type; fails the test when the project has none. */
    private static Class<?> versionType() {
        try {
            return Class.forName(CLASS_FILE_VERSION);
        } catch (ClassNotFoundException e) {
            Assert.fail("there is no " + CLASS_FILE_VERSION + " to read the version of a class file from (plan task 3.1)");
            return null;
        }
    }

    private static Object version(int major, int minor) throws Exception {
        return versionType().getConstructor(int.class, int.class).newInstance(major, minor);
    }

    private static Object constant(String name) throws Exception {
        return versionType().getField(name).get(null);
    }

    private static Object versionOf(ClassFile classFile) throws Exception {
        return versionType().getMethod("of", ClassFile.class).invoke(null, classFile);
    }

    private static int compareTo(Object version, Object other) throws Exception {
        return (Integer) call(version, "compareTo", other);
    }

    private static boolean isPreview(Object version) throws Exception {
        return (Boolean) call(version, "isPreview");
    }

    private static boolean isSupported(Object version) throws Exception {
        return (Boolean) call(version, "isSupported");
    }

    private static boolean defines(Object version, Object since) throws Exception {
        return (Boolean) call(version, "defines", since);
    }

    /**
     * Calls the method of the given name that takes {@code arguments}: found by name and by
     * the types of the arguments, so that an overload for another type is not picked.
     */
    private static Object call(Object target, String method, Object... arguments) throws Exception {
        for (Method candidate : target.getClass().getMethods()) {
            if (candidate.getName().equals(method) && candidate.getParameterCount() == arguments.length
                    && takes(candidate.getParameterTypes(), arguments)) {
                return candidate.invoke(target, arguments);
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + method);
    }

    private static boolean takes(Class<?>[] types, Object[] arguments) {
        for (int i = 0; i < types.length; i++) {
            if (arguments[i] != null && !types[i].isInstance(arguments[i])) {
                return false;
            }
        }
        return true;
    }
}
