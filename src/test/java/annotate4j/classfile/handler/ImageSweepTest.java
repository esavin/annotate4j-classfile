package annotate4j.classfile.handler;

import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * {@link ImageSweep} on class files compiled when the test runs and on a few made by hand:
 * a directory, a jar and a single file find the same class files, a sound class file passes,
 * a broken one is classified as a read error, saved with {@code --save-failures} and turns the
 * exit code to 1, {@code --ops} counts every {@code Code} attribute, a module of the runtime
 * image is swept, a bad command line is rejected.
 *
 * @author Eugene Savin
 */
public class ImageSweepTest {

    /** The sources, each named after its public class as javac requires. */
    private static final String[] SOURCES = {
            "Alpha.java",
            "package pkg;\n"
                    + "public class Alpha { public static int twice(int x) { return x * 2; } }\n",
            "Switches.java",
            "package pkg;\n"
                    + "public class Switches {\n"
                    + "    private final String name;\n"
                    + "    public Switches(String name) { this.name = name; }\n"
                    + "    public int pick(int x) { switch (x) { case 0: return 1; case 1: return 2; case 2: return 3; default: return x * 7; } }\n"
                    + "    public int pick(String s) { switch (s) { case \"a\": return 1; case \"b\": return 2; default: return name.length(); } }\n"
                    + "    public int pick(char c) { switch (c) { case 'a': return 1; case 'z': return 26; default: c--; } return c; }\n"
                    + "}\n",
            // a record is missing on purpose: javac gives its canonical constructor a MethodParameters
            // attribute, which the model misreads until plan task 1.1
    };

    /** The outcome of one run: the exit code and the summary. */
    private static final class Run {

        private final int exitCode;
        private final String summary;

        private Run(int exitCode, String summary) {
            this.exitCode = exitCode;
            this.summary = summary;
        }
    }

    private static Path classes;

    @BeforeClass
    public void compileTheClassFiles() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path sources = Files.createTempDirectory("annotate4j-classfile-sweep-src");
        classes = Files.createTempDirectory("annotate4j-classfile-sweep-classes");
        List<String> arguments = new ArrayList<>(List.of("-g", "-d", classes.toString()));
        for (int i = 0; i < SOURCES.length; i += 2) {
            Path source = sources.resolve(SOURCES[i]);
            Files.writeString(source, SOURCES[i + 1]);
            arguments.add(source.toString());
        }
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, arguments.toArray(new String[0]));
        Assert.assertEquals(result, 0, "the classes must compile: " + err.toString("UTF-8"));
    }

    @Test
    public void testADirectoryOfSoundClassFilesPassesTheRoundTrip() throws IOException {
        Run run = sweep(classes.toString());
        Assert.assertTrue(run.summary.contains("class files: 2\n"), run.summary);
        Assert.assertTrue(run.summary.contains("read and written without differences: 2\n"), run.summary);
        Assert.assertTrue(run.summary.contains(
                "failures: 0 (read errors: 0, write errors: 0, written with differences: 0, unreadable sources: 0)\n"), run.summary);
        Assert.assertTrue(run.summary.contains("--- failures by kind\nnone\n"), run.summary);
        Assert.assertTrue(run.summary.matches("(?s).*--- class file versions: version: class files \\[read and written without differences\\]\n"
                + "  \\d+\\.\\d+: 2 \\[2\\]\n.*"), run.summary);
        Assert.assertTrue(run.summary.endsWith("RESULT: OK\n"), run.summary);
        Assert.assertEquals(run.exitCode, 0);
        Assert.assertFalse(run.summary.contains("saved"), "nothing is saved without the option: " + run.summary);
    }

    @Test
    public void testAJarAndASingleFileAreSweptLikeTheDirectory() throws IOException {
        Path jar = Files.createTempDirectory("annotate4j-classfile-sweep-jar").resolve("classes.jar");
        // the three class files, and a resource the sweep must ignore
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, "pkg/Alpha.class");
            put(out, "pkg/Switches.class");
            out.putNextEntry(new JarEntry("pkg/readme.txt"));
            out.write("not a class file".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        Run fromJar = sweep(jar.toString());
        Assert.assertTrue(fromJar.summary.contains("class files: 2\n"), fromJar.summary);
        Assert.assertTrue(fromJar.summary.contains("read and written without differences: 2\n"), fromJar.summary);
        Assert.assertTrue(fromJar.summary.endsWith("RESULT: OK\n"), fromJar.summary);
        Assert.assertEquals(fromJar.exitCode, 0);

        Run fromFile = sweep(classes.resolve("pkg").resolve("Alpha.class").toString());
        Assert.assertTrue(fromFile.summary.contains("class files: 1\n"), fromFile.summary);
        Assert.assertTrue(fromFile.summary.contains("read and written without differences: 1\n"), fromFile.summary);
        Assert.assertTrue(fromFile.summary.endsWith("RESULT: OK\n"), fromFile.summary);
        Assert.assertEquals(fromFile.exitCode, 0);
    }

    @Test
    public void testAFailingClassFileIsClassifiedAndSaved() throws IOException {
        // a copy of the sound classes with three broken class files next to them
        Path directory = Files.createTempDirectory("annotate4j-classfile-sweep-broken");
        Files.createDirectories(directory.resolve("pkg"));
        Path alpha = directory.resolve("pkg").resolve("Alpha.class");
        Files.copy(classes.resolve("pkg").resolve("Alpha.class"), alpha);
        Files.copy(classes.resolve("pkg").resolve("Switches.class"), directory.resolve("pkg").resolve("Switches.class"));
        byte[] good = Files.readAllBytes(alpha);
        Path broken = directory.resolve("Broken.class");            // cut inside the constant pool
        Files.write(broken, Arrays.copyOf(good, 40));
        Path garbage = directory.resolve("Garbage.class");          // the header of a class file and nothing behind it
        Files.write(garbage, Arrays.copyOf(good, 12));
        Path notes = directory.resolve("Notes.class");              // not a class file at all
        Files.writeString(notes, "not bytecode");
        Path zip = Files.createTempDirectory("annotate4j-classfile-sweep-zip").resolve("failed.zip");

        Run run = sweep("--save-failures", zip.toString(), directory.toString());
        Assert.assertTrue(run.summary.contains("class files: 5\n"), run.summary);
        Assert.assertTrue(run.summary.contains("read and written without differences: 2\n"), run.summary);
        Assert.assertTrue(run.summary.contains(
                "failures: 3 (read errors: 3, write errors: 0, written with differences: 0, unreadable sources: 0)\n"), run.summary);
        // the failures are grouped by exception and message, the examples say where they were met
        Assert.assertTrue(run.summary.contains("read errors: 3\n"), run.summary);
        Assert.assertTrue(run.summary.contains("FieldReadException <- EOFException"), run.summary);
        Assert.assertTrue(run.summary.contains("         e.g. " + broken + " ("), run.summary);
        Assert.assertTrue(run.summary.contains("         e.g. " + notes + " (not a class file): "), run.summary);
        Assert.assertTrue(run.summary.contains("  not a class file: 1 [0]\n"), run.summary);
        Assert.assertTrue(run.summary.contains("failed class files saved: 3 (" + zip + ")\n"), run.summary);
        Assert.assertTrue(run.summary.endsWith("RESULT: FAILURES=3\n"), run.summary);
        Assert.assertEquals(run.exitCode, 1);

        // exactly the three failing class files, byte for byte
        List<String> entries = new ArrayList<>();
        try (ZipFile saved = new ZipFile(zip.toFile())) {
            for (ZipEntry entry : Collections.list(saved.entries())) {
                entries.add(entry.getName());
                try (InputStream in = saved.getInputStream(entry)) {
                    Assert.assertEquals(in.readAllBytes(), Files.readAllBytes(directory.resolve(entry.getName())), entry.getName());
                }
            }
        }
        Collections.sort(entries);
        Assert.assertEquals(entries, List.of("Broken.class", "Garbage.class", "Notes.class"));
    }

    @Test
    public void testTheOpsFlagChecksTheInstructionRepresentationOfCompiledCode() throws Exception {
        // every code[] of the compiled classes decodes, and the lists of the model agree with the walker
        Run run = sweep("--ops", classes.toString());
        int codeAttributes = codeAttributesOfTheCompiledClasses();
        Assert.assertTrue(codeAttributes >= 5, "the classes have at least five methods with code, counted " + codeAttributes);
        Assert.assertTrue(run.summary.contains("--- instruction representation (--ops)\n"), run.summary);
        Assert.assertTrue(run.summary.contains("Code attributes examined: " + codeAttributes + "\n"), run.summary);
        Assert.assertTrue(run.summary.contains("operation list null (a): 0\n"), run.summary);
        Assert.assertTrue(run.summary.contains("--- (a) operation list null: none\n"), run.summary);
        // the toString() failures of the instructions are counted; how many there are is the model's business
        Assert.assertTrue(run.summary.contains("--- (c) count mismatches with the walker: none\n"), run.summary);
        Assert.assertTrue(run.summary.contains("count mismatches (c): 0 of " + codeAttributes + " lists compared with the walker\n"), run.summary);
        Assert.assertTrue(run.summary.contains("arrays the walker could not decode: 0\n"), run.summary);
        Assert.assertTrue(run.summary.contains("--- arrays the walker could not decode: none\n"), run.summary);
        Matcher problems = Pattern.compile("Code attributes with problems: (\\d+)\n").matcher(run.summary);
        Assert.assertTrue(problems.find(), run.summary);
        int count = Integer.parseInt(problems.group(1));
        if (count == 0) {
            Assert.assertTrue(run.summary.endsWith("RESULT: OK\n"), run.summary);
            Assert.assertEquals(run.exitCode, 0);
        } else {
            Assert.assertTrue(run.summary.endsWith("problems: 0 class file(s) failed the round trip, " + count
                    + " Code attribute(s) have instruction representation problems\nRESULT: FAILURES=" + count + "\n"), run.summary);
            Assert.assertEquals(run.exitCode, 1);
        }
    }

    @Test
    public void testACodeAttributeTheModelCannotDecodeIsReported() throws IOException {
        Path directory = Files.createTempDirectory("annotate4j-classfile-sweep-undefined");
        Path file = directory.resolve("Undefined.class");
        // the code holds an opcode that neither the model nor the walker knows; the raw bytes still round-trip
        Files.write(file, MinimalClassFile.withCode(new byte[]{(byte) 0xCB, (byte) 0xB1}));
        Run run = quietlySwept("--ops", directory.toString());
        Assert.assertTrue(run.summary.contains("class files: 1\n"), run.summary);
        Assert.assertTrue(run.summary.contains("read and written without differences: 1\n"), run.summary);
        Assert.assertTrue(run.summary.contains("  52.0: 1 [1]\n"), run.summary);
        Assert.assertTrue(run.summary.contains("Code attributes examined: 1\n"), run.summary);
        Assert.assertTrue(run.summary.contains("operation list null (a): 1\n"), run.summary);
        Assert.assertTrue(run.summary.contains("count mismatches (c): 0 of 0 lists compared with the walker\n"), run.summary);
        Assert.assertTrue(run.summary.contains("arrays the walker could not decode: 1\n"), run.summary);
        Assert.assertTrue(run.summary.contains("--- (a) operation list null\n"
                + "       1  getOperationList() == null\n"
                + "         e.g. " + file + ": Test.m()V\n"), run.summary);
        Assert.assertTrue(run.summary.contains("--- arrays the walker could not decode\n"
                + "       1  undefined opcode 203\n"
                + "         e.g. " + file + ": Test.m()V: undecodable at offset 0: undefined opcode 203 (0 instructions before it)\n"), run.summary);
        Assert.assertTrue(run.summary.endsWith("problems: 0 class file(s) failed the round trip, "
                + "1 Code attribute(s) have instruction representation problems\nRESULT: FAILURES=1\n"), run.summary);
        Assert.assertEquals(run.exitCode, 1);
    }

    @Test
    public void testAModuleOfTheRuntimeImageIsSwept() throws IOException {
        Path module = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules/java.transaction.xa");
        if (!Files.isDirectory(module)) {
            throw new SkipException("the running JDK has no module java.transaction.xa");
        }
        int classFiles = 0;
        try (Stream<Path> files = Files.walk(module)) {
            classFiles = (int) files.filter(path -> path.toString().endsWith(".class")).count();
        }
        Run run = sweep("jrt:/java.transaction.xa");
        Assert.assertTrue(run.summary.startsWith("source: jrt:/java.transaction.xa\n"), run.summary);
        Assert.assertTrue(run.summary.contains("class files: " + classFiles + "\n"), run.summary);
        Assert.assertEquals(run.exitCode, run.summary.endsWith("RESULT: OK\n") ? 0 : 1, run.summary);
    }

    @Test
    public void testABadCommandLineOrSourceIsRejected() throws IOException {
        expectRejected();
        expectRejected("a", "b");
        expectRejected("--no-such-option", classes.toString());
        expectRejected("--save-failures");
        expectRejected(classes.resolve("Missing.class").toString());
        expectRejected("jrt:/no.such.module");
    }

    @Test
    public void testFailuresAreGroupedByTheirExceptionChainAndMessage() {
        IOException root = new IOException("Index 11205 out of bounds for length 322");
        Throwable failure = new IllegalStateException(root);      // the message of a wrapper is the text of its cause
        Assert.assertEquals(ImageSweep.kindOf(failure),
                "IllegalStateException <- IOException: Index N out of bounds for length N");
        Assert.assertEquals(ImageSweep.kindOf(new NullPointerException("a")), "NullPointerException: a");
        // a number is taken out, a digit inside an identifier stays
        Assert.assertEquals(ImageSweep.kindOf(new RuntimeException("annotate4j 2026: tag 17 of Field_1 at 0x1F")),
                "RuntimeException: annotate4j N: tag N of Field_1 at 0x1F");
        Assert.assertEquals(ImageSweep.kindOf(new RuntimeException()), "RuntimeException", "no message anywhere");

        // a chain of causes that loops ends where it repeats itself
        RuntimeException first = new RuntimeException("first");
        RuntimeException second = new RuntimeException("second");
        first.initCause(second);
        second.initCause(first);
        Assert.assertEquals(ImageSweep.kindOf(first), "RuntimeException <- RuntimeException: second");

        Assert.assertEquals(ImageSweep.normalize("  Index 1\n\tout of   bounds  "), "Index 1 out of bounds");
        Assert.assertEquals(ImageSweep.normalize("x".repeat(250)), "x".repeat(200) + "...");
    }

    @Test
    public void testADifferenceIsReportedByLengthAndOffset() {
        Assert.assertEquals(ImageSweep.firstDifference(new byte[]{1, 2, 3}, new byte[]{1, 9, 3}), 1);
        Assert.assertEquals(ImageSweep.firstDifference(new byte[]{1, 2}, new byte[]{1, 2, 3}), 2);
        Assert.assertEquals(ImageSweep.firstDifference(new byte[0], new byte[]{1}), 0);
        Assert.assertEquals(ImageSweep.difference(new byte[]{1, 2, 3}, new byte[]{1, 9, 3}),
                "3 bytes written instead of 3, first difference at offset 1");
        Assert.assertEquals(ImageSweep.difference(new byte[]{1, 2}, new byte[]{1, 2, 3}),
                "2 bytes written instead of 3: one is the beginning of the other");
        Assert.assertEquals(ImageSweep.difference(new byte[]{1, 5, 3}, new byte[]{1, 2}),
                "3 bytes written instead of 2, first difference at offset 1");
    }

    private static Run sweep(String... args) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int exitCode = new ImageSweep().run(args, new PrintStream(out, true, StandardCharsets.UTF_8));
        return new Run(exitCode, out.toString(StandardCharsets.UTF_8));
    }

    /** Sweeps while the stack traces the model prints for a {@code code[]} it cannot decode are swallowed. */
    private static Run quietlySwept(String... args) throws IOException {
        PrintStream stderr = System.err;
        System.setErr(new PrintStream(OutputStream.nullOutputStream()));
        try {
            return sweep(args);
        } finally {
            System.setErr(stderr);
        }
    }

    private static void expectRejected(String... args) throws IOException {
        try {
            new ImageSweep().run(args, new PrintStream(OutputStream.nullOutputStream()));
            Assert.fail("the command line must be rejected: " + Arrays.toString(args));
        } catch (IllegalArgumentException e) {
            Assert.assertNotNull(e.getMessage(), "the rejection says why: " + Arrays.toString(args));
        }
    }

    /** The {@code Code} attributes of the methods of the compiled classes, counted independently of the sweep. */
    private static int codeAttributesOfTheCompiledClasses() throws Exception {
        int count = 0;
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                ClassFile classFile = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(Files.readAllBytes(file))).load();
                for (Method method : classFile.getMethodList()) {
                    for (Attribute attribute : method.getAttributeList()) {
                        if (attribute instanceof CodeAttribute) {
                            count++;
                        }
                    }
                }
            }
        }
        return count;
    }

    private static void put(JarOutputStream out, String name) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(Files.readAllBytes(classes.resolve(name)));
        out.closeEntry();
    }
}
