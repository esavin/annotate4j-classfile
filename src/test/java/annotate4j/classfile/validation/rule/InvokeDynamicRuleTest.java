package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.operation.InvokeDynamicOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;

/**
 * Rule V-05: the operand of an {@code invokedynamic} instruction must be a valid index
 * into the constant pool, and the entry it addresses must be a
 * {@code CONSTANT_InvokeDynamic_info} structure — a kind of constant the class file
 * format defines from version 51.0 on (the JVM specification, sections 4.4 and 6.5
 * {@code invokedynamic}). An entry of any other kind is an error in every version, and
 * the instruction itself is an error in a file below 51.0.
 *
 * @author Eugene Savin
 */
public class InvokeDynamicRuleTest {

    private static final String LAMBDA = ""
            + "public class Lambdas {\n"
            + "    public static Runnable task() { return () -> { }; }\n"
            + "    public static java.util.function.IntSupplier seven() { return () -> 7; }\n"
            + "    public static void main(String[] args) { task().run(); }\n"
            + "}\n";

    private static byte[] lambdas;

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        lambdas = ClassFileFixtures.compile("Lambdas", LAMBDA, "--release", "11");
    }

    @Test
    public void testALambdaAsCompiledIsNotReported() throws Exception {
        // 55.0 defines CONSTANT_InvokeDynamic and the instruction refers to it
        Assert.assertEquals(violationsFor(lambdas), List.of(), "a class with lambdas compiled for 55.0");
    }

    @Test
    public void testTheLambdasOfJava11InAFileOfJava6() throws Exception {
        // the example of the plan: a class with lambdas compiled for 55.0 and "downgraded" to 50.0 gives V-03, V-04 and V-05
        byte[] downgraded = ClassFileFixtures.withVersion(lambdas, 50, 0);
        List<Violation> violations = ClassFileFixtures.validate(downgraded);
        Assert.assertFalse(ClassFileFixtures.ofRule(violations, "V-03").isEmpty(), "the tags of the pool: V-03");
        Assert.assertFalse(ClassFileFixtures.ofRule(violations, "V-04").isEmpty(), "the BootstrapMethods attribute: V-04");
        List<Violation> ofRule = ClassFileFixtures.ofRule(violations, "V-05");
        Assert.assertEquals(ofRule.size(), invokedynamics(lambdas), "one violation per invokedynamic instruction: " + ofRule);
        for (Violation violation : ofRule) {
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertTrue(violation.location().matches("method #\\d+ «\\w+» \\(\\) / attribute «Code» / code\\[0\\]"),
                    "the address of the instruction: " + violation.location());
            Assert.assertTrue(violation.message().contains("invokedynamic"), violation.message());
            Assert.assertTrue(violation.message().contains("51.0"), "the version that first defined it: " + violation.message());
            Assert.assertTrue(violation.message().contains("50.0"), "the version of the file: " + violation.message());
        }
    }

    @Test
    public void testInvokedynamicInAHandBuiltFileOf510() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int nameAndType = builder.nameAndType(builder.utf8("run"), builder.utf8("()V"));
        int invokeDynamic = builder.dynamic(18, 0, nameAndType);
        builder.method(0x0009, "m", "()V").code(invokedynamic(invokeDynamic));
        Assert.assertEquals(violationsFor(builder.build(51, 0)), List.of(), "51.0 defines the instruction and the tag");
        Assert.assertEquals(violationsFor(builder.build(69, 0)), List.of(), "and every later version");
    }

    @Test
    public void testAnOperandOfAnotherKindIsAnError() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int other = builder.classEntry(builder.utf8("sample/Other"));
        int nameAndType = builder.nameAndType(builder.utf8("toString"), builder.utf8("()Ljava/lang/String;"));
        int methodRef = builder.reference(10, other, nameAndType);
        builder.method(0x0009, "m", "()V").code(invokedynamic(methodRef));
        List<Violation> violations = violationsFor(builder.build(55, 0));
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "method #1 «m» () / attribute «Code» / code[0]");
        Assert.assertTrue(violation.message().contains("CONSTANT_Methodref_info"), "the kind of the entry it found: " + violation.message());
        Assert.assertTrue(violation.message().contains("CONSTANT_InvokeDynamic_info"), "the kind it must be: " + violation.message());
        Assert.assertTrue(violation.message().contains("constant_pool #" + methodRef), "the index of the entry: " + violation.message());
    }

    @Test
    public void testAnOperandThatLeadsNowhereIsLeftToTheIndexRule() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0009, "m", "()V").code(invokedynamic(200));
        Assert.assertEquals(violationsFor(builder.build(55, 0)), List.of(),
                "the validity of the index is the rule S-06, not V-05");
    }

    /** The bytes of a method body: invokedynamic with the given operand, then return. */
    private static byte[] invokedynamic(int index) {
        return new byte[]{(byte) 0xba, (byte) (index >>> 8), (byte) index, 0, 0, (byte) 0xb1};
    }

    /** The number of invokedynamic instructions in the class file. */
    private static int invokedynamics(byte[] classFile) throws Exception {
        ClassFile loaded = ClassFileFixtures.load(classFile);
        int count = 0;
        for (Method method : loaded.getMethodList()) {
            for (annotate4j.classfile.structure.attribute.Attribute attribute : method.getAttributeList()) {
                if (attribute instanceof CodeAttribute code && code.getOperationList() != null) {
                    for (Operation operation : code.getOperationList().getOperations()) {
                        if (operation instanceof InvokeDynamicOperation) {
                            count++;
                        }
                    }
                }
            }
        }
        return count;
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-05");
    }
}
