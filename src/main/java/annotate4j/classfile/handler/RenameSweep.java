package annotate4j.classfile.handler;

import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The acceptance run of the plan "classfile rename": every jar of a source is loaded into a
 * {@link ClassSpace}, written back with its jar writer and compared with itself — the
 * chain "load, write, compare" that the renaming mechanism must keep intact whatever it
 * changes (plan task 1.4). Later stages of the plan add the modes that rename.
 * <pre>
 * RenameSweep roundtrip [--expect-jars &lt;n&gt;] &lt;source&gt;
 *   roundtrip            the mode: load every jar, write it back, compare the entries
 *   &lt;source&gt;             a .jar or .zip file, or a directory searched recursively for *.jar
 *   --expect-jars &lt;n&gt;    the number of jars the run must find; a full run over the corpus expects 7
 *   exit code: 0 when everything is fine, 1 when there are failures, 2 for a bad command line
 * </pre>
 * A failing jar never stops the sweep. Every failure is counted and classified: a jar
 * that cannot be opened as a zip file; a jar a class file of which the model cannot read
 * or the space refuses; a jar that cannot be written; an entry of a jar that differs after
 * the round trip in name, order, content, time, comment or directory flag; a jar without
 * class entries — nothing was round-tripped; and a source with no jar, or with another
 * number of jars than the expected one. The summary on stdout ends with
 * {@code RESULT: OK} or {@code RESULT: FAILURES=<n>}, where n is the number of failures;
 * the exit code is 0 or 1, and 2 for a bad command line. What is compared is what the
 * writer promises (see {@link annotate4j.classfile.space.JarWriter}): the names of the
 * entries and their order, the unpacked content, the time to the second, the comment and
 * the directory flag — never the compressed bytes.
 * <p>
 * The sweep is single threaded.
 *
 * @author Eugene Savin
 */
public class RenameSweep {

    private final static String USAGE = ""
            + "usage: RenameSweep roundtrip [--expect-jars <n>] <source>\n"
            + "  roundtrip            the mode: load every jar, write it back, compare the entries\n"
            + "  <source>             a .jar or .zip file, or a directory searched recursively for *.jar\n"
            + "  --expect-jars <n>    the number of jars the run must find; a full run over the corpus expects 7\n"
            + "  exit code: 0 when everything is fine, 1 when there are failures, 2 for a bad command line\n";

    private final static String ROUNDTRIP = "roundtrip";
    private final static String CLASSES = "classes";

    private final static String SOURCES = "sources";
    private final static String UNREADABLE = "unreadable jars";
    private final static String LOAD_ERRORS = "load errors";
    private final static String WRITE_ERRORS = "write errors";
    private final static String DIFFERENCES = "entries with differences";
    private final static String NO_CLASSES = "jars without class entries";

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
        for (int i = 0; i < args.length; i++) {
            if ("--expect-jars".equals(args[i])) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--expect-jars needs the number of jars the run must find");
                }
                String number = args[++i];
                if (!number.matches("[0-9]+")) {
                    throw new IllegalArgumentException("--expect-jars needs a number of jars, not " + number);
                }
                expectedJars = Integer.valueOf(number);
            } else if (args[i].startsWith("--")) {
                throw new IllegalArgumentException("unknown option " + args[i]);
            } else {
                operands.add(args[i]);
            }
        }
        if (operands.isEmpty()) {
            throw new IllegalArgumentException("no <mode> given");
        }
        if (!ROUNDTRIP.equals(operands.get(0)) && !CLASSES.equals(operands.get(0))) {
            throw new IllegalArgumentException("unknown mode " + operands.get(0) + ", the modes are " + ROUNDTRIP + " and "
                    + CLASSES);
        }
        if (operands.size() < 2) {
            throw new IllegalArgumentException("no <source> given");
        }
        if (operands.size() > 2) {
            throw new IllegalArgumentException("exactly one <source> is allowed");
        }
        if (CLASSES.equals(operands.get(0))) {
            throw new UnsupportedOperationException("the mode classes comes with plan task 5.7");
        }
        return new RoundTrip(operands.get(1), expectedJars, out).sweep();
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
        private final PrintStream out;
        private final Map<String, ProblemKinds> failures = new LinkedHashMap<String, ProblemKinds>();
        private int jars;
        private int ok;
        private int classEntries;
        private int baseEntries;
        private int versionedEntries;

        RoundTrip(String source, Integer expectedJars, PrintStream out) {
            this.source = source;
            this.expectedJars = expectedJars;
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
                    sweep(jar, written.resolve(ordinal++ + ".jar"));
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
            out.println("mode: " + ROUNDTRIP);
            out.println("source: " + source);
            out.println("jars: " + jars + " found" + (expectedJars == null ? "" : ", expected " + expectedJars));
            out.println("class entries: " + classEntries + " (base " + baseEntries + ", multi-release " + versionedEntries + ")");
            out.println("jars round-tripped without differences: " + ok);
            StringBuilder line = new StringBuilder("failures: ").append(total).append(" (");
            for (int i = 0; i < KINDS.length; i++) {
                line.append(i == 0 ? "" : ", ").append(KINDS[i]).append(": ").append(count(KINDS[i]));
            }
            out.println(line.append(")"));
            out.println("--- failures by kind");
            boolean any = false;
            for (String kind : KINDS) {
                ProblemKinds kinds = failures.get(kind);
                if (kinds.isEmpty()) {
                    continue;
                }
                any = true;
                out.println(kind + ": " + kinds.total());
                kinds.print(out);
            }
            if (!any) {
                out.println("none");
            }
            out.println(total == 0 ? "RESULT: OK" : "RESULT: FAILURES=" + total);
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
}
