package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.List;

/**
 * Rule V-15: if a class file has a version number that is 51.0 or above, and has an
 * {@code InnerClasses} attribute, then for all entries in the {@code classes} array of
 * the attribute the value of the {@code outer_class_info_index} item must be zero if
 * the value of the {@code inner_name_index} item is zero — the entry of an anonymous
 * class (the JVM specification, section 4.7.6).
 *
 * @author Eugene Savin
 */
public class InnerClassesOuterClassRuleTest {

    private static final String NESTED = ""
            + "public class Outer {\n"
            + "    public class Member { }\n"
            + "    public Object anonymous() { return new Object() { }; }\n"
            + "    public Class<?> local() { class Local { }\n"
            + "        return Local.class; }\n"
            + "}\n";

    @Test
    public void testCompiledNestedClassesAreNotReported() throws Exception {
        // a member class (name and outer), an anonymous class (neither), a local class (name, no outer)
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(java.util.Map.of("Outer.java", NESTED), "--release", "8");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(classes)) {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files::iterator) {
                if (file.toString().endsWith(".class")) {
                    Assert.assertEquals(violationsFor(java.nio.file.Files.readAllBytes(file)), List.of(), file.toString());
                }
            }
        }
    }

    @Test
    public void testAnAnonymousClassWithAnOuterClassFrom510() throws Exception {
        for (int major : new int[]{51, 52, 69}) {
            List<Violation> violations = violationsFor(innerClasses(major, 0, 0, true));
            Assert.assertEquals(violations.size(), 1, major + ".0: " + violations);
            Violation violation = violations.get(0);
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertEquals(violation.location(), "class / attribute «InnerClasses» / classes[0]");
            Assert.assertTrue(violation.message().contains("outer_class_info_index"), violation.message());
            Assert.assertTrue(violation.message().contains("inner_name_index"), violation.message());
            Assert.assertTrue(violation.message().contains("51.0"), violation.message());
            Assert.assertTrue(violation.message().contains(major + ".0"), "the version of the file: " + violation.message());
        }
    }

    @Test
    public void testAnAnonymousClassWithAnOuterClassBelow510() throws Exception {
        Assert.assertEquals(violationsFor(innerClasses(50, 0, 0, true)), List.of(),
                "the clause of section 4.7.6 is for 51.0 or above");
    }

    @Test
    public void testTheOtherCombinationsAreNotReported() throws Exception {
        for (int major : new int[]{50, 51, 69}) {
            Assert.assertEquals(violationsFor(innerClasses(major, 0, 0, false)), List.of(),
                    "a named member class with an outer class: " + major + ".0");
        }
        // an anonymous class without an outer class is the correct shape in every version
        ClassFileBuilder builder = new ClassFileBuilder();
        int inner = builder.classEntry(builder.utf8("sample/Outer$1"));
        builder.attribute("InnerClasses", innerClassesInfo(inner, 0, 0));
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "inner_name_index and outer_class_info_index are zero");
    }

    /**
     * A class file with one {@code InnerClasses} entry: an anonymous class — with
     * {@code inner_name_index} 0 — that names an outer class when {@code outer} is set.
     */
    private static byte[] innerClasses(int major, int minor, int unused, boolean outer) throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int inner = builder.classEntry(builder.utf8("sample/Outer$1"));
        int outerClass = outer ? builder.classEntry(builder.utf8("sample/Outer")) : 0;
        int name = outer ? 0 : builder.utf8("Member");
        builder.attribute("InnerClasses", innerClassesInfo(inner, outerClass, name));
        return builder.build(major, minor);
    }

    private static byte[] innerClassesInfo(int innerClass, int outerClass, int innerName) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeShort(1);                 // number_of_classes
        data.writeShort(innerClass);
        data.writeShort(outerClass);
        data.writeShort(innerName);
        data.writeShort(0);                 // inner_class_access_flags
        return out.toByteArray();
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-15");
    }
}
