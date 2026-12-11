package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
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

/**
 * A {@code CONSTANT_Utf8_info} longer than 32767 bytes: its {@code length} is a {@code u2}
 * that the model stores in a signed {@code short}, and core read a negative container size
 * as an error until plan task 1.5 made short counters unsigned. A string constant of 20 000
 * Cyrillic letters is 40 000 bytes in modified UTF-8 (two bytes per letter, §4.4.7): the
 * class file with it is read, the length reads back as the unsigned 40 000, and the file is
 * written back byte for byte.
 *
 * @author Eugene Savin
 */
public class LongUtf8RoundTripTest {

    private static final String CLASS_NAME = "LongUtf8";

    /** 20 000 letters of two bytes each in modified UTF-8. */
    private static final int LETTERS = 20000;
    private static final int UTF8_BYTES = 2 * LETTERS;

    @Test
    public void testFortyThousandByteUtf8ConstantRoundTripsByteForByte() throws Exception {
        byte[] classBytes = compile();
        ClassFile classFile;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            classFile = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classBytes)).load();
        }

        Utf8Info longUtf8 = null;
        for (ConstantPoolItem item : classFile.getConstantPoolList()) {
            if (item instanceof Utf8Info && ((Utf8Info) item).getBytes().length == UTF8_BYTES) {
                longUtf8 = (Utf8Info) item;
            }
        }
        Assert.assertNotNull(longUtf8, "the pool has a CONSTANT_Utf8 of " + UTF8_BYTES + " bytes");
        Assert.assertEquals(longUtf8.getLength() & 0xFFFF, UTF8_BYTES,
                "the u2 length of the entry reads back as the unsigned " + UTF8_BYTES);

        byte[] dumped;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            dumped = out.toByteArray();
        }
        Assert.assertEquals(dumped, classBytes, "the file writes back byte for byte");
    }

    private static byte[] compile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-long-utf8");
        Path source = directory.resolve(CLASS_NAME + ".java");
        StringBuilder text = new StringBuilder("public class " + CLASS_NAME + " {\n    public static final String S = \"");
        text.append("ж".repeat(LETTERS));
        text.append("\";\n}\n");
        Files.writeString(source, text.toString(), StandardCharsets.UTF_8);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-encoding", "UTF-8", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        byte[] classBytes = Files.readAllBytes(directory.resolve(CLASS_NAME + ".class"));
        Assert.assertTrue(classBytes.length > UTF8_BYTES, "the class file holds the " + UTF8_BYTES + "-byte constant");
        return classBytes;
    }
}
