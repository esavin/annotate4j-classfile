package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The string of a {@code CONSTANT_Utf8_info} structure is modified UTF-8 (JVMS 25,
 * section 4.4.7): the null character is the two bytes {@code C0 80}, a supplementary
 * character is six bytes. The model used to decode the bytes as standard UTF-8, so
 * {@code getBytesStr()} of such a constant had replacement characters instead of the
 * characters of the string, while the file itself was written back correctly — the raw
 * bytes are what the file is written from.
 *
 * @author Eugene Savin
 */
public class Utf8DecodingTest {

    /** The Cyrillic word "field": {@code поле}. */
    private static final String FIELD = "\u043F\u043E\u043B\u0435";

    /** Cyrillic letters and a supplementary character U+1D54F (a mathematical letter, valid in an identifier): {@code поЛе𝕏}. */
    private static final String SUPPLEMENTARY_FIELD = "\u043F\u043E\u041B\u0435\uD835\uDD4F";

    /** The example of the plan: {@code a}, U+0000, {@code b}, U+1F600, {@code c} and {@code ж} — six code points, seven chars. */
    private static final String CONSTANT = "a\u0000b\uD83D\uDE00c\u0436";

    /** The twelve bytes the compiler writes for it: {@code 61 | C0 80 | 62 | ED A0 BD ED B8 80 | 63 | D0 B6}. */
    private static final byte[] CONSTANT_BYTES = {0x61, (byte) 0xC0, (byte) 0x80, 0x62, (byte) 0xED, (byte) 0xA0,
            (byte) 0xBD, (byte) 0xED, (byte) 0xB8, (byte) 0x80, 0x63, (byte) 0xD0, (byte) 0xB6};

    /**
     * The same three as Java source: the string constant through its escapes, the field
     * names as the characters themselves — javac does not accept a supplementary character
     * written as {@code \\uXXXX} escapes in an identifier. The compiler writes all three
     * into the constant pool in modified UTF-8.
     */
    private static final String SOURCE = ""
            + "public class Utf8Sample {\n"
            + "    static String s = \"a\\u0000b\\uD83D\\uDE00c\\u0436\";\n"
            + "    static int " + FIELD + " = 1;\n"
            + "    static int " + SUPPLEMENTARY_FIELD + " = 2;\n"
            + "}\n";

    private static byte[] classFileBytes;

    @BeforeClass
    public void compileTheClassFile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-utf8");
        Path source = directory.resolve("Utf8Sample.java");
        Files.writeString(source, SOURCE, StandardCharsets.UTF_8);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-encoding", "UTF-8", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        classFileBytes = Files.readAllBytes(directory.resolve("Utf8Sample.class"));
    }

    @Test
    public void testAUtf8ConstantIsDecodedAsModifiedUtf8() {
        Utf8Info info = new Utf8Info();
        info.setBytes(CONSTANT_BYTES.clone());
        Assert.assertEquals(info.getBytesStr(), CONSTANT);
        Assert.assertEquals(info.toString(), CONSTANT);
        Assert.assertEquals(info.getBytesStr().length(), 7, "seven chars");
        Assert.assertEquals(info.getBytesStr().codePointCount(0, info.getBytesStr().length()), 6, "six code points");
    }

    @Test
    public void testTheStringConstantAndTheFieldNamesOfACompiledClassAreDecoded() throws Exception {
        Set<String> constants = utf8Constants(load());
        Assert.assertTrue(constants.contains(CONSTANT), "the string constant must be one of the UTF-8 constants, got "
                + constants);
        Assert.assertTrue(constants.contains(FIELD), "the field name with Cyrillic letters, got " + constants);
        Assert.assertTrue(constants.contains(SUPPLEMENTARY_FIELD),
                "the field name with a supplementary character, got " + constants);
    }

    @Test
    public void testTheStringConstantOfThePoolResolvesToTheString() throws Exception {
        // the derived representation of a CONSTANT_String_info
        boolean found = false;
        for (ConstantPoolItem item : load().getConstantPoolList()) {
            found |= item instanceof StringInfo && item.toString().equals(CONSTANT);
        }
        Assert.assertTrue(found, "the string constant must resolve to " + describe(CONSTANT));
    }

    @Test
    public void testTheNamesOfTheFields() throws Exception {
        ClassFile classFile = load();
        List<String> names = new ArrayList<String>();
        for (Field field : classFile.getFieldList()) {
            names.add(utf8Constant(classFile, field.getNameIndex()));
        }
        Assert.assertEquals(names.size(), 3, "the sample declares three fields: the constant and the two ints");
        Assert.assertTrue(names.contains(FIELD), "the fields " + names);
        Assert.assertTrue(names.contains(SUPPLEMENTARY_FIELD), "the fields " + names);
    }

    @Test
    public void testTheClassFileIsWrittenBackByteForByte() throws Exception {
        // the raw bytes stay authoritative: whatever getBytesStr() says, the file comes back unchanged
        ClassFile classFile = load();
        boolean present = false;
        for (ConstantPoolItem item : classFile.getConstantPoolList()) {
            present |= item instanceof Utf8Info && Arrays.equals(((Utf8Info) item).getBytes(), CONSTANT_BYTES);
        }
        Assert.assertTrue(present, "the sample must carry the constant");
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            Assert.assertEquals(out.toByteArray(), classFileBytes, "load followed by dump is the identity for the class file");
        }
    }

    @Test
    public void testTheAttributeNameIndexIsReadAsUnsigned() throws Exception {
        // attribute_name_index is a u2 kept in a short: the first index that does not fit a
        // signed short must still find its constant
        List<ConstantPoolItem> pool = new ArrayList<ConstantPoolItem>(Collections.nCopies(0x8000 - 1, new Utf8Info()));
        Utf8Info name = new Utf8Info();
        name.setBytes("Code".getBytes(StandardCharsets.ISO_8859_1));
        pool.add(name);
        Attribute attribute = new Attribute();
        attribute.setAttributeNameIndex((short) 0x8000);
        attribute.setConstantPoolList(pool);
        Assert.assertEquals(attribute.getInheritor(), CodeAttribute.class);
    }

    private static ClassFile load() throws Exception {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classFileBytes)).load();
    }

    private static Set<String> utf8Constants(ClassFile classFile) {
        Set<String> constants = new HashSet<String>();
        for (ConstantPoolItem item : classFile.getConstantPoolList()) {
            if (item instanceof Utf8Info) {
                constants.add(((Utf8Info) item).getBytesStr());
            }
        }
        return constants;
    }

    private static String utf8Constant(ClassFile classFile, int index) {
        return ((Utf8Info) classFile.getConstantPoolList().get((index & 0xFFFF) - 1)).getBytesStr();
    }

    private static String describe(String value) {
        StringBuilder builder = new StringBuilder("\"");
        value.codePoints().forEach(cp -> builder.append("U+").append(Integer.toHexString(cp).toUpperCase(
                java.util.Locale.ROOT)).append(' '));
        return builder.append('"').toString();
    }
}
