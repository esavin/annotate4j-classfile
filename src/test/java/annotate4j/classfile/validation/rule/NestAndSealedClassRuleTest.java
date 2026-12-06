package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

/**
 * Rule S-04: the attributes table of a {@code ClassFile} structure must not contain
 * both a {@code NestMembers} attribute and a {@code NestHost} attribute (the JVM
 * specification, section 4.7.29), and must contain no {@code PermittedSubclasses}
 * attribute if the {@code access_flags} of the class have the {@code ACC_FINAL} flag
 * set (section 4.7.31).
 *
 * @author Eugene Savin
 */
public class NestAndSealedClassRuleTest {

    private static final int ACC_FINAL = 0x0010;

    private static final Map<String, String> NEST = Map.of("Outer.java", ""
            + "public class Outer {\n"
            + "    public class Member { }\n"
            + "}\n");

    private static final Map<String, String> SEALED = Map.of("Shape.java", ""
            + "public sealed interface Shape permits Circle, Square { }\n"
            + "final class Circle implements Shape { }\n"
            + "record Square(double s) implements Shape { }\n");

    @Test
    public void testCompiledNestsAndSealedClassesAreNotReported() throws Exception {
        assertNothing(ClassFileFixtures.compileDirectory(NEST, "--release", "11"), "a nest of 55.0");
        assertNothing(ClassFileFixtures.compileDirectory(SEALED, "--release", "17"),
                "a sealed interface, a final and a record subclass of 61.0");
    }

    @Test
    public void testNestHostAndNestMembersTogether() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int host = builder.classEntry(builder.utf8("sample/Host"));
        builder.attribute("NestHost", new byte[]{(byte) (host >>> 8), (byte) host});
        builder.attribute("NestMembers", new byte[]{0, 0});
        List<Violation> violations = violationsFor(builder.build(55, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "class / attribute «NestMembers»");
        Assert.assertTrue(violation.message().contains("NestHost"), violation.message());
        Assert.assertTrue(violation.message().contains("NestMembers"), violation.message());
        Assert.assertTrue(violation.message().contains("4.7.29"), violation.message());
    }

    @Test
    public void testNestHostOrNestMembersAloneIsNotReported() throws Exception {
        ClassFileBuilder host = new ClassFileBuilder();
        int index = host.classEntry(host.utf8("sample/Host"));
        host.attribute("NestHost", new byte[]{(byte) (index >>> 8), (byte) index});
        Assert.assertEquals(violationsFor(host.build(55, 0)), List.of(), "NestHost alone");
        ClassFileBuilder members = new ClassFileBuilder();
        members.attribute("NestMembers", new byte[]{0, 0});
        Assert.assertEquals(violationsFor(members.build(55, 0)), List.of(), "NestMembers alone");
    }

    @Test
    public void testPermittedSubclassesOfAFinalClass() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder().accessFlags(0x0021 | ACC_FINAL);
        int subclass = builder.classEntry(builder.utf8("sample/Sub"));
        builder.attribute("PermittedSubclasses", new byte[]{0, 1, (byte) (subclass >>> 8), (byte) subclass});
        List<Violation> violations = violationsFor(builder.build(61, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "class / attribute «PermittedSubclasses»");
        Assert.assertTrue(violation.message().contains("ACC_FINAL"), violation.message());
        Assert.assertTrue(violation.message().contains("4.7.31"), violation.message());
    }

    @Test
    public void testPermittedSubclassesWithoutFinalIsNotReported() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int subclass = builder.classEntry(builder.utf8("sample/Sub"));
        builder.attribute("PermittedSubclasses", new byte[]{0, 1, (byte) (subclass >>> 8), (byte) subclass});
        Assert.assertEquals(violationsFor(builder.build(61, 0)), List.of(), "a sealed class is not final");
        ClassFileBuilder finalClass = new ClassFileBuilder().accessFlags(0x0021 | ACC_FINAL);
        Assert.assertEquals(violationsFor(finalClass.build(61, 0)), List.of(), "a final class without the attribute");
    }

    private static void assertNothing(java.nio.file.Path classes, String what) throws Exception {
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(classes)) {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files::iterator) {
                if (file.toString().endsWith(".class")) {
                    Assert.assertEquals(violationsFor(java.nio.file.Files.readAllBytes(file)), List.of(), what + ": " + file);
                }
            }
        }
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "S-04");
    }
}
