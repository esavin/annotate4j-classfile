package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * Rule V-16 (warning): an access flag that is not assigned in the version of the file.
 * The flags {@code ACC_SYNTHETIC}, {@code ACC_ANNOTATION}, {@code ACC_ENUM},
 * {@code ACC_BRIDGE} and {@code ACC_VARARGS} are first assigned in class file version
 * 49.0 (Java 5), {@code ACC_MANDATED} of a method parameter in 52.0 (Java 8), and
 * {@code ACC_MODULE} and the {@code ACC_SYNTHETIC} and {@code ACC_MANDATED} flags of
 * the {@code Module} attribute in 53.0 (Java 9). In an earlier version the bit is
 * reserved: nothing rejects the file, a virtual machine ignores it — a warning. The
 * value {@code 0x0800} of a method is rule V-09.
 *
 * @author Eugene Savin
 */
public class UnassignedAccessFlagRuleTest {

    private static final String FLAGS = ""
            + "public class Flags<T> {\n"
            + "    public enum Kind { ONE, TWO }\n"
            + "    public @interface Mark { }\n"
            + "    public T id(T t) { return t; }\n"
            + "    public void varargs(String... args) { }\n"
            + "}\n";

    private static final String BRIDGE = ""
            + "public class Impl extends Flags<String> {\n"
            + "    @Override public String id(String s) { return s; }\n"
            + "}\n";

    @Test
    public void testCompiledFilesAreNotReportedInTheirVersion() throws Exception {
        Map<String, String> sources = Map.of("Flags.java", FLAGS, "Impl.java", BRIDGE);
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(sources, "--release", "8");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(classes)) {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files::iterator) {
                if (file.toString().endsWith(".class")) {
                    Assert.assertEquals(violationsFor(Files.readAllBytes(file)), List.of(), file + " as compiled, 52.0");
                }
            }
        }
    }

    @Test
    public void testTheFlagsOfJava5InAFileOfJava4() throws Exception {
        Map<String, String> sources = Map.of("Flags.java", FLAGS, "Impl.java", BRIDGE);
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(sources, "--release", "8");
        // the bridge method of Impl has ACC_BRIDGE and ACC_SYNTHETIC: both first assigned in 49.0
        byte[] impl = ClassFileFixtures.withVersion(Files.readAllBytes(classes.resolve("Impl.class")), 48, 0);
        List<Violation> violations = violationsFor(impl);
        Assert.assertEquals(violations.size(), 2, "ACC_BRIDGE and ACC_SYNTHETIC of the bridge method: " + violations);
        for (Violation violation : violations) {
            Assert.assertEquals(violation.severity(), Violation.Severity.WARNING);
            Assert.assertTrue(violation.location().startsWith("method #"), violation.location());
            Assert.assertTrue(violation.message().contains("49.0"), violation.message());
            Assert.assertTrue(violation.message().contains("48.0"), "the version of the file: " + violation.message());
        }
        // the enum class has ACC_ENUM on the class and on its fields
        byte[] kind = ClassFileFixtures.withVersion(Files.readAllBytes(classes.resolve("Flags$Kind.class")), 48, 0);
        violations = violationsFor(kind);
        Assert.assertTrue(violations.size() >= 3, "ACC_ENUM of the class and of the two constants: " + violations);
        Assert.assertTrue(violations.stream().anyMatch(v -> v.location().equals("class") && v.message().contains("ACC_ENUM")),
                "the class flag: " + violations);
        Assert.assertTrue(violations.stream().anyMatch(v -> v.location().startsWith("field #") && v.message().contains("ACC_ENUM")),
                "the field flags: " + violations);
        // the annotation interface has ACC_ANNOTATION
        byte[] mark = ClassFileFixtures.withVersion(Files.readAllBytes(classes.resolve("Flags$Mark.class")), 48, 0);
        violations = violationsFor(mark);
        Assert.assertTrue(violations.stream().anyMatch(v -> v.location().equals("class") && v.message().contains("ACC_ANNOTATION")),
                "the class flag: " + violations);
    }

    @Test
    public void testAModuleInAFileBelow530() throws Exception {
        // a module declaration of the running JDK downgraded to 52.0: ACC_MODULE of the class file and
        // ACC_MANDATED of the requires entries are not assigned there
        FileSystem jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
        byte[] moduleInfo = Files.readAllBytes(jrt.getPath("/modules/java.sql/module-info.class"));
        Assert.assertEquals(violationsFor(moduleInfo), List.of(), "53.0 or above assigns both flags");
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(moduleInfo, 52, 0));
        Assert.assertTrue(violations.stream().anyMatch(v -> v.location().equals("class") && v.message().contains("ACC_MODULE")
                && v.message().contains("53.0")), "the class flag: " + violations);
        Assert.assertTrue(violations.stream().anyMatch(v -> v.location().contains("attribute «Module» / requires[")
                && v.message().contains("ACC_MANDATED")), "the flags of a requires entry: " + violations);
        for (Violation violation : violations) {
            Assert.assertEquals(violation.severity(), Violation.Severity.WARNING);
        }
    }

    @Test
    public void testTheNestedClassFlagsOfInnerClasses() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int inner = builder.classEntry(builder.utf8("sample/Outer$Inner"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeShort(1);
        data.writeShort(inner);
        data.writeShort(0);
        data.writeShort(0);
        data.writeShort(0x1000 | 0x2000 | 0x4000);      // ACC_SYNTHETIC, ACC_ANNOTATION, ACC_ENUM
        builder.attribute("InnerClasses", out.toByteArray());
        List<Violation> violations = violationsFor(builder.build(48, 0));
        Assert.assertEquals(violations.size(), 3, "the three flags of table 4.7.6-A first assigned in 49.0: " + violations);
        for (Violation violation : violations) {
            Assert.assertEquals(violation.location(), "class / attribute «InnerClasses» / classes[0]");
        }
        Assert.assertEquals(violationsFor(builder.build(49, 0)), List.of(), "49.0 assigns them");
    }

    @Test
    public void testTheFlagsOfAMethodParameter() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int name = builder.utf8("parameter");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeByte(1);                              // parameters_count
        data.writeShort(name);
        data.writeShort(0x8000);                        // ACC_MANDATED
        builder.method(0x0001, "m", "(I)V").attribute("MethodParameters", out.toByteArray());
        List<Violation> violations = violationsFor(builder.build(51, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "method #1 «m» (I) / attribute «MethodParameters»");
        Assert.assertTrue(violations.get(0).message().contains("ACC_MANDATED"), violations.get(0).message());
        Assert.assertTrue(violations.get(0).message().contains("52.0"), violations.get(0).message());
        Assert.assertEquals(violationsFor(builder.build(52, 0)), List.of(), "52.0 assigns the flag");
    }

    @Test
    public void testTheStrictValueIsLeftToRuleV09() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0001 | 0x0800, "m", "()V").code(new byte[]{(byte) 0xb1});
        Assert.assertEquals(violationsFor(builder.build(61, 0)), List.of(),
                "0x0800 of a method is ACC_STRICT, rule V-09, not a warning of V-16");
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-16");
    }
}
