package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Class spaces for the tests of the renaming mechanism: sources compiled when the
 * test runs, their class files as the entries of a jar, the jar loaded with the
 * public API of the space. The helper also writes a class file of a space back to
 * bytes, as the jar writer would, and gives the codes of the problems of a report.
 *
 * @author Eugene Savin
 */
final class RenameFixtures {

    private RenameFixtures() {
    }

    /**
     * A space holding the class files of the sources.
     *
     * @param sources the Java sources, a relative file name to its content
     * @param options the options of the compiler, for example {@code --release 8}
     * @return the space, one class file entry per compiled file
     * @throws IOException when the sources do not compile or the jar cannot be written
     */
    static ClassSpace space(Map<String, String> sources, String... options) throws IOException {
        return load(jar(sources, options));
    }

    /**
     * A jar holding the class files of the sources, under their package paths.
     *
     * @param sources the Java sources, a relative file name to its content
     * @param options the options of the compiler, for example {@code --release 8}
     * @return the jar
     * @throws IOException when the sources do not compile or the jar cannot be written
     */
    static Path jar(Map<String, String> sources, String... options) throws IOException {
        return jarOf(JarFixtures.classFiles(ClassFileFixtures.compileDirectory(sources, options)));
    }

    /**
     * The bytes of the class file a source declares, compiled when the test runs.
     *
     * @param binaryName the binary name of the class: the source is {@code <binary name>.java}
     * @param source     the Java source, with its {@code package} line
     * @param options    the options of the compiler, for example {@code --release 8}
     * @return the bytes of {@code <binary name>.class}
     * @throws IOException when the source does not compile
     */
    static byte[] compiled(String binaryName, String source, String... options) throws IOException {
        return Files.readAllBytes(ClassFileFixtures.compileDirectory(Map.of(binaryName + ".java", source), options)
                .resolve(binaryName + ".class"));
    }

    /**
     * A space holding the entries as the entries of a jar.
     *
     * @param entries the entries of the jar, in their order
     * @return the space
     * @throws IOException when the jar cannot be written or read
     */
    static ClassSpace spaceOf(List<JarFixtures.Entry> entries) throws IOException {
        return load(jarOf(entries));
    }

    private static Path jarOf(List<JarFixtures.Entry> entries) throws IOException {
        JarFixtures.Jar jar = JarFixtures.jar();
        for (JarFixtures.Entry entry : entries) {
            jar.add(entry);
        }
        return jar.write(Files.createTempDirectory("rename-fixtures").resolve("source.jar"));
    }

    /**
     * A space holding the class files of a jar.
     *
     * @param jar the jar
     * @return the space
     * @throws IOException when the jar cannot be read
     */
    static ClassSpace load(Path jar) throws IOException {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(jar);
        } catch (FieldReadException e) {
            throw new IOException("a class file of the fixture can not be read", e);
        }
    }

    /**
     * The first file of a class of the space: its base file, or its file of the lowest
     * version when it has no base file.
     *
     * @param space     the space
     * @param binaryName the binary name of the class
     * @return the file
     */
    static ClassFileEntry entry(ClassSpace space, String binaryName) {
        return space.node(binaryName).files().get(0);
    }

    /**
     * The bytes of a class file of the space as the jar writer writes them: the dump of
     * the model of the file.
     *
     * @param entry a class file of a space
     * @return the bytes of the class file
     */
    static byte[] bytes(ClassFileEntry entry) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            new EntrySizeDumpBuilder(out).dump(entry.classFile());
        } catch (FieldWriteException e) {
            throw new IllegalStateException("the model of " + entry.binaryName() + " can not be written", e);
        }
        return out.toByteArray();
    }

    /**
     * The bytes of every class file of the space, by the name of its class at the time
     * of the call: what a failed renaming must leave as it was.
     *
     * @param space the space
     * @return the bytes by binary name
     */
    static Map<String, byte[]> bytesOfEveryClass(ClassSpace space) {
        Map<String, byte[]> bytes = new java.util.LinkedHashMap<String, byte[]>();
        for (StoredEntry entry : space.entries()) {
            if (entry instanceof ClassFileEntry file) {
                bytes.put(file.binaryName() + "@" + file.version(), bytes(file));
            }
        }
        return bytes;
    }

    /** The codes of the problems of a report, in their order. */
    static List<String> codes(RenameReport report) {
        return codes(report.problems());
    }

    /** The codes of the problems, in their order. */
    static List<String> codes(List<RenameProblem> problems) {
        List<String> codes = new ArrayList<String>();
        for (RenameProblem problem : problems) {
            codes.add(problem.code());
        }
        return codes;
    }

    /** The problems of a report with the code. */
    static List<RenameProblem> problems(RenameReport report, String code) {
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        for (RenameProblem problem : report.problems()) {
            if (problem.code().equals(code)) {
                problems.add(problem);
            }
        }
        return problems;
    }

    /** The message of the one problem of a report that must have the code. */
    static String theMessage(RenameReport report, String code) {
        List<RenameProblem> problems = problems(report, code);
        if (problems.size() != 1) {
            throw new AssertionError("the report must hold one " + code + ", it holds " + report.problems());
        }
        return problems.get(0).message();
    }
}
