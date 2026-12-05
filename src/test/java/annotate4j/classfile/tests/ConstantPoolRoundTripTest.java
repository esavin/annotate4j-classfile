package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.EightByteNumberInfo;
import annotate4j.core.bin.dump.OutputStreamBuilder;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The constant pool keeps one list element per pool position: an entry annotated with
 * {@code @EntrySize} (a {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info}) takes two
 * positions and is stored as the entry followed by a {@code null} placeholder. The loader
 * side is the list element hook of {@code EntrySizeSupportLoader}, the dump side its
 * counterpart in {@code EntrySizeDumpBuilder} — the plain {@code OutputStreamBuilder} rejects
 * the placeholder under its null contract.
 *
 * @author Eugene Savin
 */
public class ConstantPoolRoundTripTest {

    /** A class file rich in two-slot entries, compiled when the test runs. */
    private static final String SOURCE = ""
            + "public class Pool {\n"
            + "    public static final long BIG = 0x0102030405060708L;\n"
            + "    public static final double RATIO = 1.0 / 3.0;\n"
            + "    public static final long NEGATIVE = -1L;\n"
            + "    public static final String NAME = \"pool\";\n"
            + "    public static final int SMALL = 42;\n"
            + "    public static long total(double factor) { return BIG + (long) (RATIO * factor) + NEGATIVE + SMALL; }\n"
            + "}\n";

    private static byte[] classFileBytes;
    private static ClassFile loaded;

    @BeforeClass
    public void compileTheClassFile() throws IOException, FieldReadException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            // a JRE without the compiler can not run this test
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-pool");
        Path source = directory.resolve("Pool.java");
        Files.writeString(source, SOURCE);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-g", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        classFileBytes = Files.readAllBytes(directory.resolve("Pool.class"));
        loaded = load(classFileBytes);
    }

    private static ClassFile load(byte[] bytes) throws FieldReadException {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(bytes)).load();
    }

    private static byte[] dump(Object classFile) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            return out.toByteArray();
        }
    }

    @Test
    public void testThePoolIsIndexedByItsPositions() throws Exception {
        List<ConstantPoolItem> pool = new ArrayList<ConstantPoolItem>(loaded.getConstantPoolList());
        int declared = loaded.getConstantPoolCount() & 0xFFFF;
        Assert.assertEquals(pool.size(), declared - 1,
                "constant_pool_count counts the two-slot entries twice, so the list holds count - 1 positions");
        int twoSlotEntries = 0;
        for (int i = 0; i < pool.size(); i++) {
            ConstantPoolItem entry = pool.get(i);
            if (entry instanceof EightByteNumberInfo) {
                twoSlotEntries++;
                Assert.assertTrue(i + 1 < pool.size(), "a two-slot entry needs its second position");
                Assert.assertNull(pool.get(i + 1), "the second position of a two-slot entry is a placeholder");
                pool.set(i + 1, entry);            // mark the placeholder as accounted for ...
                i++;                               // ... and do not inspect it again
            }
        }
        Assert.assertTrue(twoSlotEntries >= 3, "the source declares at least three long/double constants, got " + twoSlotEntries);
        for (ConstantPoolItem entry : pool) {
            Assert.assertNotNull(entry, "every other position carries its entry");
        }
    }

    @Test
    public void testDumpReproducesTheClassFile() throws Exception {
        Assert.assertEquals(dump(loaded), classFileBytes, "load followed by dump is the identity for the class file");
    }

    @Test
    public void testTheDumpWritesThePoolContent() throws Exception {
        // the identity above is not vacuous: a changed two-slot entry changes exactly its bytes
        List<ConstantPoolItem> pool = loaded.getConstantPoolList();
        int first = -1;
        for (int i = 0; i < pool.size() && first < 0; i++) {
            if (pool.get(i) instanceof EightByteNumberInfo) {
                first = i;
            }
        }
        Assert.assertTrue(first >= 0, "the class file has a two-slot entry");
        byte[] original = dump(loaded);
        EightByteNumberInfo entry = (EightByteNumberInfo) pool.get(first);
        long value = ((long) entry.getHighBytes() << 32) | (entry.getLowBytes() & 0xFFFFFFFFL);
        entry.setHighBytes(entry.getHighBytes() ^ 0x55555555);
        entry.setLowBytes(entry.getLowBytes() ^ 0x55555555);
        byte[] changed = dump(loaded);
        Assert.assertEquals(changed.length, original.length);
        List<Integer> differing = new ArrayList<Integer>();
        for (int i = 0; i < original.length; i++) {
            if (original[i] != changed[i]) {
                differing.add(i);
            }
        }
        Assert.assertEquals(differing.size(), 8, "exactly the eight payload bytes of the entry differ, at offsets " + differing);
        Assert.assertNotEquals(value ^ 0x5555555555555555L, value);
        // restore, so the other tests see the class file as compiled
        entry.setHighBytes(entry.getHighBytes() ^ 0x55555555);
        entry.setLowBytes(entry.getLowBytes() ^ 0x55555555);
    }

    @Test
    public void testThePlainBuilderRejectsThePlaceholder() throws Exception {
        // why the dump-side hook exists: the null contract of the plain builder sees the
        // placeholder as a null list element
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new OutputStreamBuilder(out).dump(loaded);
            Assert.fail("the plain builder has no notion of a placeholder");
        } catch (FieldWriteException e) {
            Assert.assertTrue(e.getMessage().contains("Can not write null value"), e.getMessage());
            Assert.assertTrue(e.getMessage().contains("constantPoolList"), e.getMessage());
        }
    }

    @Test(timeOut = 10000)
    public void testATruncatedClassFileFailsWithAManagedException() throws Exception {
        // the generic read loop of the core loader is in charge: a stream that ends inside
        // the constant pool is a checked FieldReadException, never an endless loop or an
        // unchecked exception
        for (int cut : new int[]{4, 10, 20, 40, 80, 160}) {
            byte[] truncated = Arrays.copyOf(classFileBytes, cut);
            try {
                load(truncated);
                Assert.fail("a class file cut after " + cut + " bytes must not load");
            } catch (FieldReadException e) {
                // expected: the managed failure
            }
        }
    }

    @Test
    public void testARealLongConstantIsReadBackExactly() throws Exception {
        // the eight bytes of a two-slot entry travel through the two int fields of the entry
        long expected = 0x0102030405060708L;
        boolean found = false;
        for (ConstantPoolItem entry : loaded.getConstantPoolList()) {
            if (entry instanceof EightByteNumberInfo) {
                EightByteNumberInfo number = (EightByteNumberInfo) entry;
                long value = ((long) number.getHighBytes() << 32) | (number.getLowBytes() & 0xFFFFFFFFL);
                found |= value == expected;
            }
        }
        Assert.assertTrue(found, "0x0102030405060708L must be among the two-slot entries");
    }
}
