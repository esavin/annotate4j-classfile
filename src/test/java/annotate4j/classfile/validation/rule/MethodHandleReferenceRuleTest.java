package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-11: the {@code reference_index} of a {@code CONSTANT_MethodHandle_info} must
 * address the kind of entry its {@code reference_kind} demands (the JVM specification,
 * section 4.4.8): a {@code CONSTANT_Fieldref_info} for the kinds 1 through 4, a
 * {@code CONSTANT_Methodref_info} for the kinds 5 and 8, a
 * {@code CONSTANT_InterfaceMethodref_info} for the kind 9, and for the kinds 6 and 7 a
 * {@code CONSTANT_Methodref_info} in a file below 52.0 and either a
 * {@code CONSTANT_Methodref_info} or a {@code CONSTANT_InterfaceMethodref_info} from
 * 52.0 on. The {@code reference_kind} must be in the range 1 to 9.
 *
 * @author Eugene Savin
 */
public class MethodHandleReferenceRuleTest {

    private static final String INTERFACE_METHOD_REFERENCE = ""
            + "public interface Factory {\n"
            + "    static String make() { return \"made\"; }\n"
            + "}\n";

    private static final String USER = ""
            + "public class User {\n"
            + "    public static java.util.function.Supplier<String> supplier() { return Factory::make; }\n"
            + "}\n";

    @Test
    public void testACompiledMethodReferenceIsNotReported() throws Exception {
        java.util.Map<String, String> sources = java.util.Map.of("Factory.java", INTERFACE_METHOD_REFERENCE, "User.java", USER);
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(sources, "--release", "8");
        byte[] user = java.nio.file.Files.readAllBytes(classes.resolve("User.class"));
        Assert.assertEquals(violationsFor(user), List.of(),
                "52.0: REF_invokeStatic of a method handle may address a CONSTANT_InterfaceMethodref_info");
    }

    @Test
    public void testAnInterfaceMethodReferenceInAFileBelow520() throws Exception {
        java.util.Map<String, String> sources = java.util.Map.of("Factory.java", INTERFACE_METHOD_REFERENCE, "User.java", USER);
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(sources, "--release", "8");
        byte[] user = java.nio.file.Files.readAllBytes(classes.resolve("User.class"));
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(user, 51, 0));
        Assert.assertEquals(violations.size(), 1, "the method handle of Factory::make: " + violations);
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertTrue(violation.location().startsWith("constant_pool #"), violation.location());
        Assert.assertTrue(violation.message().contains("CONSTANT_InterfaceMethodref_info"), violation.message());
        Assert.assertTrue(violation.message().contains("52.0"), "the version the entry kind is tied to: " + violation.message());
        Assert.assertTrue(violation.message().contains("51.0"), "the version of the file: " + violation.message());
    }

    @Test
    public void testEveryReferenceKindAndEntryKind() throws Exception {
        // referenceKind -> the tags of the entries it may address; the kinds 6 and 7 also tag 11 from 52.0 on
        int[][] allowed = {
                {1, 9}, {2, 9}, {3, 9}, {4, 9}, {5, 10}, {6, 10}, {7, 10}, {8, 10}, {9, 11}};
        for (int[] kindAndTag : allowed) {
            for (int tag : new int[]{9, 10, 11}) {
                boolean expected = kindAndTag[1] == tag || (kindAndTag[0] == 6 || kindAndTag[0] == 7) && tag == 11;
                List<Violation> violations = violationsFor(handle(kindAndTag[0], tag, 52, 0));
                Assert.assertEquals(violations.isEmpty(), expected,
                        "reference_kind " + kindAndTag[0] + " with tag " + tag + " in 52.0");
                if (!expected) {
                    Assert.assertTrue(violations.get(0).message().contains("reference_kind " + kindAndTag[0]),
                            violations.get(0).message());
                }
            }
        }
    }

    @Test
    public void testKinds6And7Below520() throws Exception {
        for (int kind : new int[]{6, 7}) {
            Assert.assertEquals(violationsFor(handle(kind, 10, 51, 0)), List.of(), "a CONSTANT_Methodref_info is fine in 51.0");
            List<Violation> violations = violationsFor(handle(kind, 11, 51, 0));
            Assert.assertEquals(violations.size(), 1, "kind " + kind + " with a CONSTANT_InterfaceMethodref_info in 51.0");
            Assert.assertTrue(violations.get(0).message().contains("52.0"), violations.get(0).message());
        }
    }

    @Test
    public void testAReferenceKindOutsideTheRange() throws Exception {
        for (int kind : new int[]{0, 10, 255}) {
            List<Violation> violations = violationsFor(handle(kind, 10, 69, 0));
            Assert.assertEquals(violations.size(), 1, "reference_kind " + kind + ": " + violations);
            Assert.assertTrue(violations.get(0).message().contains("range 1 to 9"), violations.get(0).message());
        }
    }

    @Test
    public void testAReferenceThatLeadsNowhereIsLeftToTheIndexRule() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.methodHandle(5, 200);
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "the validity of the index is the rule S-06, not V-11");
    }

    /**
     * A class file with one {@code CONSTANT_MethodHandle_info} of the given
     * {@code reference_kind} whose {@code reference_index} addresses an entry with the
     * given tag (9, 10 or 11).
     */
    private static byte[] handle(int referenceKind, int referenceTag, int major, int minor) throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int aClass = builder.classEntry(builder.utf8("sample/Other"));
        int nameAndType = builder.nameAndType(builder.utf8("m"), builder.utf8("()V"));
        int reference = builder.reference(referenceTag, aClass, nameAndType);
        int handle = builder.methodHandle(referenceKind, reference);
        byte[] classFile = builder.build(major, minor);
        Assert.assertTrue(handle > 0 && reference > 0, "the fixture has the entries");
        return classFile;
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-11");
    }
}
