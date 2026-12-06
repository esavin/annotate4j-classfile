package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * The resilience of the loader to corrupted files (plan task 4.3): on a sample of the
 * corpus — the smallest and the largest file of every version, up to 8 KB — the file
 * truncated at every position (files up to 4 KB; larger files at sampled positions) and
 * a few thousand random single-byte mutations per file (a fixed seed, reported on
 * failure) must end in a managed {@link FieldReadException}; a dump of a partially
 * mutated but loaded model may end in a {@link FieldWriteException}. No corruption may
 * surface as another exception or as an {@code Error} — a {@code NullPointerException},
 * an {@code IndexOutOfBoundsException}, an {@code IllegalArgumentException}, a
 * {@code ClassCastException}, a {@code NegativeArraySizeException}, a
 * {@code StackOverflowError}. Every such finding is a bug of the model: the load of a
 * malformed file is a managed failure, never an accident of an unchecked index.
 */
public class CorruptionResilienceTest {

    /** The seed of the mutations; the failing position and value are reported per failure. */
    private static final long SEED = 20261206L;

    /**
     * The number of random single-byte mutations per sampled file of up to 4 KB; a larger
     * file gets {@code MUTATIONS_PER_FILE * 4096 / size} (at least {@code MIN_MUTATIONS}):
     * the cost of a corruption is proportional to the size of the file, and the scaled
     * count keeps the whole suite within its time budget.
     */
    private static final int MUTATIONS_PER_FILE = 2000;

    /** The least number of mutations a large sampled file gets. */
    private static final int MIN_MUTATIONS = 500;

    /** Files up to this size are truncated at every position; larger ones at sampled positions. */
    private static final int TRUNCATE_EVERYWHERE_LIMIT = 4096;

    /** The number of truncation positions of a file above the limit. */
    private static final int TRUNCATION_SAMPLES = 256;

    /**
     * The size above which a file is not sampled: the corruptions of a file cost time
     * proportional to its size, and a version is represented as well by its smaller files.
     */
    private static final int SAMPLE_SIZE_LIMIT = 8192;

    @Test
    public void corruptedFilesFailWithAManagedException() throws Exception {
        List<CorpusFile> sample = sample();
        Assert.assertTrue(sample.size() >= 30, "the sample must hold at least 30 files, it holds " + sample.size());
        List<String> failures = new ArrayList<String>();
        java.util.concurrent.atomic.AtomicInteger corruptions = new java.util.concurrent.atomic.AtomicInteger();
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            // the corruptions of one file run on one thread; the files run in parallel
            sample.parallelStream().forEach(file -> corrupt(file, failures, corruptions));
        }
        System.out.println("[corpus] resilience: " + corruptions.get() + " corruptions of " + sample.size()
                + " files, " + failures.size() + " unmanaged failures");
        failures.sort(null);
        Assert.assertTrue(failures.isEmpty(), "corrupted files must fail with FieldReadException"
                + " (or FieldWriteException on the dump), never with another exception or an Error; "
                + failures.size() + " of " + corruptions.get() + " corruptions escaped:\n"
                + String.join("\n", failures));
    }

    /**
     * The smallest and the largest file of every version of the corpus, up to the size
     * limit — 43 files of the 28 versions the corpus holds, of sizes from a few hundred
     * bytes to 8 KB.
     */
    private static List<CorpusFile> sample() throws Exception {
        Map<String, List<CorpusFile>> byVersion = new TreeMap<String, List<CorpusFile>>();
        for (CorpusFile file : Corpus.files()) {
            if (file.bytes().length <= SAMPLE_SIZE_LIMIT) {
                byVersion.computeIfAbsent(file.version(), version -> new ArrayList<CorpusFile>()).add(file);
            }
        }
        List<CorpusFile> sample = new ArrayList<CorpusFile>();
        for (List<CorpusFile> files : byVersion.values()) {
            files.sort(Comparator.comparingInt(f -> f.bytes().length));
            sample.add(files.get(0));
            if (files.size() > 1) {
                sample.add(files.get(files.size() - 1));
            }
        }
        return sample;
    }

    private static void corrupt(CorpusFile file, List<String> failures,
                                java.util.concurrent.atomic.AtomicInteger corruptions) {
        byte[] bytes = file.bytes();
        for (int length : truncationLengths(bytes.length)) {
            corruptions.incrementAndGet();
            check(file, "truncated to " + length + " bytes", Arrays.copyOf(bytes, length), failures);
        }
        Random random = new Random(SEED + file.path().hashCode());
        int mutations = Math.min(MUTATIONS_PER_FILE, Math.max(MIN_MUTATIONS,
                (int) ((long) MUTATIONS_PER_FILE * TRUNCATE_EVERYWHERE_LIMIT / bytes.length)));
        for (int i = 0; i < mutations; i++) {
            corruptions.incrementAndGet();
            int position = random.nextInt(bytes.length);
            int value = random.nextInt(256);
            byte[] mutated = bytes.clone();
            byte previous = mutated[position];
            mutated[position] = (byte) value;
            check(file, "byte " + position + " 0x" + String.format("%02X", previous) + " -> 0x"
                    + String.format("%02X", value) + " (seed " + SEED + ")", mutated, failures);
        }
    }

    /** Every position of a small file; evenly spaced positions of a large one. */
    private static int[] truncationLengths(int size) {
        if (size <= TRUNCATE_EVERYWHERE_LIMIT) {
            int[] lengths = new int[size];
            for (int i = 0; i < size; i++) {
                lengths[i] = i;
            }
            return lengths;
        }
        int[] lengths = new int[TRUNCATION_SAMPLES];
        for (int i = 0; i < TRUNCATION_SAMPLES; i++) {
            lengths[i] = 1 + (int) ((long) i * (size - 1) / TRUNCATION_SAMPLES);
        }
        return lengths;
    }

    private static void check(CorpusFile file, String corruption, byte[] corrupted, List<String> failures) {
        try {
            ClassFile loaded = ClassFileFixtures.load(corrupted);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                new EntrySizeDumpBuilder(out).dump(loaded);
            } catch (FieldWriteException managed) {
                // a partially mutated model may not be writable: managed, accepted
            }
        } catch (FieldReadException managed) {
            // the load of a corrupted file is a managed failure: accepted
        } catch (Throwable unmanaged) {
            synchronized (failures) {
                failures.add(file.describe() + " — " + corruption + ": unmanaged "
                        + unmanaged.getClass().getName() + ": " + unmanaged.getMessage());
            }
        }
    }
}
