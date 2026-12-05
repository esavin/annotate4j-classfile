package annotate4j.classfile.tests;

import annotate4j.classfile.ClassFileDescriptor;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.core.DumpBuilder;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A class file that was loaded must be writable again through the structure descriptor. A
 * class with {@code long} or {@code double} constants did not dump: its constant pool keeps
 * a {@code null} placeholder for the second position of every such entry, and the standard
 * dump builder rejects every {@code null} element — {@code ClassFileDescriptor.getDumpBuilder}
 * returned {@code null}, i.e. "use the standard builder".
 *
 * @author Eugene Savin
 */
public class ClassFileDescriptorDumpTest {

    private static final String SOURCE = ""
            + "public class DescriptorPool {\n"
            + "    public static final long BIG = 123456789012345L;\n"
            + "    public static final double RATIO = 0.25d;\n"
            + "    public static long total(int n) { return BIG * n + (long) RATIO; }\n"
            + "}\n";

    private static byte[] classFileBytes;

    @BeforeClass
    public void compileTheClassFile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-descriptor");
        Path source = directory.resolve("DescriptorPool.java");
        Files.writeString(source, SOURCE);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-g", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        classFileBytes = Files.readAllBytes(directory.resolve("DescriptorPool.class"));
    }

    @Test
    public void testTheDescriptorProvidesADumpBuilder() throws Exception {
        DumpBuilder dumpBuilder = new ClassFileDescriptor().getDumpBuilder(OutputStream.nullOutputStream());
        Assert.assertNotNull(dumpBuilder,
                "the constant pool carries null placeholders that the standard builder rejects: the descriptor must provide its own builder");
    }

    @Test
    public void testAClassFileWithTwoSlotEntriesDumpsUnchanged() throws Exception {
        ClassFile classFile = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classFileBytes)).load();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            DumpBuilder dumpBuilder = new ClassFileDescriptor().getDumpBuilder(out);
            Assert.assertNotNull(dumpBuilder, "the descriptor must provide its own dump builder");
            dumpBuilder.dump(classFile);
            Assert.assertEquals(out.toByteArray(), classFileBytes, "load followed by dump is the identity for the class file");
        }
    }
}
