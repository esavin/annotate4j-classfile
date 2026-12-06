package annotate4j.classfile.handler;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.AconstNullOperation;
import annotate4j.classfile.structure.operation.NopOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.ReturnOperation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The instruction representation check on class files built in memory, where every
 * {@code Code} attribute says itself what the operation list of the model is: the check
 * finds the attributes wherever they sit, and counts a null list, an exception of
 * {@code toString()}, a count that differs from the walker and an array the walker cannot
 * decode — each once.
 *
 * @author Eugene Savin
 */
public class InstructionCheckTest {

    private static final byte[] UNDEFINED_OPCODE = {(byte) 0xCB, (byte) 0xB1};      // 203 is defined by nobody, then return

    /** An instruction whose {@code toString()} fails, as the {@code ldc} of the unmodified model does. */
    private static final class ThrowingOperation extends Operation {

        @Override
        public String toString() {
            throw new IllegalStateException("boom");
        }
    }

    /**
     * A {@code Code} attribute whose operation list is whatever the test says, not what the
     * model decodes from the {@code code[]}.
     */
    private static final class ScriptedCodeAttribute extends CodeAttribute {

        private final OperationList scripted;

        ScriptedCodeAttribute(byte[] code, Operation... operations) {
            // the model decodes the code[] itself and prints the stack trace of a failure
            quietly(() -> setCode(code));
            if (operations != null) {
                scripted = new OperationList(code);
                scripted.setOperations(Arrays.asList(operations));
            } else {
                scripted = null;
            }
        }

        @Override
        public OperationList getOperationList() {
            return scripted;
        }
    }

    /**
     * A class {@code pkg/Cls} with one field {@code field}, one method {@code m()V} and one
     * record component {@code x} in a class attribute; a {@code Code} attribute sits in each
     * of the four places and one more in the attribute list of the {@code Code} attribute of
     * the method.
     */
    private static ClassFile classFileWithScriptedCode() {
        // constant pool: 1 "pkg/Cls", 2 Class #1, 3 "x", 4 "I", 5 "field", 6 "m", 7 "()V"
        List<ConstantPoolItem> pool = new ArrayList<>();
        pool.add(utf8("pkg/Cls"));
        ClassInfo cls = new ClassInfo();
        cls.setNameIndex((short) 1);
        pool.add(cls);
        pool.add(utf8("x"));
        pool.add(utf8("I"));
        pool.add(utf8("field"));
        pool.add(utf8("m"));
        pool.add(utf8("()V"));

        CodeAttribute ofComponent = new ScriptedCodeAttribute(UNDEFINED_OPCODE, (Operation[]) null);
        RecordComponentInfo component = new RecordComponentInfo();
        component.setNameIndex((short) 3);
        component.setDescriptorIndex((short) 4);
        component.setAttributes(List.of(ofComponent));
        RecordAttribute record = new RecordAttribute();
        record.setComponents(List.of(component));

        CodeAttribute ofField = new ScriptedCodeAttribute(new byte[]{0x00, 0x00},          // two nops
                new NopOperation(), new ThrowingOperation(), new NopOperation());           // the model lists three

        CodeAttribute insideCode = new ScriptedCodeAttribute(new byte[]{0x01, (byte) 0xB1}, // aconst_null, return
                new NopOperation());                                                       // the model lists one

        CodeAttribute ofMethod = new ScriptedCodeAttribute(new byte[]{0x01, (byte) 0xB1},   // aconst_null, return
                new AconstNullOperation(), new ReturnOperation());                         // the model lists two: agreed
        ofMethod.setAttributeList(List.of(insideCode));

        Field field = new Field();
        field.setNameIndex((short) 5);
        field.setAttributeList(List.of(ofField));
        Method method = new Method();
        method.setNameIndex((short) 6);
        method.setDescriptorIndex((short) 7);
        method.setAttributeList(List.of(ofMethod));

        ClassFile classFile = new ClassFile();
        classFile.setConstantPoolList(pool);
        classFile.setThisClassIndex((short) 2);
        classFile.setAttributeList(List.of(record));
        classFile.setFieldList(List.of(field));
        classFile.setMethodList(List.of(method));
        return classFile;
    }

    @Test
    public void testEveryCodeAttributeIsFoundAndItsProblemsCounted() {
        InstructionCheck check = new InstructionCheck();
        check.examine(classFileWithScriptedCode(), "test");
        Assert.assertEquals(check.problemAttributes(), 3, "the code of the component, of the field and the one inside the method's code");

        String report = report(check);
        Assert.assertTrue(report.contains("Code attributes examined: 4\n"), report);
        Assert.assertTrue(report.contains("operation list null (a): 1\n"), report);
        Assert.assertTrue(report.contains("toString() exceptions (b): 1 instructions\n"), report);
        Assert.assertTrue(report.contains("count mismatches (c): 2 of 3 lists compared with the walker\n"), report);
        Assert.assertTrue(report.contains("arrays the walker could not decode: 1\n"), report);
        Assert.assertTrue(report.contains("Code attributes with problems: 3\n"), report);

        // where each problem was met: the file, the class and the member
        Assert.assertTrue(report.contains("--- (a) operation list null\n"
                + "       1  getOperationList() == null\n"
                + "         e.g. test: pkg/Cls / record component x\n"), report);
        Assert.assertTrue(report.contains("--- (b) toString() exceptions by exception and instruction class\n"
                + "       1  IllegalStateException in ThrowingOperation.toString()\n"
                + "         e.g. test: pkg/Cls.field: instruction 1\n"), report);
        // the kinds of a section come with the most frequent first, then by name
        Assert.assertTrue(report.contains("--- (c) count mismatches with the walker\n"
                + "       1  model fewer instructions than the walker\n"
                + "         e.g. test: pkg/Cls.m()V / attribute Code: model 1, walker 2\n"
                + "       1  model more instructions than the walker\n"
                + "         e.g. test: pkg/Cls.field: model 3, walker 2\n"), report);
        Assert.assertTrue(report.contains("--- arrays the walker could not decode\n"
                + "       1  undefined opcode 203\n"
                + "         e.g. test: pkg/Cls / record component x: undecodable at offset 0: undefined opcode 203 (0 instructions before it)\n"), report);
    }

    @Test
    public void testAClassFileWithoutAnyProblemReportsNone() {
        ClassFile classFile = classFileWithScriptedCode();
        classFile.setAttributeList(null);
        classFile.getFieldList().get(0).setAttributeList(null);
        classFile.getMethodList().get(0).setAttributeList(List.of(new ScriptedCodeAttribute(
                new byte[]{0x00, 0x01, (byte) 0xB1}, new NopOperation(), new AconstNullOperation(), new ReturnOperation())));

        InstructionCheck check = new InstructionCheck();
        check.examine(classFile, "test");
        Assert.assertEquals(check.problemAttributes(), 0);
        String report = report(check);
        Assert.assertTrue(report.contains("Code attributes examined: 1\n"), report);
        Assert.assertTrue(report.contains("operation list null (a): 0\n"), report);
        Assert.assertTrue(report.contains("toString() exceptions (b): 0 instructions\n"), report);
        Assert.assertTrue(report.contains("count mismatches (c): 0 of 1 lists compared with the walker\n"), report);
        Assert.assertTrue(report.contains("arrays the walker could not decode: 0\n"), report);
        Assert.assertTrue(report.contains("--- (a) operation list null: none\n"), report);
        Assert.assertTrue(report.contains("--- (b) toString() exceptions by exception and instruction class: none\n"), report);
        Assert.assertTrue(report.contains("--- (c) count mismatches with the walker: none\n"), report);
        Assert.assertTrue(report.contains("--- arrays the walker could not decode: none\n"), report);
    }

    @Test
    public void testAFailureOfTheCheckItselfIsCountedNotThrown() {
        ClassFile broken = new ClassFile() {
            @Override
            public List<Method> getMethodList() {
                throw new NullPointerException("a class file the check cannot walk");
            }
        };
        InstructionCheck check = new InstructionCheck();
        check.examine(broken, "broken.class");
        Assert.assertEquals(check.internalErrors(), 1);
        Assert.assertTrue(report(check).contains("--- internal errors of the check: 1 class file(s)\n"
                + "       1  NullPointerException: a class file the check cannot walk\n"
                + "         e.g. broken.class\n"), report(check));
    }

    private static String report(InstructionCheck check) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        check.report(new PrintStream(out, true, StandardCharsets.UTF_8));
        return out.toString();
    }

    private static Utf8Info utf8(String value) {
        Utf8Info info = new Utf8Info();
        info.setBytes(value.getBytes(StandardCharsets.UTF_8));
        return info;
    }

    /** Runs what the model prints to stderr while it does it. */
    private static void quietly(Runnable runnable) {
        PrintStream stderr = System.err;
        System.setErr(new PrintStream(OutputStream.nullOutputStream()));
        try {
            runnable.run();
        } finally {
            System.setErr(stderr);
        }
    }
}
