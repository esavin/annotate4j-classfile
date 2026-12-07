package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.tests.corpus.ClassFileTexts.DescriptorSite;
import annotate4j.classfile.tests.corpus.ClassFileTexts.SignatureSite;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import annotate4j.classfile.utils.Descriptors;
import annotate4j.classfile.utils.Signatures;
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
 * A text is also renamed for real: with every class name given a package prefix, the result
 * must be read again and must name exactly the prefixed classes — the identity alone would
 * let a utility pass that returns its argument without reading it. One case of a signature
 * loses names on purpose (the plan, its section 4.8): a class type written in the suffix form
 * of a nested class, {@code Lpkg/Outer<TT;>.Inner;}, is printed in its binary form when it is
 * renamed, and the type arguments of the outer class are dropped. That form needs a type
 * argument list closing right before a dot, so for a signature without {@code >.} the names
 * must be exactly the prefixed ones; for one with it they must be prefixed classes in their
 * order, the first of them kept.
 * <p>
 * The method depends on the focused tests of the utilities, so that a defect shows there
 * first and not after a minute of loads (plan task 1.3); when the class runs alone, the
 * dependency is ignored and the method runs.
 *
 * @author Eugene Savin
 */
public class TextsCorpusTest {

    /** What every class is renamed to by the second pass over a text: its old name behind a package. */
    private static final String RENAMED = "renamed/";

    /** The end of the type arguments of an outer class in the suffix form of a nested class. */
    private static final String OUTER_ARGUMENTS_END = ">.";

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
    public void everyDescriptorAndSignatureOfTheSourceIsReadAndRewrittenToItself(Source source) throws Exception {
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
        System.out.println("[corpus] the texts of " + source.name() + ": " + files.size() + " files; descriptors: "
                + counts.descriptors() + "; signatures: " + counts.signatures() + "; failures: " + sorted.size());
        Assert.assertFalse(sorted.isEmpty() && counts.total() == 0,
                "the walk of " + source.name() + " found neither a descriptor nor a signature in " + files.size() + " files");
        Assert.assertTrue(sorted.isEmpty(), source.name() + ": " + sorted.size() + " failures over " + counts.total()
                + " texts that are not read back to themselves:\n" + quoted(sorted));
    }

    private static ClassFileTexts.Visitor visitor(String file, Counts counts, List<String> failures) {
        return new ClassFileTexts.Visitor() {
            @Override
            public void descriptor(DescriptorSite site, String text) {
                counts.descriptor(site);
                checkDescriptor(file, site, text, counts, failures);
            }

            @Override
            public void signature(SignatureSite site, String text) {
                counts.signature(site);
                checkSignature(file, site, text, counts, failures);
            }
        };
    }

    private static void checkDescriptor(String file, DescriptorSite site, String text, Counts counts, List<String> failures) {
        String where = file + ": the descriptor of the " + site + " " + quote(text);
        Optional<String> same = Descriptors.rewrite(text, UnaryOperator.identity());
        if (same.isEmpty()) {
            counts.descriptorsNotRead.incrementAndGet();
            failures.add(where + " is not read");
            return;
        }
        if (!same.get().equals(text)) {
            counts.descriptorsChanged.incrementAndGet();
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
        List<String> expected = prefixed(names);
        List<String> readBack = Descriptors.classNames(renamed.get()).orElse(null);
        if (readBack == null || !readBack.equals(expected)) {
            failures.add(where + " renamed to " + quote(renamed.get()) + ", which names " + readBack
                    + " instead of " + expected);
        }
    }

    private static void checkSignature(String file, SignatureSite site, String text, Counts counts, List<String> failures) {
        String where = file + ": the signature of the " + site + " " + quote(text);
        Optional<String> same = Signatures.rewrite(text, UnaryOperator.identity());
        if (same.isEmpty()) {
            counts.signaturesNotRead.incrementAndGet();
            failures.add(where + " is not read");
            return;
        }
        if (!same.get().equals(text)) {
            counts.signaturesChanged.incrementAndGet();
            failures.add(where + " is rewritten to " + quote(same.get()) + " by the identity operator");
            return;
        }
        List<String> names = Signatures.classNames(text).orElse(null);
        Optional<String> renamed = Signatures.rewrite(text, n -> RENAMED + n);
        if (names == null || renamed.isEmpty()) {
            failures.add(where + " is read by rewrite and not by classNames, or the other way round");
            return;
        }
        if (renamed.get().equals(text) != names.isEmpty()) {
            failures.add(where + " with every class renamed is " + (renamed.get().equals(text) ? "unchanged" : "changed")
                    + " though it names " + names);
            return;
        }
        List<String> expected = prefixed(names);
        List<String> readBack = Signatures.classNames(renamed.get()).orElse(null);
        // without a suffix form with type arguments no class is dropped: the names must be exactly the renamed ones
        boolean exact = !text.contains(OUTER_ARGUMENTS_END);
        if (!exact) {
            counts.signaturesWithOuterArguments.incrementAndGet();
        }
        boolean wrong = readBack == null || (exact ? !readBack.equals(expected) : !inOrder(readBack, expected));
        if (wrong) {
            failures.add(where + " renamed to " + quote(renamed.get()) + ", which names " + readBack + " instead of "
                    + (exact ? "" : "its classes renamed, in their order: ") + expected);
        }
    }

    /** Every name behind the package of the second pass. */
    private static List<String> prefixed(List<String> names) {
        List<String> prefixed = new ArrayList<String>(names.size());
        for (String name : names) {
            prefixed.add(RENAMED + name);
        }
        return prefixed;
    }

    /** Whether {@code part} is {@code whole} with some names left out, in the order of {@code whole}; the first name stays. */
    private static boolean inOrder(List<String> part, List<String> whole) {
        if (whole.isEmpty()) {
            return part.isEmpty();
        }
        if (part.isEmpty() || !part.get(0).equals(whole.get(0))) {
            return false;
        }
        int next = 0;
        for (String name : part) {
            while (next < whole.size() && !whole.get(next).equals(name)) {
                next++;
            }
            if (next == whole.size()) {
                return false;                                     // a name the original did not have, or out of order
            }
            next++;
        }
        return true;
    }

    /** How many texts of each site were seen, and how many were not read back. */
    private static final class Counts {
        private final AtomicIntegerArray descriptorSites = new AtomicIntegerArray(DescriptorSite.values().length);
        private final AtomicIntegerArray signatureSites = new AtomicIntegerArray(SignatureSite.values().length);
        private final AtomicInteger descriptorsNotRead = new AtomicInteger();
        private final AtomicInteger descriptorsChanged = new AtomicInteger();
        private final AtomicInteger signaturesNotRead = new AtomicInteger();
        private final AtomicInteger signaturesChanged = new AtomicInteger();
        private final AtomicInteger signaturesWithOuterArguments = new AtomicInteger();

        void descriptor(DescriptorSite site) {
            descriptorSites.incrementAndGet(site.ordinal());
        }

        void signature(SignatureSite site) {
            signatureSites.incrementAndGet(site.ordinal());
        }

        int total() {
            return total(descriptorSites) + total(signatureSites);
        }

        String descriptors() {
            return total(descriptorSites) + " (" + sites(descriptorSites, DescriptorSite.values()) + "not read "
                    + descriptorsNotRead + ", changed by the identity " + descriptorsChanged + ")";
        }

        String signatures() {
            return total(signatureSites) + " (" + sites(signatureSites, SignatureSite.values()) + "with a nested class"
                    + " behind the type arguments of its outer class " + signaturesWithOuterArguments + ", not read "
                    + signaturesNotRead + ", changed by the identity " + signaturesChanged + ")";
        }

        private static int total(AtomicIntegerArray sites) {
            int total = 0;
            for (int i = 0; i < sites.length(); i++) {
                total += sites.get(i);
            }
            return total;
        }

        private static String sites(AtomicIntegerArray counts, Enum<?>[] sites) {
            StringBuilder text = new StringBuilder();
            for (Enum<?> site : sites) {
                if (counts.get(site.ordinal()) > 0) {
                    text.append(site).append(' ').append(counts.get(site.ordinal())).append(", ");
                }
            }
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
