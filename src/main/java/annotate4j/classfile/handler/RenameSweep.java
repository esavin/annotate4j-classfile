package annotate4j.classfile.handler;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.rename.RenameChange;
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameOracles;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.FileVisitResult;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The acceptance run of the plan "classfile rename", in two modes. The mode
 * {@code roundtrip} (plan task 1.4) loads every jar of a source into a
 * {@link ClassSpace}, writes it back with its jar writer and compares it with itself —
 * the chain "load, write, compare" that the renaming mechanism must keep intact whatever
 * it changes. The mode {@code classes} (plan task 5.7) renames every ordinary class of
 * every jar behind the package prefix {@code renamed/} with
 * {@link annotate4j.classfile.rename.Renamer}, writes the jar and asks the oracles of a
 * class renaming ({@link RenameOracles}) of the jar written.
 * <pre>
 * RenameSweep roundtrip [--save-failures &lt;dir&gt;] [--expect-jars &lt;n&gt;] &lt;source&gt;
 * RenameSweep classes [--adapt-strings] [--save-failures &lt;dir&gt;] [--expect-jars &lt;n&gt;] &lt;source&gt;
 *   roundtrip            the mode: load every jar, write it back, compare the entries
 *   classes              the mode: rename every ordinary class of every jar behind the package prefix
 *                        renamed/, write the jar and ask the oracles of the renaming of it
 *   &lt;source&gt;             a .jar or .zip file, or a directory searched recursively for *.jar
 *   --adapt-strings      a string constant that spells the old name of a renamed class follows it
 *                        (the three rename modes; a bad command line in the mode roundtrip)
 *   --save-failures dir  the directory the summary is written to as summary.txt, and the written jar of every
 *                        failing run is kept in — what the CI job of the plan saves and uploads of a failing run
 *   --expect-jars &lt;n&gt;    the number of jars the run must find; a full run over the corpus expects 7
 *   exit code: 0 when everything is fine, 1 when there are failures, 2 for a bad command line
 * </pre>
 * A failing jar never stops the sweep. Every failure is counted and classified. In the
 * mode {@code roundtrip}: a jar that cannot be opened as a zip file; a jar a class file of
 * which the model cannot read or the space refuses; a jar that cannot be written; an
 * entry of a jar that differs after the round trip in name, order, content, time, comment
 * or directory flag; a jar without class entries — nothing was round-tripped; and a
 * source with no jar, or with another number of jars than the expected one. In the mode
 * {@code classes} the same six, and one per oracle: a violation of the validator the
 * baseline did not hold; a class file not written again as it was read; a type that
 * still names a class by its old name; a reference inside the jar that resolves outside
 * it; a state of the references that is not the state the renaming expects; a class the
 * virtual machine could initialize before the renaming and can not after it, or the
 * other way round. A class the renaming refuses is no failure of the run: it is left as
 * it is and diagnosed. The summary on stdout ends with {@code RESULT: OK} or
 * {@code RESULT: FAILURES=<n>}, where n is the number of failures; the exit code is 0 or
 * 1, and 2 for a bad command line. What the round trip compares is what the writer
 * promises (see {@link annotate4j.classfile.space.JarWriter}): the names of the entries
 * and their order, the unpacked content, the time to the second, the comment and the
 * directory flag — never the compressed bytes.
 * <p>
 * The sweep is single threaded: the jars of a source are swept one after another.
 *
 * @author Eugene Savin
 */
public class RenameSweep {

    private final static String USAGE = ""
            + "usage: RenameSweep roundtrip [--save-failures <dir>] [--expect-jars <n>] <source>\n"
            + "       RenameSweep classes [--adapt-strings] [--save-failures <dir>] [--expect-jars <n>] <source>\n"
            + "       RenameSweep members [--adapt-strings] [--save-failures <dir>] [--expect-jars <n>] <source>\n"
            + "       RenameSweep families [--adapt-strings] [--save-failures <dir>] [--expect-jars <n>] <source>\n"
            + "  roundtrip            the mode: load every jar, write it back, compare the entries\n"
            + "  classes              the mode: rename every ordinary class of every jar behind the package prefix\n"
            + "                       renamed/, write the jar and ask the oracles of the renaming of it\n"
            + "  members              the mode: rename every field and every private or static method of every jar,\n"
            + "                       one name per member, write the jar and ask the oracles of the renaming of it\n"
            + "  families             the mode: what the mode members renames, and every internal override and\n"
            + "                       selection family of the non-private instance methods, one name per family\n"
            + "  <source>             a .jar or .zip file, or a directory searched recursively for *.jar\n"
            + "  --adapt-strings      a string constant that spells the old name of a renamed class follows it\n"
            + "                       (the three rename modes; a bad command line in the mode roundtrip)\n"
            + "  --save-failures dir  the directory the summary is written to as summary.txt, and the written jar of\n"
            + "                       every failing run is kept in — what a CI job saves and uploads of a failing run\n"
            + "  --expect-jars <n>    the number of jars the run must find; a full run over the corpus expects 7\n"
            + "  exit code: 0 when everything is fine, 1 when there are failures, 2 for a bad command line\n";

    private final static String ROUNDTRIP = "roundtrip";
    private final static String CLASSES = "classes";
    private final static String MEMBERS = "members";
    private final static String FAMILIES = "families";

    private final static String SOURCES = "sources";
    private final static String UNREADABLE = "unreadable jars";
    private final static String LOAD_ERRORS = "load errors";
    private final static String WRITE_ERRORS = "write errors";
    private final static String DIFFERENCES = "entries with differences";
    private final static String NO_CLASSES = "jars without class entries";

    private final static String NEW_VIOLATIONS = "new validator violations";
    private final static String BYTES = "class files not written again as read";
    private final static String STALE_TYPES = "stale types";
    private final static String REFERENCES = "references outside the jar";
    private final static String POST_LINK = "state of the references";
    private final static String VIRTUAL_MACHINE = "virtual machine";

    /** The kinds of failure of the mode {@code classes}, in the order the summary counts them. */
    private final static String[] CLASS_KINDS = {SOURCES, UNREADABLE, LOAD_ERRORS, NO_CLASSES, WRITE_ERRORS, NEW_VIOLATIONS,
            BYTES, STALE_TYPES, REFERENCES, POST_LINK, VIRTUAL_MACHINE};

    /** The kinds of failure in the order the summary counts them. */
    private final static String[] KINDS = {SOURCES, UNREADABLE, LOAD_ERRORS, WRITE_ERRORS, DIFFERENCES, NO_CLASSES};

    public RenameSweep() {
    }

    /**
     * The seam of the tests of the mode {@code classes}: what happens after a jar was
     * renamed and before it is written. The tests change a model through it to see an
     * oracle of the tool fail.
     */
    interface Hook {

        /** Called after the renaming of a jar was applied, before the jar is written. */
        default void afterRenaming(annotate4j.classfile.space.ClassSpace space, java.util.Map<String, String> classes) {
        }
    }

    private Hook hook = new Hook() {
    };

    /** Gives the tool its hook; the tests inject their failures with it. */
    RenameSweep hook(Hook hook) {
        this.hook = java.util.Objects.requireNonNull(hook, "hook");
        return this;
    }

    public static void main(String[] args) {
        // a class file load always logs the injection warnings of core: one per file, thousands
        // per sweep; the sweep prints its summary
        java.util.logging.Logger.getLogger("annotate4j.core").setLevel(java.util.logging.Level.SEVERE);
        int exitCode;
        try {
            exitCode = new RenameSweep().run(args, System.out);
        } catch (IllegalArgumentException e) {
            System.err.println("RenameSweep: " + e.getMessage());
            System.err.print(USAGE);
            exitCode = 2;
        } catch (IOException e) {
            System.err.println("RenameSweep: " + e);
            exitCode = 2;
        }
        System.exit(exitCode);
    }

    /**
     * Runs the mode named on the command line and prints the summary.
     *
     * @param args the command line without the program name
     * @param out  where the summary goes
     * @return the exit code: 0 when everything is fine, 1 when there are failures
     * @throws IllegalArgumentException when the command line or the source is not usable
     * @throws IOException           when the run itself fails
     */
    public int run(String[] args, PrintStream out) throws IOException {
        List<String> operands = new ArrayList<String>();
        Integer expectedJars = null;
        boolean adaptStrings = false;
        Path saveFailures = null;
        for (int i = 0; i < args.length; i++) {
            if ("--adapt-strings".equals(args[i])) {
                adaptStrings = true;
            } else if ("--expect-jars".equals(args[i])) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--expect-jars needs the number of jars the run must find");
                }
                String number = args[++i];
                if (!number.matches("[0-9]+")) {
                    throw new IllegalArgumentException("--expect-jars needs a number of jars, not " + number);
                }
                expectedJars = Integer.valueOf(number);
            } else if ("--save-failures".equals(args[i])) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--save-failures needs the directory the report and the jars"
                            + " of a failing run are saved to");
                }
                String directory = args[++i];
                Path path = Path.of(directory);
                if (Files.exists(path) && !Files.isDirectory(path)) {
                    throw new IllegalArgumentException("--save-failures names a directory the report and the jars"
                            + " of a failing run are saved to, not " + directory);
                }
                saveFailures = path;
            } else if (args[i].startsWith("--")) {
                throw new IllegalArgumentException("unknown option " + args[i]);
            } else {
                operands.add(args[i]);
            }
        }
        if (operands.isEmpty()) {
            throw new IllegalArgumentException("no <mode> given");
        }
        if (!ROUNDTRIP.equals(operands.get(0)) && !CLASSES.equals(operands.get(0))
                && !MEMBERS.equals(operands.get(0)) && !FAMILIES.equals(operands.get(0))) {
            throw new IllegalArgumentException("unknown mode " + operands.get(0) + ", the modes are " + ROUNDTRIP + ", "
                    + CLASSES + ", " + MEMBERS + " and " + FAMILIES);
        }
        if (operands.size() < 2) {
            throw new IllegalArgumentException("no <source> given");
        }
        if (operands.size() > 2) {
            throw new IllegalArgumentException("exactly one <source> is allowed");
        }
        RunContext context = new RunContext(saveFailures);
        try {
            if (CLASSES.equals(operands.get(0))) {
                return new Classes(this, operands.get(1), expectedJars, adaptStrings, context, out).sweep();
            }
            if (MEMBERS.equals(operands.get(0)) || FAMILIES.equals(operands.get(0))) {
                return new MembersMode(this, operands.get(1), expectedJars, adaptStrings,
                        FAMILIES.equals(operands.get(0)), context, out).sweep();
            }
            if (adaptStrings) {
                throw new IllegalArgumentException("the option --adapt-strings belongs to the mode " + CLASSES);
            }
            return new RoundTrip(operands.get(1), expectedJars, context, out).sweep();
        } finally {
            context.close();
        }
    }

    /**
     * Compares the original jar with the written one at the level the writer promises:
     * the names of the entries and their order, the content, the time to the second,
     * the comment, the directory flag. Each difference names the entry.
     */
    static List<String> compare(Path expected, Path actual) throws IOException {
        List<String> differences = new ArrayList<String>();
        try (ZipFile left = new ZipFile(expected.toFile()); ZipFile right = new ZipFile(actual.toFile())) {
            List<ZipEntry> before = list(left);
            List<ZipEntry> after = list(right);
            if (before.size() != after.size()) {
                differences.add(before.size() + " entries expected, " + after.size() + " written");
            }
            for (int i = 0; i < Math.min(before.size(), after.size()); i++) {
                ZipEntry a = before.get(i);
                ZipEntry b = after.get(i);
                if (!a.getName().equals(b.getName())) {
                    differences.add("entry #" + i + ": expected " + a.getName() + ", written " + b.getName());
                    continue;
                }
                if (a.isDirectory() != b.isDirectory()) {
                    differences.add(a.getName() + ": a directory in the original, a file in the output, or the other way round");
                    continue;
                }
                if (!a.isDirectory()) {
                    byte[] x = content(left, a);
                    byte[] y = content(right, b);
                    if (!Arrays.equals(x, y)) {
                        differences.add(a.getName() + ": the content differs, " + y.length + " bytes written instead of " + x.length
                                + (x.length == y.length ? ", first difference at offset " + ImageSweep.firstDifference(y, x) : ""));
                    }
                }
                if (a.getLastModifiedTime().toInstant().getEpochSecond() != b.getLastModifiedTime().toInstant().getEpochSecond()) {
                    differences.add(a.getName() + ": the time differs, " + b.getLastModifiedTime() + " written instead of "
                            + a.getLastModifiedTime());
                }
                if (!java.util.Objects.equals(a.getComment(), b.getComment())) {
                    differences.add(a.getName() + ": the comment differs, " + b.getComment() + " written instead of " + a.getComment());
                }
            }
        }
        return differences;
    }

    /** The entries of a jar in the order of its central directory. */
    private static List<ZipEntry> list(ZipFile zip) {
        List<ZipEntry> entries = new ArrayList<ZipEntry>();
        for (ZipEntry entry : Collections.list(zip.entries())) {
            entries.add(entry);
        }
        return entries;
    }

    private static byte[] content(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    /** The mode {@code roundtrip} over one source. */
    private static final class RoundTrip {

        private final String source;
        private final Integer expectedJars;
        private final RunContext context;
        private final PrintStream out;
        private final Map<String, ProblemKinds> failures = new LinkedHashMap<String, ProblemKinds>();
        private int jars;
        private int ok;
        private int classEntries;
        private int baseEntries;
        private int versionedEntries;

        RoundTrip(String source, Integer expectedJars, RunContext context, PrintStream out) {
            this.source = source;
            this.expectedJars = expectedJars;
            this.context = context;
            this.out = out;
            for (String kind : KINDS) {
                failures.put(kind, new ProblemKinds());
            }
        }

        int sweep() throws IOException {
            List<Path> found = jars();
            this.jars = found.size();
            if (found.isEmpty()) {
                add(SOURCES, "no jar under the source", source + " holds no *.jar file: nothing was round-tripped");
            }
            if (expectedJars != null && expectedJars != found.size()) {
                add(SOURCES, "another number of jars than expected",
                        source + ": " + found.size() + " jar" + (found.size() == 1 ? "" : "s") + " found, expected " + expectedJars);
            }
            Path written = Files.createTempDirectory("rename-sweep");
            try {
                int ordinal = 0;
                for (Path jar : found) {
                    Path target = written.resolve(ordinal + ".jar");
                    int before = total();
                    sweep(jar, target);
                    if (total() > before) {
                        context.keepJar(ordinal, jar, target);
                    }
                    ordinal++;
                }
            } finally {
                delete(written);
            }
            int total = total();
            printSummary(total);
            return total == 0 ? 0 : 1;
        }

        /** The jars of the source: the file itself, or every {@code *.jar} under the directory by path. */
        private List<Path> jars() throws IOException {
            return jarsOf(source);
        }

        /** One jar: open it, load it, write it, compare the two. Every step may fail; nothing stops the sweep. */
        private void sweep(Path jar, Path written) {
            List<ZipEntry> entries;
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                entries = list(zip);
            } catch (IOException | RuntimeException failure) {
                add(UNREADABLE, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            count(entries);
            ClassSpace space;
            try {
                space = ClassSpace.load(jar);
            } catch (FieldReadException | IOException | RuntimeException failure) {
                add(LOAD_ERRORS, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            if (space.entries().stream().noneMatch(StoredEntry::isClassFile)) {
                add(NO_CLASSES, "no class entries", jar + ": the jar holds no class entry, nothing was round-tripped");
                return;
            }
            try {
                space.write(written);
            } catch (FieldWriteException | IOException | RuntimeException failure) {
                add(WRITE_ERRORS, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            List<String> differences;
            try {
                differences = compare(jar, written);
            } catch (IOException | RuntimeException failure) {
                add(WRITE_ERRORS, ImageSweep.kindOf(failure), jar + ": the written jar cannot be read back: " + failure.getMessage());
                return;
            }
            if (differences.isEmpty()) {
                ok++;
            }
            for (String difference : differences) {
                int colon = difference.indexOf(": ");
                String kind = colon < 0 ? difference : difference.substring(colon + 2);
                add(DIFFERENCES, kind.replaceAll("(?<![\\p{L}_])\\d+(?![\\p{L}_])", "N"), jar + "!" + difference);
            }
        }

        /** The physical class entries of the jar: the base ones, and the versioned ones under META-INF/versions/. */
        private void count(List<ZipEntry> entries) {
            for (ZipEntry entry : entries) {
                if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                    classEntries++;
                    if (entry.getName().startsWith("META-INF/versions/")) {
                        versionedEntries++;
                    } else {
                        baseEntries++;
                    }
                }
            }
        }

        private void add(String kind, String problem, String example) {
            failures.get(kind).add(problem, example);
        }

        private int total() {
            int total = 0;
            for (ProblemKinds kinds : failures.values()) {
                total += kinds.total();
            }
            return total;
        }

        private int count(String kind) {
            return failures.get(kind).total();
        }

        private void printSummary(int total) {
            StringBuilder text = new StringBuilder();
            java.io.ByteArrayOutputStream capture = new java.io.ByteArrayOutputStream();
            PrintStream into = new PrintStream(capture, true, java.nio.charset.StandardCharsets.UTF_8);
            text.append("mode: ").append(ROUNDTRIP).append('\n');
            text.append("source: ").append(source).append('\n');
            text.append("jars: ").append(jars).append(" found")
                    .append(expectedJars == null ? "" : ", expected " + expectedJars).append('\n');
            text.append("class entries: ").append(classEntries).append(" (base ").append(baseEntries)
                    .append(", multi-release ").append(versionedEntries).append(")\n");
            text.append("jars round-tripped without differences: ").append(ok).append('\n');
            StringBuilder line = new StringBuilder("failures: ").append(total).append(" (");
            for (int i = 0; i < KINDS.length; i++) {
                line.append(i == 0 ? "" : ", ").append(KINDS[i]).append(": ").append(count(KINDS[i]));
            }
            text.append(line).append(")\n");
            text.append("--- failures by kind\n");
            boolean any = false;
            for (String kind : KINDS) {
                ProblemKinds kinds = failures.get(kind);
                if (kinds.isEmpty()) {
                    continue;
                }
                any = true;
                text.append(kind).append(": ").append(kinds.total()).append('\n');
                capture.reset();
                kinds.print(into);
                text.append(capture.toString(java.nio.charset.StandardCharsets.UTF_8));
            }
            if (!any) {
                text.append("none\n");
            }
            text.append(total == 0 ? "RESULT: OK" : "RESULT: FAILURES=" + total).append('\n');
            String summary = text.toString();
            out.print(summary);
            context.saveReport(summary);
        }

        private static void delete(Path directory) throws IOException {
            Files.walkFileTree(directory, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                    if (failure != null) {
                        throw failure;
                    }
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }

    /** The jars of a source: the file itself, or every {@code *.jar} under the directory by path. */
    private static List<Path> jarsOf(String source) throws IOException {
        Path path = Path.of(source);
        String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (Files.isDirectory(path)) {
            try (Stream<Path> files = Files.walk(path)) {
                return files.filter(Files::isRegularFile)
                        .filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                        .sorted().toList();
            }
        }
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("no such file or directory: " + source);
        }
        if (!name.endsWith(".jar") && !name.endsWith(".zip")) {
            throw new IllegalArgumentException("the source is a .jar or .zip file or a directory of *.jar: " + source);
        }
        return List.of(path);
    }

    /**
     * What one run of a mode shares: the directory the report and the jars of a failing
     * run are saved to when the option {@code --save-failures} names one, and the peak
     * heap the run observed. The CI job of the plan saves both of a failing run.
     */
    private static final class RunContext {

        private final Path saveFailures;
        private final PeakHeap heap = new PeakHeap();

        RunContext(Path saveFailures) throws IOException {
            this.saveFailures = saveFailures;
            if (saveFailures != null) {
                Files.createDirectories(saveFailures);
            }
        }

        /** Keeps the written jar of a failing run next to the report, named after the source jar. */
        void keepJar(int ordinal, Path sourceJar, Path writtenJar) {
            if (saveFailures == null || !Files.exists(writtenJar)) {
                return;
            }
            Path target = saveFailures.resolve(ordinal + "-" + sourceJar.getFileName());
            try {
                Files.copy(writtenJar, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException failure) {
                System.err.println("RenameSweep: the jar " + writtenJar + " is not kept in " + saveFailures + ": "
                        + failure.getMessage());
            }
        }

        /** Saves the summary next to the jars kept: the report the CI job uploads. */
        void saveReport(String summary) {
            if (saveFailures == null) {
                return;
            }
            try {
                Files.writeString(saveFailures.resolve("summary.txt"), summary);
            } catch (IOException failure) {
                System.err.println("RenameSweep: the report is not saved in " + saveFailures + ": " + failure.getMessage());
            }
        }

        /** The peak heap the run observed, in whole megabytes. */
        long peakHeapMb() {
            return (heap.peakBytes() + (1 << 20) - 1) / (1 << 20);
        }

        void close() {
            heap.close();
        }
    }

    /**
     * Samples the used heap of the virtual machine while a run lasts: the peak the
     * summary reports is the largest sample. The sampler is a daemon thread that reads
     * the heap every 25 milliseconds; the last sample is taken when the peak is asked
     * for, so a short run is never reported as an empty one.
     */
    private static final class PeakHeap {

        private final java.util.concurrent.ScheduledExecutorService executor;
        private final java.util.concurrent.atomic.AtomicLong peak = new java.util.concurrent.atomic.AtomicLong();

        PeakHeap() {
            executor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "rename-sweep-heap");
                thread.setDaemon(true);
                return thread;
            });
            executor.scheduleWithFixedDelay(() -> peak.accumulateAndGet(used(), Math::max),
                    25, 25, java.util.concurrent.TimeUnit.MILLISECONDS);
        }

        private static long used() {
            Runtime runtime = Runtime.getRuntime();
            return runtime.totalMemory() - runtime.freeMemory();
        }

        long peakBytes() {
            return Math.max(peak.get(), used());
        }

        void close() {
            executor.shutdownNow();
        }
    }

    /** A duration in whole milliseconds, rounded up. */
    private static long ms(long nanos) {
        return (nanos + 999_999) / 1_000_000;
    }

    /** The timings line of the three rename modes: the six phases of one run of a mode. */
    private static String timingsLine(long loadNs, long linkNs, long checkNs, long applyNs, long writeNs, long verifyNs) {
        return "timings: load " + ms(loadNs) + " ms, link " + ms(linkNs) + " ms, check " + ms(checkNs)
                + " ms, apply " + ms(applyNs) + " ms, write " + ms(writeNs) + " ms, verify " + ms(verifyNs) + " ms";
    }

    /**
     * The positions of the constant pools of the class files of the space: what the
     * report compares across the application to count the entries the renaming added.
     */
    private static long poolPositions(ClassSpace space) {
        long total = 0;
        for (ClassFileEntry file : space.linker().files()) {
            List<ConstantPoolItem> pool = file.classFile().getConstantPoolList();
            total += pool == null ? 0 : pool.size();
        }
        return total;
    }

    /**
     * The mode {@code classes} over one source: every ordinary class of every jar is
     * renamed behind the package prefix {@code renamed/} and the jar is written, and the
     * oracles of the renaming are asked of the jar written. A class the renaming can not
     * be applied for is diagnosed and left as it is; a failure of an oracle is a failure
     * of the run.
     */
    private static final class Classes {

        /** The prefix every class of the jar is renamed behind. */
        private static final String PREFIX = "renamed/";
        /** How much of a problem the examples of a kind print. */
        private static final int EXAMPLE = 200;

        private final RenameSweep tool;
        private final String source;
        private final Integer expectedJars;
        private final RenameOptions options;
        private final RunContext context;
        private final PrintStream out;
        private final Map<String, ProblemKinds> failures = new LinkedHashMap<String, ProblemKinds>();
        private final Map<String, Integer> warnings = new TreeMap<String, Integer>();
        private final List<String> diagnoses = new ArrayList<String>();
        private int jars;
        private int candidates;
        private int renamed;
        private int rejected;
        private int adapted;
        private int files;
        private int views;
        private int notInitializedBefore;
        private int notInitializedAfter;
        private long loadNs;
        private long linkNs;
        private long checkNs;
        private long applyNs;
        private long writeNs;
        private long verifyNs;
        private long sites;
        private long copies;
        private long requests;

        Classes(RenameSweep tool, String source, Integer expectedJars, boolean adaptStrings, RunContext context,
                PrintStream out) {
            this.tool = tool;
            this.source = source;
            this.expectedJars = expectedJars;
            this.options = adaptStrings ? RenameOptions.defaults().adaptClassStrings(true) : RenameOptions.defaults();
            this.context = context;
            this.out = out;
            for (String kind : CLASS_KINDS) {
                failures.put(kind, new ProblemKinds());
            }
        }

        int sweep() throws IOException {
            List<Path> found = jarsOf(source);
            this.jars = found.size();
            if (found.isEmpty()) {
                add(SOURCES, "no jar under the source", source + " holds no *.jar file: nothing was renamed");
            }
            if (expectedJars != null && expectedJars != found.size()) {
                add(SOURCES, "another number of jars than expected",
                        source + ": " + found.size() + " jar" + (found.size() == 1 ? "" : "s") + " found, expected " + expectedJars);
            }
            Path written = Files.createTempDirectory("rename-sweep-classes");
            try {
                int ordinal = 0;
                for (Path jar : found) {
                    Path target = written.resolve(ordinal + ".jar");
                    int before = total();
                    sweep(jar, target);
                    if (total() > before) {
                        context.keepJar(ordinal, jar, target);
                    }
                    ordinal++;
                }
            } finally {
                RoundTrip.delete(written);
            }
            int total = total();
            printSummary(total);
            return total == 0 ? 0 : 1;
        }

        /** One jar: load it, rename what can be renamed, write it, ask the oracles. Every step may fail. */
        private void sweep(Path jar, Path written) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                if (Collections.list(zip.entries()).stream().noneMatch(entry -> !entry.isDirectory()
                        && entry.getName().endsWith(".class"))) {
                    add(NO_CLASSES, "no class entries", jar + ": the jar holds no class entry, nothing was renamed");
                    return;
                }
            } catch (IOException | RuntimeException failure) {
                add(UNREADABLE, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            ClassSpace space;
            long started = System.nanoTime();
            try {
                space = ClassSpace.load(jar);
            } catch (FieldReadException | IOException | RuntimeException failure) {
                add(LOAD_ERRORS, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            loadNs += System.nanoTime() - started;
            // every ordinary class is a candidate
            Map<String, String> classes = new LinkedHashMap<String, String>();
            for (ClassNode node : space.classes()) {
                if (!node.isModule()) {
                    classes.put(node.name(), PREFIX + node.name());
                }
            }
            if (classes.isEmpty()) {
                add(NO_CLASSES, "no class to rename", jar + ": the jar holds only module descriptors");
                return;
            }
            candidates += classes.size();
            // the linker walk of every file of the space: what the report counts as its sites
            started = System.nanoTime();
            long fileSites = 0;
            for (ClassFileEntry file : space.linker().files()) {
                fileSites += space.linker().file(file).sites().size();
            }
            linkNs += System.nanoTime() - started;
            sites += fileSites;
            started = System.nanoTime();
            RenameOracles.Baseline baseline = RenameOracles.baseline(space);
            List<String> order = new ArrayList<String>(classes.keySet());
            Collections.sort(order);
            Map<String, String> before = RenameOracles.initializationFailures(jar, order);
            verifyNs += System.nanoTime() - started;
            notInitializedBefore += before.size();

            // What can be applied: a candidate the renaming refuses is diagnosed and left as it
            // is, and the rest is asked again, until the check passes or nothing is left.
            Map<String, String> remaining = new LinkedHashMap<String, String>(classes);
            Map<String, List<RenameProblem>> diagnosed = new TreeMap<String, List<RenameProblem>>();
            RenameReport report = check(space, remaining);
            while (report.hasErrors() && !remaining.isEmpty()) {
                List<String> suspects = suspects(report, remaining);
                Map<String, List<RenameProblem>> refused = refused(space, remaining, suspects);
                if (refused.isEmpty() && suspects.size() < remaining.size()) {
                    // the suspects pass alone: the error in the file of one of them is caused by
                    // another candidate, which an own file does not point at
                    refused = refused(space, remaining, remaining.keySet());
                }
                if (refused.isEmpty()) {
                    // every candidate passes alone and they fail together: none of them is applied
                    for (String name : remaining.keySet()) {
                        refused.put(name, errors(report));
                    }
                }
                for (Map.Entry<String, List<RenameProblem>> entry : refused.entrySet()) {
                    diagnosed.put(entry.getKey(), entry.getValue());
                    remaining.remove(entry.getKey());
                }
                if (!remaining.isEmpty()) {
                    report = check(space, remaining);
                }
            }
            rejected += diagnosed.size();
            for (Map.Entry<String, List<RenameProblem>> entry : diagnosed.entrySet()) {
                StringBuilder line = new StringBuilder(String.valueOf(jar.getFileName())).append(": ").append(entry.getKey()).append(" is left as it is:");
                for (RenameProblem problem : entry.getValue()) {
                    line.append(" [").append(problem.code()).append("] ").append(withoutPath(problem.location())).append(": ")
                            .append(cut(problem.message()));
                }
                diagnoses.add(line.toString());
            }
            if (remaining.isEmpty()) {
                return;         // nothing was applied: there is nothing to check
            }
            long poolBefore = poolPositions(space);
            Renamer applying = renamer(space, remaining);
            started = System.nanoTime();
            applying.check();
            LinkSnapshot expected = RenameOracles.expectedState(space.linker().snapshot(), remaining);
            checkNs += System.nanoTime() - started;
            started = System.nanoTime();
            report = applying.apply();
            if (report.hasErrors()) {
                add(WRITE_ERRORS, "the renaming is refused", jar + ": " + errors(report));
                return;
            }
            applyNs += System.nanoTime() - started;
            copies += poolPositions(space) - poolBefore;
            renamed += remaining.size();
            requests += remaining.size();
            for (RenameChange change : report.renames()) {
                if (change.kind().equals(RenameChange.STRING)) {
                    adapted++;
                }
            }
            for (RenameProblem problem : report.problems()) {
                warnings.merge(problem.code(), 1, Integer::sum);
            }
            views += space.linker().views().size();
            tool.hook.afterRenaming(space, remaining);
            started = System.nanoTime();
            try {
                space.write(written);
            } catch (FieldWriteException | IOException | RuntimeException failure) {
                add(WRITE_ERRORS, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            } finally {
                writeNs += System.nanoTime() - started;
            }
            started = System.nanoTime();
            ClassSpace reloaded;
            try {
                reloaded = ClassSpace.load(written);
            } catch (FieldReadException | IOException | RuntimeException failure) {
                verifyNs += System.nanoTime() - started;
                add(BYTES, "the written jar can not be read back: " + ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            Map<String, String> oldByNew = new LinkedHashMap<String, String>();
            for (Map.Entry<String, String> entry : remaining.entrySet()) {
                oldByNew.put(entry.getValue(), entry.getKey());
            }
            for (StoredEntry stored : reloaded.entries()) {
                files += stored instanceof ClassFileEntry ? 1 : 0;
            }
            count(NEW_VIOLATIONS, jar.toString(), RenameOracles.newViolations(baseline, RenameOracles.state(reloaded, oldByNew)));
            count(BYTES, jar.toString(), RenameOracles.redumpDifferences(reloaded));
            count(STALE_TYPES, jar.toString(), RenameOracles.staleTypes(reloaded, remaining));
            count(REFERENCES, jar.toString(), RenameOracles.referencesOutside(reloaded, remaining));
            count(POST_LINK, jar.toString(), RenameOracles.postLinkDifferences(expected, space.linker().snapshot()));
            verifyNs += System.nanoTime() - started;

            // the virtual machine: the classes that can not be initialized before the renaming and after it
            Map<String, String> after = new LinkedHashMap<String, String>();
            List<String> names = new ArrayList<String>();
            for (String old : order) {
                names.add(remaining.getOrDefault(old, old));
            }
            started = System.nanoTime();
            for (Map.Entry<String, String> failure : RenameOracles.initializationFailures(written, names).entrySet()) {
                after.put(oldByNew.getOrDefault(failure.getKey(), failure.getKey()), failure.getValue());
            }
            verifyNs += System.nanoTime() - started;
            notInitializedAfter += after.size();
            for (Map.Entry<String, String> failure : before.entrySet()) {
                if (!after.containsKey(failure.getKey())) {
                    add(VIRTUAL_MACHINE, "a class the virtual machine could not initialize before the renaming",
                            jar + ": the class " + failure.getKey() + " could not be initialized before the renaming ("
                                    + failure.getValue() + ") and can be after it");
                }
            }
            for (Map.Entry<String, String> failure : after.entrySet()) {
                if (!before.containsKey(failure.getKey())) {
                    add(VIRTUAL_MACHINE, "a class the virtual machine can not initialize after the renaming",
                            jar + ": the class " + failure.getKey() + " can not be initialized after the renaming ("
                                    + failure.getValue() + ") and could be before it");
                }
            }
        }

        private Renamer renamer(ClassSpace space, Map<String, String> classes) {
            Renamer renamer = new Renamer(space, options);
            for (Map.Entry<String, String> entry : classes.entrySet()) {
                renamer.renameClass(entry.getKey(), entry.getValue());
            }
            return renamer;
        }

        /** The report of a check of the classes; empty when there are none. */
        private RenameReport check(ClassSpace space, Map<String, String> classes) {
            long started = System.nanoTime();
            try {
                return renamer(space, classes).check();
            } finally {
                checkNs += System.nanoTime() - started;
            }
        }

        /**
         * The candidates a check of all the rest makes suspect: those whose own file
         * carries an error; every candidate when no own file does — the error is in a
         * file that no candidate owns, and any of them may cause it.
         */
        private static List<String> suspects(RenameReport report, Map<String, String> remaining) {
            Set<String> files = new LinkedHashSet<String>();
            for (RenameProblem problem : report.problems()) {
                String file = fileOf(problem.location());
                if (problem.isError() && remaining.containsKey(file)) {
                    files.add(file);
                }
            }
            return files.isEmpty() ? new ArrayList<String>(remaining.keySet()) : new ArrayList<String>(files);
        }

        /**
         * The suspects that are refused when they are checked alone: one that fails alone
         * can not be renamed in this jar whatever the others do. A suspect may also be the
         * class whose file another candidate needs an entry in: it passes alone and stays.
         */
        private Map<String, List<RenameProblem>> refused(ClassSpace space, Map<String, String> remaining, Collection<String> suspects) {
            long started = System.nanoTime();
            try {
                Map<String, List<RenameProblem>> refused = new LinkedHashMap<String, List<RenameProblem>>();
                for (String name : suspects) {
                    List<RenameProblem> errors = errors(renamer(space, Map.of(name, remaining.get(name))).check());
                    if (!errors.isEmpty()) {
                        refused.put(name, errors);
                    }
                }
                return refused;
            } finally {
                checkNs += System.nanoTime() - started;
            }
        }

        private static List<RenameProblem> errors(RenameReport report) {
            List<RenameProblem> errors = new ArrayList<RenameProblem>();
            for (RenameProblem problem : report.problems()) {
                if (problem.isError()) {
                    errors.add(problem);
                }
            }
            return errors;
        }

        /** The binary name a location starts with, or the whole location when it starts with no class. */
        private static String fileOf(String location) {
            int at = location.indexOf('@');
            return at > 0 ? location.substring(0, at) : location;
        }

        /** The location without the path of the jar and of the file it names in parentheses. */
        private static String withoutPath(String location) {
            int open = location.indexOf(" (");
            int close = open < 0 ? -1 : location.indexOf(')', open);
            return close < 0 ? location : location.substring(0, open) + location.substring(close + 1);
        }

        private static String cut(String message) {
            return message.length() <= EXAMPLE ? message : message.substring(0, EXAMPLE) + "...";
        }

        private void add(String kind, String problem, String example) {
            failures.get(kind).add(problem, example);
        }

        /** Counts every line an oracle found as a failure of the kind. */
        private void count(String kind, String jar, List<String> lines) {
            for (String line : lines) {
                add(kind, line.replaceAll("[0-9]+", "N"), jar + ": " + line.substring(0, Math.min(line.length(), EXAMPLE)));
            }
        }

        private int total() {
            int total = 0;
            for (ProblemKinds kinds : failures.values()) {
                total += kinds.total();
            }
            return total;
        }

        private void printSummary(int total) {
            StringBuilder text = new StringBuilder();
            java.io.ByteArrayOutputStream capture = new java.io.ByteArrayOutputStream();
            PrintStream into = new PrintStream(capture, true, java.nio.charset.StandardCharsets.UTF_8);
            text.append("mode: ").append(CLASSES).append('\n');
            text.append("source: ").append(source).append('\n');
            text.append("jars: ").append(jars).append(" found")
                    .append(expectedJars == null ? "" : ", expected " + expectedJars).append('\n');
            text.append("string constants adapted: ").append(adapted)
                    .append(options.adaptClassStrings() ? "" : " (the option --adapt-strings is off)").append('\n');
            text.append("classes: ").append(candidates).append(" candidates, ").append(renamed).append(" renamed, ")
                    .append(rejected).append(" diagnosed rejected\n");
            text.append("class files written and read again: ").append(files).append('\n');
            text.append("runtime views of the spaces: ").append(views).append('\n');
            text.append(timingsLine(loadNs, linkNs, checkNs, applyNs, writeNs, verifyNs)).append('\n');
            text.append("sites: ").append(sites).append(" reference sites\n");
            text.append("copies: ").append(copies).append(" pool entries added\n");
            text.append("requests: ").append(requests).append(" rename requests\n");
            text.append("peak heap: ").append(context.peakHeapMb()).append(" MB\n");
            text.append("warnings: ").append(warnings).append('\n');
            text.append("classes the virtual machine could not initialize: ").append(notInitializedBefore)
                    .append(" before the renaming, ").append(notInitializedAfter).append(" after it\n");
            StringBuilder line = new StringBuilder("failures: ").append(total).append(" (");
            for (int i = 0; i < CLASS_KINDS.length; i++) {
                line.append(i == 0 ? "" : ", ").append(CLASS_KINDS[i]).append(": ").append(failures.get(CLASS_KINDS[i]).total());
            }
            text.append(line).append(")\n");
            text.append("--- failures by kind\n");
            boolean any = false;
            for (String kind : CLASS_KINDS) {
                ProblemKinds kinds = failures.get(kind);
                if (kinds.isEmpty()) {
                    continue;
                }
                any = true;
                text.append(kind).append(": ").append(kinds.total()).append('\n');
                capture.reset();
                kinds.print(into);
                text.append(capture.toString(java.nio.charset.StandardCharsets.UTF_8));
            }
            if (!any) {
                text.append("none\n");
            }
            text.append("--- diagnosed rejected classes\n");
            if (diagnoses.isEmpty()) {
                text.append("none\n");
            }
            for (String diagnosis : diagnoses) {
                text.append(diagnosis).append('\n');
            }
            text.append(total == 0 ? "RESULT: OK" : "RESULT: FAILURES=" + total).append('\n');
            String summary = text.toString();
            out.print(summary);
            context.saveReport(summary);
        }
    }

    /**
     * The modes {@code members} and {@code families}: every field and every private or
     * static method of every jar — and, in the mode {@code families}, every internal
     * override and selection family of the non-private instance methods — is renamed, one
     * name per member or per family, and the oracles of a renaming are asked of the jar
     * written. A member or a family the mechanism refuses is diagnosed with the code the
     * plan refuses it with and is left as it is, and what a stream or the launcher finds
     * by its name is left as it is with its warning: the run asks the oracles of what the
     * class files alone keep.
     */
    private static final class MembersMode {

        private static final String MEMBER_PREFIX = "zzrnm";
        private static final String FAMILY_PREFIX = "zzfam";
        private static final int EXAMPLE = 200;

        private final RenameSweep tool;
        private final String source;
        private final Integer expectedJars;
        private final RenameOptions options;
        private final boolean families;
        private final RunContext context;
        private final PrintStream out;
        private final Map<String, ProblemKinds> failures = new LinkedHashMap<String, ProblemKinds>();
        private final Map<String, Integer> warnings = new TreeMap<String, Integer>();
        private final List<String> diagnoses = new ArrayList<String>();
        private int jars;
        private int candidates;
        private int renamed;
        private int rejected;
        private int familyRequests;
        private int familyCandidates;
        private int requests;
        private int files;
        private int views;
        private int notInitializedBefore;
        private int notInitializedAfter;
        private long requestsTotal;
        private long loadNs;
        private long linkNs;
        private long checkNs;
        private long applyNs;
        private long writeNs;
        private long verifyNs;
        private long sites;
        private long copies;

        MembersMode(RenameSweep tool, String source, Integer expectedJars, boolean adaptStrings, boolean families,
                    RunContext context, PrintStream out) {
            this.tool = tool;
            this.source = source;
            this.expectedJars = expectedJars;
            this.options = adaptStrings ? RenameOptions.defaults().adaptClassStrings(true) : RenameOptions.defaults();
            this.families = families;
            this.context = context;
            this.out = out;
            for (String kind : CLASS_KINDS) {
                failures.put(kind, new ProblemKinds());
            }
        }

        int sweep() throws IOException {
            List<Path> found = jarsOf(source);
            this.jars = found.size();
            if (found.isEmpty()) {
                add(SOURCES, "no jar under the source", source + " holds no *.jar file: nothing was renamed");
            }
            if (expectedJars != null && expectedJars != found.size()) {
                add(SOURCES, "another number of jars than expected", source + ": " + found.size() + " jar"
                        + (found.size() == 1 ? "" : "s") + " found, expected " + expectedJars);
            }
            Path written = Files.createTempDirectory("rename-sweep-members");
            try {
                int ordinal = 0;
                for (Path jar : found) {
                    Path target = written.resolve(ordinal + ".jar");
                    int before = total();
                    sweep(jar, target);
                    if (total() > before) {
                        context.keepJar(ordinal, jar, target);
                    }
                    ordinal++;
                }
            } finally {
                RoundTrip.delete(written);
            }
            int total = total();
            printSummary(total);
            return total == 0 ? 0 : 1;
        }

        /** One jar: load it, rename the members that can be renamed, write it, ask the oracles. */
        private void sweep(Path jar, Path written) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                if (Collections.list(zip.entries()).stream().noneMatch(entry -> !entry.isDirectory()
                        && entry.getName().endsWith(".class"))) {
                    add(NO_CLASSES, "no class entries", jar + ": the jar holds no class entry, nothing was renamed");
                    return;
                }
            } catch (IOException | RuntimeException failure) {
                add(UNREADABLE, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            ClassSpace space;
            long started = System.nanoTime();
            try {
                space = ClassSpace.load(jar);
            } catch (FieldReadException | IOException | RuntimeException failure) {
                add(LOAD_ERRORS, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            loadNs += System.nanoTime() - started;
            List<String> order = new ArrayList<String>();
            for (ClassNode node : space.classes()) {
                if (!node.isModule()) {
                    order.add(node.name());
                }
            }
            if (order.isEmpty()) {
                add(NO_CLASSES, "no class to rename", jar + ": the jar holds only module descriptors");
                return;
            }
            Collections.sort(order);
            // the linker walk of every file of the space: what the report counts as its sites
            started = System.nanoTime();
            long fileSites = 0;
            for (ClassFileEntry file : space.linker().files()) {
                fileSites += space.linker().file(file).sites().size();
            }
            linkNs += System.nanoTime() - started;
            sites += fileSites;
            started = System.nanoTime();
            RenameOracles.Baseline baseline = RenameOracles.baseline(space);
            Map<String, String> before = RenameOracles.initializationFailures(jar, order);
            verifyNs += System.nanoTime() - started;
            notInitializedBefore += before.size();

            // what can be applied: a member or a family the renaming refuses is diagnosed and left as it is,
            // and what a stream or the launcher finds by its name stays as it is, with its warning
            Set<String> refused = new LinkedHashSet<String>();
            Renamer renamer = renamer(space, refused);
            started = System.nanoTime();
            RenameReport report = renamer.check();
            int rounds = 0;
            while (rounds < 12 && (report.hasErrors() || !report.problems(RenameProblem.LOOKED_UP_BY_NAME).isEmpty())) {
                rounds++;
                int beforeRefused = refused.size();
                refused.addAll(namedMembers(report));
                refused.addAll(warnedMembers(report));
                if (refused.size() == beforeRefused) {
                    break;          // the errors and the warnings name nothing new: the set is what it is
                }
                renamer = renamer(space, refused);
                report = renamer.check();
            }
            checkNs += System.nanoTime() - started;
            candidates += candidates(space, refused);
            if (report.hasErrors()) {
                add(WRITE_ERRORS, "the renaming is refused", jar + ": " + errors(report));
                return;
            }
            if (requests == 0) {
                // nothing of the jar was applied: everything it offers is refused, and there is no state to expect
                for (String key : refused) {
                    rejected++;
                    diagnoses.add(jar.getFileName() + ": the member " + key + " is left as it is");
                }
                return;
            }
            for (String key : refused) {
                rejected++;
                diagnoses.add(jar.getFileName() + ": the member " + key + " is left as it is");
            }
            long poolBefore = poolPositions(space);
            started = System.nanoTime();
            LinkSnapshot expected = renamer.expectedState();
            checkNs += System.nanoTime() - started;
            started = System.nanoTime();
            report = renamer.apply();
            if (report.hasErrors()) {
                add(WRITE_ERRORS, "the renaming is refused", jar + ": " + errors(report));
                return;
            }
            applyNs += System.nanoTime() - started;
            copies += poolPositions(space) - poolBefore;
            renamed += requests;
            requestsTotal += requests;
            for (RenameProblem problem : report.problems()) {
                warnings.merge(problem.code(), 1, Integer::sum);
            }
            views += space.linker().views().size();
            try {
                started = System.nanoTime();
                space.write(written);
                writeNs += System.nanoTime() - started;
            } catch (FieldWriteException | IOException | RuntimeException failure) {
                add(WRITE_ERRORS, ImageSweep.kindOf(failure), jar + ": " + failure.getMessage());
                return;
            }
            started = System.nanoTime();
            ClassSpace reloaded;
            try {
                reloaded = ClassSpace.load(written);
            } catch (FieldReadException | IOException | RuntimeException failure) {
                verifyNs += System.nanoTime() - started;
                add(BYTES, "the written jar can not be read back: " + ImageSweep.kindOf(failure),
                        jar + ": " + failure.getMessage());
                return;
            }
            for (StoredEntry stored : reloaded.entries()) {
                files += stored instanceof ClassFileEntry ? 1 : 0;
            }
            count(NEW_VIOLATIONS, jar.toString(), RenameOracles.newViolations(baseline, RenameOracles.state(reloaded, Map.of())));
            count(BYTES, jar.toString(), RenameOracles.redumpDifferences(reloaded));
            count(POST_LINK, jar.toString(), RenameOracles.postLinkDifferences(expected, space.linker().snapshot()));
            verifyNs += System.nanoTime() - started;

            // the virtual machine: the classes that can not be initialized before the renaming and after it
            started = System.nanoTime();
            Map<String, String> after = RenameOracles.initializationFailures(written, order);
            verifyNs += System.nanoTime() - started;
            notInitializedAfter += after.size();
            for (Map.Entry<String, String> failure : before.entrySet()) {
                if (!after.containsKey(failure.getKey())) {
                    add(VIRTUAL_MACHINE, "a class the virtual machine could not initialize before the renaming",
                            jar + ": the class " + failure.getKey() + " could not be initialized before the renaming ("
                                    + failure.getValue() + ") and can be after it");
                }
            }
            for (Map.Entry<String, String> failure : after.entrySet()) {
                if (!before.containsKey(failure.getKey())) {
                    add(VIRTUAL_MACHINE, "a class the virtual machine can not initialize after the renaming",
                            jar + ": the class " + failure.getKey() + " can not be initialized after the renaming ("
                                    + failure.getValue() + ") and could be before it");
                }
            }
        }

        /** The renamer of the set: every member and family but the refused ones, each with the name of its own. */
        private Renamer renamer(ClassSpace space, Set<String> refused) {
            Renamer renamer = new Renamer(space, options);
            int ordinal = 0;
            Set<String> logicalMembers = new LinkedHashSet<String>();
            for (ClassNode node : space.classes()) {
                if (node.isModule()) {
                    continue;
                }
                for (ClassFileEntry file : node.files()) {
                    ordinal = fields(renamer, space, file, ordinal, logicalMembers, refused);
                    ordinal = methods(renamer, space, file, ordinal, logicalMembers, refused);
                }
            }
            familyRequests = 0;
            familyCandidates = 0;
            if (families) {
                int familyOrdinal = 0;
                for (List<annotate4j.classfile.link.MemberKey> family : renamer.families()) {
                    boolean refusedFamily = false;
                    annotate4j.classfile.link.MemberKey seed = null;
                    for (annotate4j.classfile.link.MemberKey key : family) {
                        if (seed == null) {
                            seed = key.logical();
                        }
                        if (refused.contains(key.logical().toString())) {
                            refusedFamily = true;
                        }
                    }
                    if (seed == null
                            || space.linker().member(seed.owner(), seed.name(), seed.descriptor()).status()
                            != annotate4j.classfile.link.LogicalMember.Status.FOUND) {
                        continue;
                    }
                    familyCandidates++;
                    if (refusedFamily) {
                        continue;
                    }
                    renamer.renameMethod(seed.owner(), seed.name(), seed.descriptor(), FAMILY_PREFIX + familyOrdinal);
                    familyOrdinal++;
                    familyRequests++;
                    ordinal++;
                }
            }
            requests = ordinal;
            return renamer;
        }

        private int fields(Renamer renamer, ClassSpace space, ClassFileEntry file, int ordinal,
                           Set<String> logicalMembers, Set<String> refused) {
            List<Field> fields = file.classFile().getFieldList();
            if (fields == null) {
                return ordinal;
            }
            for (Field field : fields) {
                if (field == null) {
                    continue;
                }
                String name = text(file, field.getNameIndex());
                String descriptor = text(file, field.getDescriptorIndex());
                if (name == null || descriptor == null) {
                    continue;
                }
                String logical = file.binaryName() + "#" + name + ":" + descriptor;
                if ((field.getAccessFlags() & annotate4j.classfile.link.AccessFlags.ENUM) != 0) {
                    refused.add(logical);
                    continue;
                }
                if (!logicalMembers.add(logical) || refused.contains(logical)) {
                    continue;
                }
                renamer.renameField(file.binaryName(), name, descriptor, MEMBER_PREFIX + ordinal);
                ordinal++;
            }
            return ordinal;
        }

        private int methods(Renamer renamer, ClassSpace space, ClassFileEntry file, int ordinal,
                            Set<String> logicalMembers, Set<String> refused) {
            List<Method> methods = file.classFile().getMethodList();
            if (methods == null) {
                return ordinal;
            }
            for (Method method : methods) {
                if (method == null) {
                    continue;
                }
                String name = text(file, method.getNameIndex());
                String descriptor = text(file, method.getDescriptorIndex());
                if (name == null || descriptor == null) {
                    continue;
                }
                int flags = method.getAccessFlags() & 0xFFFF;
                if ((flags & (annotate4j.classfile.link.AccessFlags.PRIVATE
                        | annotate4j.classfile.link.AccessFlags.STATIC)) == 0) {
                    continue;           // the non-private instance methods are of the families
                }
                String logical = file.binaryName() + "#" + name + ":" + descriptor;
                if (name.equals("<init>") || name.equals("<clinit>")) {
                    refused.add(logical);
                    continue;
                }
                if (space.linker().member(file.binaryName(), name, descriptor).status()
                        == annotate4j.classfile.link.LogicalMember.Status.DIVERGES) {
                    refused.add(logical);
                    continue;
                }
                if ("java/lang/Enum".equals(space.linker().supertypes(file).superclass())
                        && (name.equals("values") || name.equals("valueOf"))) {
                    refused.add(logical);
                    continue;
                }
                if (!logicalMembers.add(logical) || refused.contains(logical)) {
                    continue;
                }
                renamer.renameMethod(file.binaryName(), name, descriptor, MEMBER_PREFIX + ordinal);
                ordinal++;
            }
            return ordinal;
        }

        /** How many members and families the jar offers: everything the renamer was asked, refused included. */
        private int candidates(ClassSpace space, Set<String> refused) {
            int total = 0;
            Set<String> logicalMembers = new LinkedHashSet<String>();
            for (ClassNode node : space.classes()) {
                if (node.isModule()) {
                    continue;
                }
                for (ClassFileEntry file : node.files()) {
                    if (file.classFile().getFieldList() != null) {
                        for (Field field : file.classFile().getFieldList()) {
                            if (field == null) {
                                continue;
                            }
                            String name = text(file, field.getNameIndex());
                            String logical = name == null ? null : file.binaryName() + "#" + name + ":"
                                    + text(file, field.getDescriptorIndex());
                            if (logical == null || logicalMembers.contains(logical)) {
                                continue;
                            }
                            logicalMembers.add(logical);
                            total++;
                        }
                    }
                    if (file.classFile().getMethodList() != null) {
                        for (Method method : file.classFile().getMethodList()) {
                            if (method == null) {
                                continue;
                            }
                            int flags = method.getAccessFlags() & 0xFFFF;
                            if ((flags & (annotate4j.classfile.link.AccessFlags.PRIVATE
                                    | annotate4j.classfile.link.AccessFlags.STATIC)) == 0) {
                                continue;
                            }
                            String name = text(file, method.getNameIndex());
                            String descriptor = text(file, method.getDescriptorIndex());
                            if (name == null || descriptor == null) {
                                continue;
                            }
                            String logical = file.binaryName() + "#" + name + ":" + descriptor;
                            if (logicalMembers.contains(logical)) {
                                continue;
                            }
                            logicalMembers.add(logical);
                            total++;
                        }
                    }
                }
            }
            return total + (families ? familyCandidates : 0);
        }

        /** The keys of the members the errors name: the families they belong to are left as they are. */
        private static Set<String> namedMembers(RenameReport report) {
            Set<String> named = new LinkedHashSet<String>();
            // the keys the messages spell: the member renamed, the family that holds it, and what the request asked for
            Pattern keys = Pattern.compile("(?:the method|the field|the family of|the accessor) (\\S+#\\S+)");
            Pattern asked = Pattern.compile("asked by rename(?:Method|Field)\\((\\S+), (\\S+), (\\S+) [^)]*\\)");
            for (RenameProblem problem : report.problems()) {
                if (!problem.isError()) {
                    continue;
                }
                Matcher matcher = keys.matcher(problem.message());
                if (matcher.find()) {
                    named.add(matcher.group(1).replaceAll("@[^#]*#", "#"));
                }
                matcher = asked.matcher(problem.message());
                while (matcher.find()) {
                    named.add(matcher.group(1) + "#" + matcher.group(2) + ":" + matcher.group(3));
                }
            }
            return named;
        }

        /** The keys of the members a report warns of: what a stream or the launcher finds by its name. */
        private static Set<String> warnedMembers(RenameReport report) {
            Set<String> keys = new LinkedHashSet<String>();
            Pattern pattern = Pattern.compile("the (?:method|field) (\\S+#\\S+) is renamed");
            for (RenameProblem problem : report.problems(RenameProblem.LOOKED_UP_BY_NAME)) {
                Matcher matcher = pattern.matcher(problem.message());
                if (matcher.find()) {
                    keys.add(matcher.group(1).replaceAll("@[^#]*#", "#"));
                }
            }
            return keys;
        }

        private static String text(ClassFileEntry file, short index) {
            int position = index & 0xFFFF;
            List<ConstantPoolItem> pool = file.classFile().getConstantPoolList();
            if (position < 1 || pool == null || position > pool.size()
                    || !(pool.get(position - 1) instanceof Utf8Info utf8)) {
                return null;
            }
            return utf8.getBytesStr();
        }

        private List<RenameProblem> errors(RenameReport report) {
            List<RenameProblem> errors = new ArrayList<RenameProblem>();
            for (RenameProblem problem : report.problems()) {
                if (problem.isError()) {
                    errors.add(problem);
                }
            }
            return errors;
        }

        private void add(String kind, String problem, String example) {
            failures.get(kind).add(problem, example);
        }

        /** Counts every line an oracle found as a failure of the kind. */
        private void count(String kind, String jar, List<String> lines) {
            for (String line : lines) {
                add(kind, line.replaceAll("[0-9]+", "N"), jar + ": " + line.substring(0, Math.min(line.length(), EXAMPLE)));
            }
        }

        private int total() {
            int total = 0;
            for (ProblemKinds kinds : failures.values()) {
                total += kinds.total();
            }
            return total;
        }

        private void printSummary(int total) {
            StringBuilder text = new StringBuilder();
            java.io.ByteArrayOutputStream capture = new java.io.ByteArrayOutputStream();
            PrintStream into = new PrintStream(capture, true, java.nio.charset.StandardCharsets.UTF_8);
            text.append("mode: ").append(families ? FAMILIES : MEMBERS).append('\n');
            text.append("source: ").append(source).append('\n');
            text.append("jars: ").append(jars).append(" found")
                    .append(expectedJars == null ? "" : ", expected " + expectedJars).append('\n');
            text.append((families ? "members and families: " : "members: ")).append(candidates).append(" candidates, ")
                    .append(renamed).append(" renamed, ").append(rejected).append(" diagnosed rejected\n");
            text.append("class files written and read again: ").append(files).append('\n');
            text.append("runtime views of the spaces: ").append(views).append('\n');
            text.append(timingsLine(loadNs, linkNs, checkNs, applyNs, writeNs, verifyNs)).append('\n');
            text.append("sites: ").append(sites).append(" reference sites\n");
            text.append("copies: ").append(copies).append(" pool entries added\n");
            text.append("requests: ").append(requestsTotal).append(" rename requests\n");
            text.append("peak heap: ").append(context.peakHeapMb()).append(" MB\n");
            text.append("warnings: ").append(warnings).append('\n');
            text.append("classes the virtual machine could not initialize: ").append(notInitializedBefore)
                    .append(" before the renaming, ").append(notInitializedAfter).append(" after it\n");
            StringBuilder line = new StringBuilder("failures: ").append(total).append(" (");
            for (int i = 0; i < CLASS_KINDS.length; i++) {
                line.append(i == 0 ? "" : ", ").append(CLASS_KINDS[i]).append(": ").append(failures.get(CLASS_KINDS[i]).total());
            }
            text.append(line).append(")\n");
            text.append("--- failures by kind\n");
            boolean any = false;
            for (String kind : CLASS_KINDS) {
                ProblemKinds kinds = failures.get(kind);
                if (kinds.isEmpty()) {
                    continue;
                }
                any = true;
                text.append(kind).append(": ").append(kinds.total()).append('\n');
                capture.reset();
                kinds.print(into);
                text.append(capture.toString(java.nio.charset.StandardCharsets.UTF_8));
            }
            if (!any) {
                text.append("none\n");
            }
            text.append("--- diagnosed rejected members and families\n");
            if (diagnoses.isEmpty()) {
                text.append("none\n");
            } else {
                for (String diagnosis : diagnoses) {
                    text.append(diagnosis).append('\n');
                }
            }
            text.append(total == 0 ? "RESULT: OK" : "RESULT: FAILURES=" + total).append('\n');
            String summary = text.toString();
            out.print(summary);
            context.saveReport(summary);
        }
    }
}
