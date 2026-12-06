package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.DynamicInfo;
import annotate4j.classfile.structure.constantpool.InvokeDynamicInfo;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Rule V-03: in a class file of version {@code v}, every entry of the constant pool must
 * have a tag that was first defined in {@code v} or earlier (JVMS 25, section 4.4, table
 * 4.4-B): {@code CONSTANT_MethodHandle}, {@code CONSTANT_MethodType} and
 * {@code CONSTANT_InvokeDynamic} since 51.0, {@code CONSTANT_Module} and
 * {@code CONSTANT_Package} since 53.0, {@code CONSTANT_Dynamic} since 55.0.
 *
 * @author Eugene Savin
 */
public class ConstantPoolTagRuleTest {

    /** A class file whose constant pool has one entry of every kind of table 4.4-A, with the indexes of the kinds after 45.3. */
    private record EveryKind(byte[] classFile, int methodHandle, int methodType, int dynamic, int invokeDynamic, int module,
                             int pkg) {

        List<Integer> indexesOf(int... kinds) {
            List<Integer> indexes = new ArrayList<Integer>();
            for (int kind : kinds) {
                indexes.add(switch (kind) {
                    case 15 -> methodHandle;
                    case 16 -> methodType;
                    case 17 -> dynamic;
                    case 18 -> invokeDynamic;
                    case 19 -> module;
                    case 20 -> pkg;
                    default -> throw new IllegalArgumentException("tag " + kind);
                });
            }
            return indexes;
        }
    }

    private static final String LAMBDA = ""
            + "public class Lambdas {\n"
            + "    public static Runnable task() { return () -> { }; }\n"
            + "    public static java.util.function.IntSupplier seven() { return () -> 7; }\n"
            + "    public static void main(String[] args) { task().run(); }\n"
            + "}\n";

    private static EveryKind everyKind;
    private static byte[] lambdas;

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int name = builder.utf8("x");
        int descriptor = builder.utf8("I");
        int methodDescriptor = builder.utf8("()V");
        int numberAndType = builder.nameAndType(name, methodDescriptor);
        builder.constant(3, 1);
        builder.constant(4, Float.floatToRawIntBits(1.0f));
        builder.wideConstant(5, 1L);
        builder.wideConstant(6, Double.doubleToRawLongBits(1.0));
        int aClass = builder.classEntry(builder.utf8("sample/Other"));
        builder.string(name);
        builder.reference(9, aClass, numberAndType);
        int methodRef = builder.reference(10, aClass, numberAndType);
        builder.reference(11, aClass, numberAndType);
        int methodHandle = builder.methodHandle(1, methodRef);
        int methodType = builder.methodType(methodDescriptor);
        int dynamic = builder.dynamic(17, 0, numberAndType);
        int invokeDynamic = builder.dynamic(18, 0, numberAndType);
        int module = builder.module(builder.utf8("m"));
        int pkg = builder.packageEntry(builder.utf8("p"));
        everyKind = new EveryKind(builder.build(55, 0), methodHandle, methodType, dynamic, invokeDynamic, module, pkg);
        lambdas = ClassFileFixtures.compile("Lambdas", LAMBDA, "--release", "11");
    }

    @Test
    public void testEveryKindIsDefinedIn553() throws Exception {
        // 55.0 is the last version that defined a kind of constant: nothing is reported
        ClassFile classFile = ClassFileFixtures.load(everyKind.classFile());
        Assert.assertEquals(everyKind.pkg(), classFile.getConstantPoolList().size(), "the last entry ends the pool, placeholders included");
        Assert.assertTrue(classFile.getConstantPoolList().get(everyKind.dynamic() - 1) instanceof DynamicInfo, "tag 17 is read as DynamicInfo");
        Assert.assertEquals(violationsFor(everyKind.classFile()), List.of());
        for (int major = 56; major <= 69; major++) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), major, 0)), List.of(), major + ".0");
        }
    }

    @Test
    public void testAConstantThatTheVersionOfTheFileDoesNotDefineIsAnError() throws Exception {
        // table 4.4-B: 15, 16, 18 since 51.0; 19, 20 since 53.0; 17 since 55.0
        assertViolations(45, 0, 15, 16, 17, 18, 19, 20);
        assertViolations(48, 0, 15, 16, 17, 18, 19, 20);
        assertViolations(50, 0, 15, 16, 17, 18, 19, 20);
        assertViolations(51, 0, 17, 19, 20);
        assertViolations(52, 0, 17, 19, 20);
        assertViolations(53, 0, 17);
        assertViolations(54, 0, 17);
        Assert.assertEquals(locations(violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 54, 1))),
                locations(violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 54, 0))), "the minor version does not matter");
    }

    @Test
    public void testAViolationNamesTheConstantItsTagAndBothVersions() throws Exception {
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 54, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.ruleId(), "V-03");
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "constant_pool #" + everyKind.dynamic(), "the address of the entry");
        String message = violation.message();
        Assert.assertTrue(message.contains("CONSTANT_Dynamic_info"), message);
        Assert.assertTrue(message.contains("tag 17"), message);
        Assert.assertTrue(message.contains("55.0"), "the version that first defined it: " + message);
        Assert.assertTrue(message.contains("54.0"), "the version of the file: " + message);
        Assert.assertTrue(message.contains("4.4-B"), "the table of the specification: " + message);

        violations = violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 50, 0));
        Set<String> kinds = new TreeSet<String>();
        for (Violation reported : violations) {
            kinds.add(reported.message().substring(0, reported.message().indexOf(" (tag")));
        }
        Assert.assertEquals(kinds, Set.of("CONSTANT_MethodHandle_info", "CONSTANT_MethodType_info", "CONSTANT_Dynamic_info",
                "CONSTANT_InvokeDynamic_info", "CONSTANT_Module_info", "CONSTANT_Package_info"), "the names of table 4.4-A: " + kinds);
    }

    @Test
    public void testAPreviewClassFileDefinesTheConstantsOfALaterRelease() throws Exception {
        // decision D7 of the plan: a preview class file of a release uses what is preview in it
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 56, 65535)), List.of(),
                "56.65535, the first preview class file, defines everything up to its release and the preview of it");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 55, 65535)), List.of(),
                "55.65535 is the preview class file of Java 11, where CONSTANT_Dynamic was preview; 55.0 defines the tag anyway");
        // below major 56 a minor version of 65535 is no preview class file (section 4.1)
        assertViolations(52, 65535, 17, 19, 20);
        assertViolations(54, 65535, 17);
    }

    @Test
    public void testTheLambdasOfJava11InAFileOfJava6() throws Exception {
        // the example of the plan: a class with lambdas compiled for 55.0 and "downgraded" to 50.0
        ClassFile classFile = ClassFileFixtures.load(lambdas);
        Assert.assertEquals(violationsFor(lambdas), List.of(), "as compiled, 55.0 defines every constant it has");
        List<Integer> after453 = new ArrayList<Integer>();
        for (int i = 0; i < classFile.getConstantPoolList().size(); i++) {
            ConstantPoolItem entry = classFile.getConstantPoolList().get(i);
            if (entry instanceof MethodHandleInfo || entry instanceof MethodTypeInfo || entry instanceof InvokeDynamicInfo) {
                after453.add(i + 1);
            }
        }
        Assert.assertFalse(after453.isEmpty(), "a lambda needs method handles, method types and invokedynamic");
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(lambdas, 50, 0));
        Assert.assertEquals(violations.size(), after453.size(), "one violation per entry of a kind after 50.0: " + violations);
        List<Integer> locations = new ArrayList<Integer>();
        for (Violation violation : violations) {
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertTrue(violation.message().contains("50.0"), violation.message());
            locations.add(Integer.parseInt(violation.location().substring("constant_pool #".length())));
        }
        Assert.assertEquals(locations, after453, "each offending entry is addressed by its index in the pool");
    }

    @Test
    public void testAModuleConstantIsAlsoSubjectToTheVersion() throws Exception {
        // CONSTANT_Module and CONSTANT_Package exist since 53.0: in a file of 52.0 they are reported here, as tags
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), 52, 0));
        Assert.assertEquals(violations.stream().map(Violation::location).toList(), List.of(
                "constant_pool #" + everyKind.dynamic(), "constant_pool #" + everyKind.module(), "constant_pool #" + everyKind.pkg()));
        for (Violation violation : violations) {
            Assert.assertTrue(violation.message().contains("_info (tag "), violation.message());
        }
    }

    private static List<String> locations(List<Violation> violations) {
        return violations.stream().map(Violation::location).toList();
    }

    private static void assertViolations(int major, int minor, int... undefinedKinds) throws Exception {
        List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(everyKind.classFile(), major, minor));
        List<String> expected = new ArrayList<String>();
        for (int index : everyKind.indexesOf(undefinedKinds)) {
            expected.add("constant_pool #" + index);
        }
        Assert.assertEquals(violations.stream().map(Violation::location).toList(), expected, major + "." + minor + ": " + violations);
        for (Violation violation : violations) {
            Assert.assertEquals(violation.ruleId(), "V-03");
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        }
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-03");
    }
}
