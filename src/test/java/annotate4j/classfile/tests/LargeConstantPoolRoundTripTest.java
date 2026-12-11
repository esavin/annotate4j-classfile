package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.LdcWOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A constant pool with more than 32 767 entries: {@code constant_pool_count} and every pool
 * index are {@code u2} values the model stores in signed shorts. Until plan task 1.5 core
 * refused to read a short counter above 32767, and the representations that use an index
 * unmasked throw from 32768 on (plan task 2.5, plan section 4.6). The class here has
 * {@value #FIELDS} static String fields with initializers — about five pool entries each —
 * so its pool holds more than 32 767 entries and its {@code <clinit>} loads and stores
 * constants whose indices are negative as signed shorts. The file is read and written back
 * byte for byte, the instruction list of {@code <clinit>} is complete against the
 * independent walk of JVMS §6.5, and no {@code toString()} of its instructions throws.
 *
 * @author Eugene Savin
 */
public class LargeConstantPoolRoundTripTest {

    private static final String CLASS_NAME = "HugePool";

    /** 5 pool entries per field plus the shared ones: a pool of about 35 000 entries. */
    private static final int FIELDS = 7000;

    @Test(timeOut = 300000)
    public void testAPoolBeyond32767EntriesRoundTripsAndItsInstructionsAreComplete() throws Exception {
        byte[] classBytes = compile();
        int poolCount = ((classBytes[8] & 0xFF) << 8) | (classBytes[9] & 0xFF);
        Assert.assertTrue(poolCount > 32767, "the constant pool has " + poolCount + " entries, above the signed short range");

        ClassFile classFile;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            classFile = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classBytes)).load();
        }

        CodeAttribute clinit = clinitOf(classFile);
        Assert.assertNotNull(clinit.getOperationList(), "the instruction list of <clinit> is read: "
                + clinit.getOperationListError());
        List<Operation> operations = clinit.getOperationList().getOperations();
        Assert.assertEquals(InstructionWalker.recorded(operations), InstructionWalker.walk(clinit.getCode()),
                "the instruction list of <clinit> is complete: the offsets and lengths equal the walk of JVMS 6.5");

        boolean highIndex = false;
        List<String> failures = new ArrayList<>();
        for (Operation operation : operations) {
            if (operation instanceof LdcWOperation && ((LdcWOperation) operation).getIndex() < 0) {
                highIndex = true;   // an index above 32767: negative as a signed short
            }
            try {
                operation.toString();
            } catch (RuntimeException e) {
                failures.add(operation.getClass().getSimpleName() + " at offset " + operation.getOpcodeOffset()
                        + ": " + e);
            }
        }
        Assert.assertTrue(highIndex, "<clinit> loads a constant whose index is above 32767");
        Assert.assertTrue(failures.isEmpty(), failures.size() + " of " + operations.size()
                + " instruction representations of <clinit> threw; the first ones:\n"
                + String.join("\n", failures.subList(0, Math.min(failures.size(), 10))));

        byte[] dumped;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            dumped = out.toByteArray();
        }
        Assert.assertEquals(dumped, classBytes, "the file writes back byte for byte");
    }

    /** The one {@code Code} attribute of {@code <clinit>}. */
    private static CodeAttribute clinitOf(ClassFile classFile) {
        for (Method method : classFile.getMethodList()) {
            if (!"<clinit>".equals(utf8(classFile, method.getNameIndex()))) {
                continue;
            }
            for (Attribute attribute : method.getAttributeList()) {
                if (attribute instanceof CodeAttribute) {
                    return (CodeAttribute) attribute;
                }
            }
        }
        throw new AssertionError("the class has no Code attribute in <clinit>");
    }

    /** The text of a pool entry by its unsigned index — the test does not trust the model to do it. */
    private static String utf8(ClassFile classFile, short index) {
        return ((Utf8Info) classFile.getConstantPoolList().get((index & 0xFFFF) - 1)).getBytesStr();
    }

    private static byte[] compile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-huge-pool");
        Path source = directory.resolve(CLASS_NAME + ".java");
        StringBuilder text = new StringBuilder("public class " + CLASS_NAME + " {\n");
        for (int i = 0; i < FIELDS; i++) {
            // a non-final field with an initializer: the initializer lands in <clinit> as ldc + putstatic
            text.append("    private static String f").append(i).append(" = \"value-").append(i).append("\";\n");
        }
        text.append("}\n");
        Files.writeString(source, text.toString(), StandardCharsets.UTF_8);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        return Files.readAllBytes(directory.resolve(CLASS_NAME + ".class"));
    }
}
