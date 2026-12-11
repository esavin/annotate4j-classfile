package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * A {@code Code} attribute whose {@code code[]} does not parse — an undefined opcode — is a
 * broken derived representation, not a broken file: the attribute used to print the stack
 * trace of the parse error to stderr and leave {@code getOperationList()} null without
 * explanation (plan task 2.3). Now the raw {@code code[]} stays authoritative — the file is
 * read and written back byte for byte — the error is kept on the attribute and reachable
 * through {@code getOperationListError()}, with the offset of the instruction that failed,
 * and the one line of diagnosis goes to the {@code java.util.logging} logger of
 * {@code CodeAttribute} at {@code FINE}: nothing reaches stderr under the default logging
 * configuration, and a handler attached to that logger sees exactly one record.
 *
 * @author Eugene Savin
 */
public class CodeAttributeErrorTest {

    private static final String CLASS_NAME = "BrokenCode";

    /** JVMS §6.5: the opcodes 203..253 are undefined; the model has no class for them. */
    private static final int UNDEFINED_OPCODE = 0xCB;

    /** The class file with the undefined opcode and the offset in {@code code[]} where it stands. */
    private static byte[] brokenClass;
    private static int brokenOffset;

    /**
     * The file is read, stderr stays empty, the instruction list is null and the error with
     * the offset of the undefined opcode is on the attribute; the file writes back unchanged.
     */
    @Test
    public void testTheBrokenAttributeKeepsItsErrorAndStaysQuiet() throws Exception {
        prepareBrokenClass();

        ClassFile classFile;
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        PrintStream originalErr = System.err;
        System.setErr(new PrintStream(stderr, true, "UTF-8"));
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            classFile = load(brokenClass);
        } finally {
            System.setErr(originalErr);
        }
        String noise = stderr.toString("UTF-8");
        Assert.assertEquals(noise, "", "reading a broken Code attribute prints nothing to stderr"
                + " under the default logging configuration; printed: "
                + noise.substring(0, Math.min(noise.length(), 400)));

        CodeAttribute code = codeOfTheMethod(classFile, "answer");
        Assert.assertNull(code.getOperationList(), "the instruction list of the broken attribute is not available");
        FieldReadException error = errorOf(code);
        Assert.assertNotNull(error, "the parse error of the broken attribute is kept on it");
        Assert.assertTrue(error.getMessage().contains("offset " + brokenOffset),
                "the error names the offset " + brokenOffset + " of the instruction that failed: " + error.getMessage());

        Assert.assertEquals(dump(classFile), brokenClass,
                "the raw code[] stays authoritative: the file writes back byte for byte");
    }

    /** A handler on the logger of {@code CodeAttribute} sees exactly one record for the broken attribute. */
    @Test
    public void testExactlyOneRecordIsLoggedForTheBrokenAttribute() throws Exception {
        prepareBrokenClass();

        Logger logger = Logger.getLogger(CodeAttribute.class.getName());
        Level oldLevel = logger.getLevel();
        boolean oldUseParentHandlers = logger.getUseParentHandlers();
        List<LogRecord> records = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        handler.setLevel(Level.ALL);
        logger.addHandler(handler);
        logger.setLevel(Level.ALL);
        logger.setUseParentHandlers(false);
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            load(brokenClass);
        } finally {
            logger.removeHandler(handler);
            logger.setLevel(oldLevel);
            logger.setUseParentHandlers(oldUseParentHandlers);
        }

        Assert.assertEquals(records.size(), 1, "exactly one record is logged for the broken Code attribute: " + records);
        LogRecord record = records.get(0);
        Assert.assertTrue(record.getMessage().contains("offset " + brokenOffset),
                "the record names the offset " + brokenOffset + " of the instruction that failed: " + record.getMessage());
        Assert.assertNull(record.getThrown(), "the record is one line of diagnosis, no stack trace is attached");
    }

    /**
     * Compiles a class with one method and patches the opcode of the second instruction of
     * that method to an undefined one, in the bytes of the file.
     */
    private static void prepareBrokenClass() throws Exception {
        if (brokenClass != null) {
            return;
        }
        byte[] original = compile();
        CodeAttribute code;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            code = codeOfTheMethod(load(original), "answer");
        }
        byte[] codeBytes = code.getCode();
        List<Operation> operations = code.getOperationList().getOperations();
        Assert.assertTrue(operations.size() > 2, "the method has a few instructions to patch one of them");
        brokenOffset = operations.get(1).getOpcodeOffset();
        int at = indexOf(original, codeBytes, 0);
        Assert.assertTrue(at >= 0, "the code[] array is found in the bytes of the file");
        Assert.assertEquals(indexOf(original, codeBytes, at + 1), -1, "the code[] array occurs in the file exactly once");
        brokenClass = original.clone();
        brokenClass[at + brokenOffset] = (byte) UNDEFINED_OPCODE;
    }

    private static byte[] compile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-broken-code");
        Path source = directory.resolve(CLASS_NAME + ".java");
        Files.writeString(source, ""
                + "public class " + CLASS_NAME + " {\n"
                + "    public static int answer(int x) {\n"
                + "        int y = x + 305419896;\n"
                + "        return y * 7;\n"
                + "    }\n"
                + "}\n");
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-g", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        return Files.readAllBytes(directory.resolve(CLASS_NAME + ".class"));
    }

    /** The one {@code Code} attribute of the named method. */
    private static CodeAttribute codeOfTheMethod(ClassFile classFile, String methodName) {
        for (Method method : classFile.getMethodList()) {
            if (!methodName.equals(method.getMethodName())) {
                continue;
            }
            for (Attribute attribute : method.getAttributeList()) {
                if (attribute instanceof CodeAttribute) {
                    return (CodeAttribute) attribute;
                }
            }
        }
        throw new AssertionError("the class has no Code attribute in the method " + methodName);
    }

    /**
     * The parse error the attribute keeps. Looked up reflectively so that this test compiles
     * against the code before the fix as well: there {@code CodeAttribute} has no accessor
     * and the error is lost, which this test reports as its failure.
     */
    private static FieldReadException errorOf(CodeAttribute attribute) {
        try {
            return (FieldReadException) CodeAttribute.class.getMethod("getOperationListError").invoke(attribute);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("CodeAttribute has no getOperationListError(): the parse error is swallowed", e);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("getOperationListError() is not readable", e);
        }
    }

    private static ClassFile load(byte[] bytes) throws Exception {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(bytes)).load();
    }

    private static byte[] dump(ClassFile classFile) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            return out.toByteArray();
        }
    }

    private static int indexOf(byte[] haystack, byte[] needle, int from) {
        outer:
        for (int i = Math.max(from, 0); i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
