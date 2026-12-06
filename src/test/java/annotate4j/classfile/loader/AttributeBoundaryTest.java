package annotate4j.classfile.loader;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.core.HasInheritor;
import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.bin.annotation.Inject;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Every {@code attribute_info} of the model is an element of a {@code List<Attribute>} (in
 * {@code ClassFile}, {@code Field}, {@code Method}, {@code CodeAttribute} and
 * {@code RecordComponentInfo}), and it occupies exactly {@code attribute_length} bytes after
 * its six header bytes (JVMS 25, section 4.7). {@code EntrySizeSupportLoader} reads each
 * element through the core hook {@code readContainerEntry} and compares the bytes the element
 * consumed with that number. A structure whose fields do not match the class file — a wrong
 * field width — otherwise desynchronizes the stream: the load either fails much later with a
 * misleading message or, when nothing follows, succeeds with corrupted data.
 *
 * @author Eugene Savin
 */
public class AttributeBoundaryTest {

    /** The name of the attribute of the training file: the one UTF-8 entry of its constant pool. */
    private static final String ATTRIBUTE_NAME = "Training";

    /** What follows the attributes of the training file: read correctly only from the right place. */
    private static final int SENTINEL = 0xDEADBEEF;

    private static final String SOURCE = ""
            + "public class BoundarySample {\n"
            + "    public static void main(String[] args) { System.out.println(\"boundary\"); }\n"
            + "}\n";

    private static byte[] classFileBytes;

    /**
     * Reads the training structure with the class file loader: the hook under test is the one
     * every class file goes through.
     */
    private static class TrainingLoader extends EntrySizeSupportLoader {
        TrainingLoader(InputStream in) {
            super(in);
            setInstance(new TrainingStructure());
        }
    }

    /**
     * The training class file: a constant pool with the attribute name in its first entry,
     * an attribute table, and a sentinel that shows whether the stream is still synchronized.
     */
    public static class TrainingStructure {
        @FieldOrder(index = 1)
        private short constantPoolCount;

        @FieldOrder(index = 2)
        @ContainerSize(fieldName = "constantPoolCount", corrector = -1)
        @Inject(fieldName = "constantPoolList")
        private List<ConstantPoolItem> constantPoolList = new ArrayList<ConstantPoolItem>();

        @FieldOrder(index = 3)
        private short attributeCount;

        @FieldOrder(index = 4)
        @ContainerSize(fieldName = "attributeCount")
        @Inject(fieldName = "constantPoolList")
        private List<TrainingAttribute> attributeList;

        @FieldOrder(index = 5)
        private int tail;

        public short getConstantPoolCount() {
            return constantPoolCount;
        }

        public void setConstantPoolCount(short constantPoolCount) {
            this.constantPoolCount = constantPoolCount;
        }

        public List<ConstantPoolItem> getConstantPoolList() {
            return constantPoolList;
        }

        public void setConstantPoolList(List<ConstantPoolItem> constantPoolList) {
            this.constantPoolList = constantPoolList;
        }

        public short getAttributeCount() {
            return attributeCount;
        }

        public void setAttributeCount(short attributeCount) {
            this.attributeCount = attributeCount;
        }

        public List<TrainingAttribute> getAttributeList() {
            return attributeList;
        }

        public void setAttributeList(List<TrainingAttribute> attributeList) {
            this.attributeList = attributeList;
        }

        public int getTail() {
            return tail;
        }

        public void setTail(int tail) {
            this.tail = tail;
        }
    }

    /**
     * The element type of the training attribute table: every element switches to the "model"
     * below. Like every attribute of the model, it implements {@code HasInheritor} itself and
     * names a subclass of its own — the two conditions of the class switch in core.
     */
    public static class TrainingAttribute extends Attribute implements HasInheritor<Attribute> {
        @Override
        public Class<? extends Attribute> getInheritor() {
            return WideBodyAttribute.class;
        }
    }

    /**
     * A "model" of the training attribute whose body is a {@code u2} field: one byte wider
     * than the {@code u1} body the training file keeps for an attribute of length 1.
     */
    public static class WideBodyAttribute extends TrainingAttribute {
        @FieldOrder(index = 3)
        private short body;

        public short getBody() {
            return body;
        }

        public void setBody(short body) {
            this.body = body;
        }
    }

    @BeforeClass
    public void compileTheClassFile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-boundary");
        Path source = directory.resolve("BoundarySample.java");
        Files.writeString(source, SOURCE);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        classFileBytes = Files.readAllBytes(directory.resolve("BoundarySample.class"));
    }

    @Test
    public void testAnAttributeWiderThanItsDeclaredLengthIsRejected() throws Exception {
        // the "model" reads a u2 where the training file keeps a u1: 8 bytes instead of 6 + 1,
        // and the sentinel one byte later is read from the wrong place
        assertBoundaryFailure(trainingFile(new int[]{1}), FIRST_ATTRIBUTE_OFFSET, 1, 8);
    }

    @Test
    public void testAnAttributeNarrowerThanItsDeclaredLengthIsRejected() throws Exception {
        // attribute_length says 3, the "model" reads 2: 8 bytes instead of 6 + 3. Nothing in
        // the file notices it: without the check the load succeeds with a wrong sentinel
        assertBoundaryFailure(trainingFile(new int[]{3}), FIRST_ATTRIBUTE_OFFSET, 3, 8);
    }

    @Test
    public void testOnlyTheBrokenAttributeIsReported() throws Exception {
        // a sound attribute (2 bytes, exactly what the "model" reads) precedes the broken one:
        // the offset and the counts of the second attribute show that nothing is carried
        // over from one element to the next
        assertBoundaryFailure(trainingFile(new int[]{2, 1}), FIRST_ATTRIBUTE_OFFSET + 6 + 2, 1, 8);
    }

    @Test
    public void testAnAttributeWhoseNameCanNotBeResolvedIsReportedByItsIndex() throws Exception {
        // constant_pool_count is 1: the pool is empty, so attribute_name_index 1 names nothing
        byte[] bytes = trainingFile(new int[]{1}, false);
        int offset = 2 + 2;    // the pool count and the attribute count precede the attribute
        try {
            trainingLoad(bytes);
            Assert.fail("an attribute whose name index leads to no constant must still be checked");
        } catch (FieldReadException e) {
            String message = e.getMessage();
            Assert.assertTrue(message.contains("'#1'"), "the attribute is reported by its index: " + message);
            Assert.assertTrue(message.contains("attribute_length 1"), message);
            Assert.assertTrue(message.contains("must occupy 7 bytes"), message);
            Assert.assertTrue(message.contains("8 bytes were read"), message);
            Assert.assertTrue(message.contains("stream offset " + offset), message);
        }
    }

    @Test
    public void testAttributesOfTheDeclaredLengthAreRead() throws Exception {
        TrainingStructure loaded = (TrainingStructure) trainingLoad(trainingFile(new int[]{2, 2}));
        Assert.assertEquals(loaded.getAttributeList().size(), 2);
        Assert.assertEquals(body(loaded.getAttributeList().get(0)), 0x0102);
        Assert.assertEquals(body(loaded.getAttributeList().get(1)), 0x0B0C);
        Assert.assertEquals(loaded.getTail(), SENTINEL, "the stream stays synchronized after the attributes");
    }

    @Test
    public void testACorruptedAttributeLengthOfAClassFileIsAManagedFailure() throws Exception {
        ClassFile original = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classFileBytes)).load();
        SourceFileAttribute sourceFile = sourceFileAttribute(original);
        // SourceFile_attribute { u2 attribute_name_index; u4 attribute_length = 2; u2 sourcefile_index; }
        ByteArrayOutputStream attribute = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(attribute);
        data.writeShort(sourceFile.getAttributeNameIndex() & 0xFFFF);
        data.writeInt(2);
        data.writeShort(sourceFile.getSourceFileIndex() & 0xFFFF);
        int offset = lastIndexOf(classFileBytes, attribute.toByteArray());
        Assert.assertTrue(offset >= 0, "the class file must contain its SourceFile attribute");
        for (int wrongLength : new int[]{1, 3}) {
            byte[] corrupted = classFileBytes.clone();
            corrupted[offset + 5] = (byte) wrongLength;    // the low byte of attribute_length
            try {
                new EntrySizeSupportLoader(new ByteArrayInputStream(corrupted)).load();
                Assert.fail("a SourceFile attribute with attribute_length " + wrongLength
                        + " instead of 2 must not load");
            } catch (FieldReadException e) {
                String message = e.getMessage();
                Assert.assertTrue(message.contains("'SourceFile'"), message);
                Assert.assertTrue(message.contains("attribute_length " + wrongLength), message);
                Assert.assertTrue(message.contains("must occupy " + (6 + wrongLength) + " bytes"), message);
                Assert.assertTrue(message.contains("8 bytes were read"), message);
                Assert.assertTrue(message.contains("stream offset " + offset), message);
            }
        }
    }

    @Test
    public void testTheUncorruptedClassFileStillLoads() throws Exception {
        Assert.assertNotNull(sourceFileAttribute((ClassFile)
                new EntrySizeSupportLoader(new ByteArrayInputStream(classFileBytes)).load()));
    }

    /** The class-level {@code SourceFile} attribute of a loaded class file; fails the test when there is none. */
    private static SourceFileAttribute sourceFileAttribute(ClassFile classFile) {
        for (Attribute attribute : classFile.getAttributeList()) {
            if (attribute instanceof SourceFileAttribute) {
                return (SourceFileAttribute) attribute;
            }
        }
        Assert.fail("the sample must have a class-level SourceFile attribute, got " + classFile.getAttributeList());
        return null;
    }

    /** Loads the training bytes and asserts the managed failure: the attribute, the offset and both byte counts. */
    private static void assertBoundaryFailure(byte[] bytes, int offset, int attributeLength, int bytesRead)
            throws Exception {
        try {
            trainingLoad(bytes);
            Assert.fail("an attribute of " + bytesRead + " bytes with attribute_length " + attributeLength
                    + " must not load");
        } catch (FieldReadException e) {
            String message = e.getMessage();
            Assert.assertTrue(message.contains("'" + ATTRIBUTE_NAME + "'"),
                    "the failure must name the attribute: " + message);
            Assert.assertTrue(message.contains("attribute_length " + attributeLength), message);
            Assert.assertTrue(message.contains("must occupy " + (6 + attributeLength) + " bytes"), message);
            Assert.assertTrue(message.contains(bytesRead + " bytes were read"), message);
            Assert.assertTrue(message.contains("stream offset " + offset), message);
        }
    }

    private static Object trainingLoad(byte[] bytes) throws FieldReadException {
        return new TrainingLoader(new ByteArrayInputStream(bytes)).load();
    }

    private static int body(Attribute attribute) {
        return ((WideBodyAttribute) attribute).getBody() & 0xFFFF;
    }

    /** The stream offset of the first attribute: the pool count, the UTF-8 entry and the attribute count precede it. */
    private static final int FIRST_ATTRIBUTE_OFFSET = 2 + 1 + 2 + ATTRIBUTE_NAME.length() + 2;

    /**
     * Builds the training file: the constant pool with the attribute name in its first entry
     * ({@code constant_pool_count} 2), then one attribute per element of {@code bodyLengths}
     * — attribute {@code i} has the body {@code 10 * i + 1, 10 * i + 2, ...} of
     * {@code bodyLengths[i]} bytes — then the sentinel.
     */
    private static byte[] trainingFile(int[] bodyLengths) throws IOException {
        return trainingFile(bodyLengths, true);
    }

    /**
     * The same file; with {@code namedPool} false the constant pool is empty
     * ({@code constant_pool_count} 1) and the attribute name index leads to nothing.
     */
    private static byte[] trainingFile(int[] bodyLengths, boolean namedPool) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeShort(namedPool ? 2 : 1);                                 // constant_pool_count
        if (namedPool) {
            data.writeByte(1);                                              // CONSTANT_Utf8
            byte[] name = ATTRIBUTE_NAME.getBytes(StandardCharsets.ISO_8859_1);
            data.writeShort(name.length);
            data.write(name);
        }
        data.writeShort(bodyLengths.length);                                // attributes_count
        for (int i = 0; i < bodyLengths.length; i++) {
            data.writeShort(1);                                             // attribute_name_index
            data.writeInt(bodyLengths[i]);                                  // attribute_length
            for (int j = 0; j < bodyLengths[i]; j++) {
                data.writeByte(10 * i + j + 1);
            }
        }
        data.writeInt(SENTINEL);
        return out.toByteArray();
    }

    /** The offset of the last occurrence of {@code needle} in {@code haystack}, or -1. */
    private static int lastIndexOf(byte[] haystack, byte[] needle) {
        for (int offset = haystack.length - needle.length; offset >= 0; offset--) {
            int i = 0;
            while (i < needle.length && haystack[offset + i] == needle[i]) {
                i++;
            }
            if (i == needle.length) {
                return offset;
            }
        }
        return -1;
    }
}
