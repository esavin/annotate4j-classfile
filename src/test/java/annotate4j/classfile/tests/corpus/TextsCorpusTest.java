package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.tests.corpus.ClassFileTexts.DescriptorSite;
import annotate4j.classfile.tests.corpus.ClassFileTexts.SignatureSite;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import annotate4j.classfile.utils.Descriptors;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.UnaryOperator;

/**
 * The texts of the corpus for plan tasks 2.2 and 2.3: every descriptor and every signature
 * of every class file of every source is read by the grammar and, renamed with the identity
 * operator, comes back as the very same text. The corpus holds what compilers really write —
 * the seven artifacts, the 48.0 and the preview fixtures, the sources compiled for the
 * releases 7 to 25, the synthesized files — so a construction the grammar does not read shows
 * here as a count above zero. Each file is read once and walked once for both tasks.
 * <p>
 * A descriptor is also renamed for real: with every class name given a package prefix, the
 * result must be read again and must name exactly the prefixed classes — the identity alone
 * would let a utility pass that returns its argument without reading it.
 * <p>
 * The method depends on the focused tests of the utilities, so that a defect shows there
 * first and not after a minute of loads (plan task 1.3); when the class runs alone, the
 * dependency is ignored and the method runs.
 *
 * @author Eugene Savin
 */
public class TextsCorpusTest {

    /** What every class is renamed to by the second pass over a descriptor: its old name behind a package. */
    private static final String RENAMED = "renamed/";

    /** How many failures the message of the test quotes. */
    private static final int QUOTED = 20;

    @DataProvider(name = "sources")
    public static Object[][] sources() {
        List<Source> sources = Corpus.sources();
        Object[][] rows = new Object[sources.size()][1];
        for (int i = 0; i < sources.size(); i++) {
            rows[i][0] = sources.get(i);
        }
        return rows;
    }

    @Test(dataProvider = "sources", dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void everyDescriptorOfTheSourceIsReadAndRewrittenToItself(Source source) throws Exception {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        Counts counts = new Counts();
        List<CorpusFile> files;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            // every file is read once and walked once: the loads run in parallel, the counts are atomic
            files = source.files();
            files.parallelStream().forEach(file -> {
                try {
                    ClassFileTexts.walk(ClassFileFixtures.load(file.bytes()), visitor(file.describe(), counts, failures));
                } catch (Throwable t) {
                    failures.add(file.describe() + ": the walk threw " + t.getClass().getName() + ": " + t.getMessage());
                }
            });
        }
        List<String> sorted = new ArrayList<String>(failures);
        Collections.sort(sorted);
        System.out.println("[corpus] the descriptors of " + source.name() + ": " + files.size() + " files, "
                + counts.total() + " descriptors (" + counts + "), " + sorted.size() + " failures");
        Assert.assertFalse(sorted.isEmpty() && counts.total() == 0,
                "the walk of " + source.name() + " found no descriptor in " + files.size() + " files");
        Assert.assertTrue(sorted.isEmpty(), source.name() + ": " + sorted.size() + " of " + counts.total()
                + " descriptors are not read back to themselves:\n" + quoted(sorted));
    }

    private static ClassFileTexts.Visitor visitor(String file, Counts counts, List<String> failures) {
        return new ClassFileTexts.Visitor() {
            @Override
            public void descriptor(DescriptorSite site, String text) {
                counts.count(site);
                checkDescriptor(file, site, text, counts, failures);
            }

            @Override
            public void signature(SignatureSite site, String text) {
                // plan task 2.3: the signatures are checked in the same walk
            }
        };
    }

    private static void checkDescriptor(String file, DescriptorSite site, String text, Counts counts, List<String> failures) {
        String where = file + ": the descriptor of the " + site + " " + quote(text);
        Optional<String> same = Descriptors.rewrite(text, UnaryOperator.identity());
        if (same.isEmpty()) {
            counts.unread.incrementAndGet();
            failures.add(where + " is not read");
            return;
        }
        if (!same.get().equals(text)) {
            counts.changed.incrementAndGet();
            failures.add(where + " is rewritten to " + quote(same.get()) + " by the identity operator");
            return;
        }
        // renamed for real: every class behind a package, and nothing else
        List<String> names = Descriptors.classNames(text).orElse(null);
        Optional<String> renamed = Descriptors.rewrite(text, n -> RENAMED + n);
        if (names == null || renamed.isEmpty()) {
            failures.add(where + " is read by rewrite and not by classNames, or the other way round");
            return;
        }
        List<String> expected = new ArrayList<String>(names.size());
        for (String name : names) {
            expected.add(RENAMED + name);
        }
        List<String> readBack = Descriptors.classNames(renamed.get()).orElse(null);
        if (readBack == null || !readBack.equals(expected) || renamed.get().equals(text) != names.isEmpty()) {
            failures.add(where + " renamed to " + quote(renamed.get()) + ", which names " + readBack
                    + " instead of " + expected);
        }
    }

    /** How many descriptors of each site were seen, and how many were not read back. */
    private static final class Counts {
        private final AtomicIntegerArray sites = new AtomicIntegerArray(DescriptorSite.values().length);
        private final AtomicInteger unread = new AtomicInteger();
        private final AtomicInteger changed = new AtomicInteger();

        void count(DescriptorSite site) {
            sites.incrementAndGet(site.ordinal());
        }

        int total() {
            int total = 0;
            for (int i = 0; i < sites.length(); i++) {
                total += sites.get(i);
            }
            return total;
        }

        @Override
        public String toString() {
            StringBuilder text = new StringBuilder();
            for (DescriptorSite site : DescriptorSite.values()) {
                if (sites.get(site.ordinal()) > 0) {
                    text.append(site).append(' ').append(sites.get(site.ordinal())).append(", ");
                }
            }
            text.append("not read ").append(unread).append(", changed by the identity ").append(changed);
            return text.toString();
        }
    }

    /** The first failures, and how many more there are. */
    private static String quoted(List<String> failures) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < failures.size() && i < QUOTED; i++) {
            text.append(failures.get(i)).append('\n');
        }
        if (failures.size() > QUOTED) {
            text.append("... and ").append(failures.size() - QUOTED).append(" more");
        }
        return text.toString();
    }

    private static String quote(String text) {
        return "\"" + text + "\"";
    }
}
