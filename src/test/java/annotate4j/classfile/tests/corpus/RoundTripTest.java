package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The round trip of plan task 4.2: every class file of the corpus is read with
 * {@code EntrySizeSupportLoader}, written back with {@code EntrySizeDumpBuilder} and
 * compared byte for byte. One test invocation runs one source of the corpus — an
 * artifact, a fixture directory, a compiled set — and reports every offending file of
 * the source with the offset and both byte values of the first difference.
 */
public class RoundTripTest {

    @DataProvider(name = "sources")
    public static Object[][] sources() {
        List<Source> sources = Corpus.sources();
        Object[][] rows = new Object[sources.size()][1];
        for (int i = 0; i < sources.size(); i++) {
            rows[i][0] = sources.get(i);
        }
        return rows;
    }

    @Test(dataProvider = "sources")
    public void everyFileOfTheSourceRoundTripsByteForByte(Source source) throws Exception {
        List<String> failures = new ArrayList<String>();
        List<CorpusFile> files;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            files = source.files();
            // the loads run in parallel: the corpus holds thousands of files and a load
            // is the expensive part of the suite; every file has its own loader
            files.parallelStream().forEach(file -> {
                try {
                    ClassFile loaded = ClassFileFixtures.load(file.bytes());
                    byte[] dumped = dump(loaded);
                    if (!java.util.Arrays.equals(file.bytes(), dumped)) {
                        synchronized (failures) {
                            failures.add(file.describe() + ": the dump differs at " + describeDifference(file.bytes(), dumped));
                        }
                    }
                } catch (Throwable t) {
                    synchronized (failures) {
                        failures.add(file.describe() + ": " + t.getClass().getName() + ": " + t.getMessage());
                    }
                }
            });
        }
        failures.sort(null);
        System.out.println("[corpus] " + source.name() + ": " + files.size() + " files, "
                + failures.size() + " failures");
        Assert.assertTrue(failures.isEmpty(),
                source.name() + ": " + failures.size() + " of " + files.size() + " files do not round-trip:\n"
                        + String.join("\n", failures));
    }

    private static byte[] dump(ClassFile classFile) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new EntrySizeDumpBuilder(out).dump(classFile);
        return out.toByteArray();
    }

    /** The offset of the first differing byte and both values, or the length difference. */
    private static String describeDifference(byte[] expected, byte[] actual) {
        int common = Math.min(expected.length, actual.length);
        for (int i = 0; i < common; i++) {
            if (expected[i] != actual[i]) {
                return "offset " + i + ": the file has 0x" + String.format("%02X", expected[i])
                        + ", the dump has 0x" + String.format("%02X", actual[i])
                        + " (lengths " + expected.length + " and " + actual.length + ")";
            }
        }
        return "offset " + common + ": one file is a prefix of the other (lengths "
                + expected.length + " and " + actual.length + ")";
    }
}
