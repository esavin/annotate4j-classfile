package annotate4j.classfile.handler;

import annotate4j.classfile.ClassFileDescriptor;
import annotate4j.classfile.structure.ClassFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Round-trip sweep over every class file of a source — the acceptance run of the plan "all
 * class file versions". Each class file is read with {@link ClassFileDescriptor}, exactly as
 * a user of the library reads it, written back and compared byte by byte; with {@code --ops}
 * the instruction representation of every {@code Code} attribute is checked as well (plan
 * task 0.2, {@link InstructionCheck}).
 * <pre>
 * java -Xss16m -cp target/classes:&lt;core.jar&gt; annotate4j.classfile.handler.ImageSweep [--ops] [--save-failures &lt;zip&gt;] &lt;source&gt;
 *   &lt;source&gt; :  jrt:/            the whole image of the running JDK
 *                 jrt:/&lt;module&gt;    one module
 *                 a directory      searched recursively for *.class
 *                 a .class file, a .jar or a .zip file
 *   --ops              also run the instruction representation check
 *   --save-failures F  write the class files that failed the round trip into the zip file F
 * </pre>
 * A failing class file never stops the sweep: the failure is caught and classified as a read
 * error, a write error, a written file that differs or a source that could not be read at all,
 * with the exception and its message. With {@code --ops} a {@code Code} attribute whose list of
 * instructions is missing, differs from the walk or cannot be printed is a failure too.
 * The summary on stdout ends with {@code RESULT: OK} or {@code RESULT: FAILURES=<n>}; the exit
 * code is 0 or 1, and 2 for a bad command line. The sweep is single threaded.
 *
 * @author Eugene Savin
 */
public class ImageSweep {

    private final static String USAGE = ""
            + "usage: ImageSweep [--ops] [--save-failures <zip>] <source>\n"
            + "  <source>            jrt:/          the whole image of the running JDK\n"
            + "                      jrt:/<module>  one module of it\n"
            + "                      a directory    searched recursively for *.class\n"
            + "                      a .class file, a .jar or a .zip file\n"
            + "  --ops               also check the instruction representation of every Code attribute\n"
            + "  --save-failures F   write the class files that failed the round trip into the zip file F\n"
            + "  exit code: 0 when everything is fine, 1 when there are failures, 2 for a bad command line\n";

    private final static String READ_ERRORS = "read errors";
    private final static String WRITE_ERRORS = "write errors";
    private final static String DIFFERENCES = "written with differences";
    private final static String UNREADABLE = "unreadable sources";

    private final static int MAX_MESSAGE = 200;

    /** A number on its own; a digit inside an identifier such as {@code annotate4j} is part of the name. */
    private final static String NUMBER = "(?<![\\p{L}_])\\d+(?![\\p{L}_])";

    private String source;
    private String description;
    private PrintStream out;
    private ZipOutputStream failures;
    private String failuresZip;
    private InstructionCheck instructionCheck;
    private final ClassFileDescriptor descriptor = new ClassFileDescriptor();

    private int total;
    private int ok;
    private int saved;
    private final Map<String, ProblemKinds> failureKinds = new LinkedHashMap<>();
    private final Map<Integer, int[]> versions = new TreeMap<>();

    public ImageSweep() {
    }

    public static void main(String[] args) {
        int exitCode;
        try {
            exitCode = new ImageSweep().run(args, System.out);
        } catch (IllegalArgumentException e) {
            System.err.println("ImageSweep: " + e.getMessage());
            System.err.print(USAGE);
            exitCode = 2;
        } catch (IOException e) {
            System.err.println("ImageSweep: " + e);
            exitCode = 2;
        }
        System.exit(exitCode);
    }

    /**
     * Sweeps the source named on the command line and prints the summary.
     *
     * @param args the command line without the program name
     * @param out  where the summary goes
     * @return the exit code: 0 when everything is fine, 1 when there are failures
     * @throws IllegalArgumentException when the command line or the source is not usable
     */
    public int run(String[] args, PrintStream out) throws IOException {
        List<String> operands = new ArrayList<>();
        boolean ops = false;
        Path failuresZip = null;
        for (int i = 0; i < args.length; i++) {
            if ("--ops".equals(args[i])) {
                ops = true;
            } else if ("--save-failures".equals(args[i])) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--save-failures needs the name of the zip file to write");
                }
                failuresZip = Path.of(args[++i]);
            } else if (args[i].startsWith("--")) {
                throw new IllegalArgumentException("unknown option " + args[i]);
            } else {
                operands.add(args[i]);
            }
        }
        if (operands.size() != 1) {
            throw new IllegalArgumentException(operands.isEmpty() ? "no <source> given" : "exactly one <source> is allowed");
        }
        try (ZipOutputStream zip = failuresZip == null ? null : new ZipOutputStream(Files.newOutputStream(failuresZip))) {
            return new ImageSweep(operands.get(0), out, zip, String.valueOf(failuresZip), ops).sweep();
        }
    }

    private ImageSweep(String source, PrintStream out, ZipOutputStream failures, String failuresZip, boolean ops) {
        this.source = source;
        this.description = source.equals("jrt:/") ? "jrt:/ (the whole image of the running JDK)" : source;
        this.out = out;
        this.failures = failures;
        this.failuresZip = failuresZip;
        this.instructionCheck = ops ? new InstructionCheck() : null;
    }

    private int sweep() throws IOException {
        if (source.startsWith("jrt:/")) {
            sweepImage(source.substring("jrt:/".length()));
        } else {
            Path path = Path.of(source);
            String name = path.getFileName() == null ? "" : path.getFileName().toString();
            if (Files.isDirectory(path)) {
                sweepDirectory(path, path);
            } else if (name.endsWith(".jar") || name.endsWith(".zip")) {
                sweepArchive(path);
            } else if (Files.isRegularFile(path)) {
                try {
                    sweepFile(path.toString(), name, Files.readAllBytes(path));
                } catch (IOException e) {
                    addFailure(UNREADABLE, kindOf(e), example(path.toString(), null, e), null, null);
                }
            } else {
                throw new IllegalArgumentException("no such file or directory: " + source);
            }
        }
        int roundTripFailures = total - ok;
        // a Code attribute with a problem is one, a class file the check could not walk is one
        int instructionProblems = instructionCheck == null ? 0 : instructionCheck.problemAttributes() + instructionCheck.internalErrors();
        printSummary(roundTripFailures, instructionProblems);
        return roundTripFailures + instructionProblems == 0 ? 0 : 1;
    }

    // ---- the sources ----

    private void sweepImage(String module) throws IOException {
        Path modules = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules");
        Path root = modules;
        if (!module.isEmpty()) {
            root = modules.resolve(module);
            if (!Files.isDirectory(root)) {
                throw new IllegalArgumentException("no such module in the runtime image: " + module);
            }
        }
        sweepDirectory(root, modules);
    }

    private void sweepDirectory(Path root, Path base) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (attributes.isRegularFile() && file.getFileName().toString().endsWith(".class")) {
                    String name = file.toString();
                    try {
                        sweepFile(name, base.relativize(file).toString().replace(File.separatorChar, '/'), Files.readAllBytes(file));
                    } catch (IOException e) {
                        addFailure(UNREADABLE, kindOf(e), example(name, null, e), null, null);
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void sweepArchive(Path archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) {
                    continue;
                }
                String name = archive + "!" + entry.getName();
                try (InputStream in = zip.getInputStream(entry)) {
                    sweepFile(name, entry.getName(), in.readAllBytes());
                } catch (IOException | RuntimeException e) {
                    addFailure(UNREADABLE, kindOf(e), example(name, null, e), null, null);
                }
            }
        }
    }

    // ---- one class file ----

    private void sweepFile(String name, String entryName, byte[] bytes) throws IOException {
        total++;
        int[] version = versions.computeIfAbsent(versionKey(bytes), key -> new int[2]);
        version[0]++;
        Object structure;
        try {
            structure = descriptor.getLoader(new ByteArrayInputStream(bytes)).load();
            if (!(structure instanceof ClassFile)) {
                throw new IllegalStateException("the loader returned a " + structure.getClass().getName());
            }
        } catch (OutOfMemoryError e) {
            throw e;
        } catch (Throwable failure) {
            addFailure(READ_ERRORS, kindOf(failure), example(name, bytes, failure), entryName, bytes);
            return;
        }
        if (instructionCheck != null) {
            instructionCheck.examine((ClassFile) structure, name);
        }
        byte[] written;
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(bytes.length);
            descriptor.getDumpBuilder(buffer).dump(structure);
            written = buffer.toByteArray();
        } catch (OutOfMemoryError e) {
            throw e;
        } catch (Throwable failure) {
            addFailure(WRITE_ERRORS, kindOf(failure), example(name, bytes, failure), entryName, bytes);
            return;
        }
        if (!Arrays.equals(written, bytes)) {
            String kind = written.length == bytes.length ? "as many bytes written, some of them differ"
                    : written.length < bytes.length ? "fewer bytes written than read" : "more bytes written than read";
            addFailure(DIFFERENCES, kind, name + " (" + versionOf(bytes) + "): " + difference(written, bytes), entryName, bytes);
            return;
        }
        ok++;
        version[1]++;
    }

    private void addFailure(String category, String kind, String example, String entryName, byte[] bytes) throws IOException {
        failureKinds.computeIfAbsent(category, key -> new ProblemKinds()).add(kind, example);
        if (failures != null && bytes != null) {
            failures.putNextEntry(new ZipEntry(entryName));
            failures.write(bytes);
            failures.closeEntry();
            saved++;
        }
    }

    // ---- the failure of one class file ----

    /**
     * The kind of a failure: the classes of its chain of causes and the message of its root
     * cause — with the numbers taken out of the message and the message cut to a fixed
     * length, so that the same failure met in different class files falls into one kind.
     */
    static String kindOf(Throwable failure) {
        List<Throwable> chain = causes(failure);
        String message = rootMessage(chain);
        return message == null ? chainOf(chain) : chainOf(chain) + ": " + normalize(message.replaceAll(NUMBER, "N"));
    }

    /** The failure with its chain of causes and its message as the examples print it. */
    private static String example(String name, byte[] bytes, Throwable failure) {
        List<Throwable> chain = causes(failure);
        String message = rootMessage(chain);
        return name + " (" + versionOf(bytes) + "): " + chainOf(chain) + (message == null ? "" : ": " + normalize(message));
    }

    /** The failure and its causes up to a depth of 16, a cause that is already in the chain ends it. */
    private static List<Throwable> causes(Throwable failure) {
        List<Throwable> chain = new ArrayList<>();
        for (Throwable cause = failure; cause != null && chain.size() < 16 && !chain.contains(cause); cause = cause.getCause()) {
            chain.add(cause);
        }
        return chain;
    }

    private static String chainOf(List<Throwable> chain) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < chain.size(); i++) {
            if (i > 0) {
                text.append(" <- ");
            }
            text.append(chain.get(i).getClass().getSimpleName());
        }
        return text.toString();
    }

    /** The message of the root cause; when it has none, the message of the nearest cause that has one. */
    private static String rootMessage(List<Throwable> chain) {
        for (int i = chain.size() - 1; i >= 0; i--) {
            if (chain.get(i).getMessage() != null) {
                return chain.get(i).getMessage();
            }
        }
        return null;
    }

    /** The message on one line, cut to {@link #MAX_MESSAGE} characters. */
    static String normalize(String message) {
        String normalized = message.replaceAll("\\s+", " ").trim();
        return normalized.length() > MAX_MESSAGE ? normalized.substring(0, MAX_MESSAGE) + "..." : normalized;
    }

    /** Where the written bytes part from the read ones: their lengths and the offset of the first difference. */
    static String difference(byte[] written, byte[] bytes) {
        String lengths = written.length + " bytes written instead of " + bytes.length;
        int at = firstDifference(written, bytes);
        return at == Math.min(written.length, bytes.length)
                ? lengths + ": one is the beginning of the other"
                : lengths + ", first difference at offset " + at;
    }

    static int firstDifference(byte[] first, byte[] second) {
        int common = Math.min(first.length, second.length);
        for (int i = 0; i < common; i++) {
            if (first[i] != second[i]) {
                return i;
            }
        }
        return common;
    }

    // ---- the version of a class file ----

    /** {@code major_version} and {@code minor_version} (bytes 4 to 7) packed into one key, -1 for what is not a class file. */
    private static int versionKey(byte[] bytes) {
        if (bytes.length < 8 || (bytes[0] & 0xFF) != 0xCA || (bytes[1] & 0xFF) != 0xFE
                || (bytes[2] & 0xFF) != 0xBA || (bytes[3] & 0xFF) != 0xBE) {
            return -1;
        }
        int minor = (bytes[4] & 0xFF) << 8 | (bytes[5] & 0xFF);
        int major = (bytes[6] & 0xFF) << 8 | (bytes[7] & 0xFF);
        return major << 16 | minor;
    }

    private static String versionName(int key) {
        return key < 0 ? "not a class file" : (key >> 16) + "." + (key & 0xFFFF);
    }

    private static String versionOf(byte[] bytes) {
        return bytes == null ? "?" : versionName(versionKey(bytes));
    }

    // ---- the summary ----

    private void printSummary(int roundTripFailures, int instructionProblems) {
        out.println("source: " + description);
        out.println("class files: " + total);
        out.println("read and written without differences: " + ok);
        out.println("failures: " + roundTripFailures + " (" + READ_ERRORS + ": " + count(READ_ERRORS)
                + ", " + WRITE_ERRORS + ": " + count(WRITE_ERRORS)
                + ", " + DIFFERENCES + ": " + count(DIFFERENCES)
                + ", " + UNREADABLE + ": " + count(UNREADABLE) + ")");
        out.println("--- failures by kind");
        if (failureKinds.isEmpty()) {
            out.println("none");
        }
        for (Map.Entry<String, ProblemKinds> category : failureKinds.entrySet()) {
            out.println(category.getKey() + ": " + category.getValue().total());
            category.getValue().print(out);
        }
        out.println("--- class file versions: version: class files [read and written without differences]");
        for (Map.Entry<Integer, int[]> version : versions.entrySet()) {
            out.println("  " + versionName(version.getKey()) + ": " + version.getValue()[0] + " [" + version.getValue()[1] + "]");
        }
        if (failures != null) {
            out.println("failed class files saved: " + saved + " (" + failuresZip + ")");
        }
        if (instructionCheck != null) {
            instructionCheck.report(out);
            int notExamined = instructionCheck.internalErrors();
            out.println("problems: " + roundTripFailures + " class file(s) failed the round trip, "
                    + (instructionProblems - notExamined) + " Code attribute(s) have instruction representation problems"
                    + (notExamined == 0 ? "" : ", " + notExamined + " class file(s) could not be examined"));
        }
        out.println(roundTripFailures + instructionProblems == 0 ? "RESULT: OK" : "RESULT: FAILURES=" + (roundTripFailures + instructionProblems));
    }

    private int count(String category) {
        ProblemKinds kinds = failureKinds.get(category);
        return kinds == null ? 0 : kinds.total();
    }
}
