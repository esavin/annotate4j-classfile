package annotate4j.classfile.space;

import annotate4j.classfile.JarComparison;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The jar writer of plan task 1.2 when something fails on the way: a model that cannot be
 * dumped, a disk that is lost after some entries, a move that fails at the end. Whatever
 * fails, the destination is as it was — a file that existed holds its previous bytes, a
 * file that did not exist is not created — and no temporary file is left. Without an
 * atomic move the jar is replaced all the same. Writing over the source of the space
 * works: the source was read completely when it was loaded.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class JarWriterFaultTest {

    private static ClassSpace load(Path source) throws Exception {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(source);
        }
    }

    /** A directory with a jar of every kind of entry in it. */
    private static Path directoryWithSource(String name) throws IOException {
        Path directory = Files.createTempDirectory(name);
        ClassSpaceJarTest.everyKindOfEntry().write(directory.resolve("source.jar"));
        return directory;
    }

    /** The names of the files of a directory, sorted: what must not grow when a write fails. */
    private static List<String> listing(Path directory) throws IOException {
        List<String> names = new ArrayList<String>();
        try (var files = Files.list(directory)) {
            files.forEach(file -> names.add(file.getFileName().toString()));
        }
        names.sort(null);
        return names;
    }

    @Test
    public void testAModelThatCannotBeDumpedLeavesNothingBehind() throws Exception {
        Path directory = directoryWithSource("jarwriter-dump-failure");
        Path source = directory.resolve("source.jar");
        ClassSpace space = load(source);
        ClassFileEntry alpha = space.node("pkg/Alpha").base().orElseThrow();
        // the counter of the pool lies: the dumper refuses the model before any byte of the file
        alpha.classFile().setConstantPoolCount((short) (alpha.classFile().getConstantPoolList().size() + 5));
        space.markChanged(alpha);
        Path out = directory.resolve("out.jar");
        Files.writeString(out, "the previous jar", StandardCharsets.UTF_8);
        List<String> before = listing(directory);

        FieldWriteException failure = Assert.expectThrows(FieldWriteException.class, () -> space.write(out));

        Assert.assertTrue(failure.getMessage().contains("constantPoolList"), failure.getMessage());
        Assert.assertEquals(Files.readString(out), "the previous jar", "the destination holds its previous bytes");
        Assert.assertEquals(listing(directory), before, "no temporary file is left");

        // and when there was no destination, none is created
        Path fresh = directory.resolve("fresh.jar");
        Assert.expectThrows(FieldWriteException.class, () -> space.write(fresh));
        Assert.assertFalse(Files.exists(fresh));
        Assert.assertEquals(listing(directory), before);
    }

    @Test
    public void testAFailureAfterSomeEntriesLeavesNothingBehind() throws Exception {
        Path directory = directoryWithSource("jarwriter-lost-disk");
        Path source = directory.resolve("source.jar");
        ClassSpace space = load(source);
        Path out = directory.resolve("out.jar");
        Files.writeString(out, "the previous jar", StandardCharsets.UTF_8);
        List<String> before = listing(directory);

        // the disk is lost after the third entry, checked or not
        Set<String> written = new HashSet<String>();
        JarWriter writer = new JarWriter(space).hook(new JarWriter.Hook() {
            @Override
            public void afterEntry(StoredEntry entry) throws IOException {
                written.add(entry.outputPath());
                if (written.size() == 3) {
                    throw new IOException("the disk is full");
                }
            }
        });
        IOException failure = Assert.expectThrows(IOException.class, () -> writer.write(out));
        Assert.assertEquals(failure.getMessage(), "the disk is full");
        Assert.assertEquals(written.size(), 3, "the failure came while the jar was far from complete");
        Assert.assertEquals(Files.readString(out), "the previous jar");
        Assert.assertEquals(listing(directory), before, "the temporary file is gone");

        // an unchecked exception on the way is cleaned up after in the same way
        writer.hook(new JarWriter.Hook() {
            @Override
            public void afterEntry(StoredEntry entry) {
                throw new IllegalStateException("a bug in the middle");
            }
        });
        Assert.expectThrows(IllegalStateException.class, () -> writer.write(out));
        Assert.assertEquals(Files.readString(out), "the previous jar");
        Assert.assertEquals(listing(directory), before);
    }

    @Test
    public void testAFailingMoveLeavesNothingBehind() throws Exception {
        Path directory = directoryWithSource("jarwriter-failing-move");
        ClassSpace space = load(directory.resolve("source.jar"));
        Path out = directory.resolve("out.jar");
        Files.writeString(out, "the previous jar", StandardCharsets.UTF_8);
        List<String> before = listing(directory);

        // the jar is complete, and the move fails
        JarWriter writer = new JarWriter(space).hook(new JarWriter.Hook() {
            @Override
            public void moveIntoPlace(Path temporary, Path destination) throws IOException {
                Assert.assertTrue(Files.isRegularFile(temporary), "the temporary file is complete when it is moved");
                throw new IOException("the move failed");
            }
        });
        IOException failure = Assert.expectThrows(IOException.class, () -> writer.write(out));
        Assert.assertEquals(failure.getMessage(), "the move failed");
        Assert.assertEquals(Files.readString(out), "the previous jar");
        Assert.assertEquals(listing(directory), before, "the temporary file is gone");
    }

    @Test
    public void testWithoutAnAtomicMoveTheJarIsReplacedAllTheSame() throws Exception {
        Path directory = directoryWithSource("jarwriter-no-atomic-move");
        Path source = directory.resolve("source.jar");
        ClassSpace space = load(source);
        Path out = directory.resolve("out.jar");
        Files.writeString(out, "the previous jar", StandardCharsets.UTF_8);

        // the file system cannot move atomically: the writer falls back to a replace
        AtomicBoolean attempted = new AtomicBoolean();
        JarWriter writer = new JarWriter(space).hook(new JarWriter.Hook() {
            @Override
            public void atomicMove(Path temporary, Path destination) throws IOException {
                attempted.set(true);
                throw new AtomicMoveNotSupportedException(temporary.toString(), destination.toString(), "not supported by this file system");
            }
        });

        JarWriteReport report = writer.write(out);

        Assert.assertTrue(attempted.get(), "the atomic move is what the writer tries first");
        Assert.assertEquals(JarComparison.differences(source, out), List.of(), "the jar is in place all the same");
        Assert.assertEquals(listing(directory), List.of("out.jar", "source.jar"), "no temporary file is left");
        Assert.assertEquals(report.problems(), List.of());
    }

    @Test
    public void testWritingOverTheSourceOfTheSpace() throws Exception {
        Path directory = directoryWithSource("jarwriter-over-source");
        Path source = directory.resolve("source.jar");
        Path copy = directory.resolve("copy.jar");
        ClassSpace space = load(source);                  // the source is read completely here
        Files.copy(source, copy);

        space.write(source);                              // and replaced here

        Assert.assertEquals(JarComparison.differences(copy, source), List.of(), "the source is now the jar written from it");
        Assert.assertEquals(listing(directory), List.of("copy.jar", "source.jar"));
        ClassSpace again = load(source);
        Assert.assertEquals(ClassSpaceTest.names(again), ClassSpaceTest.names(space));
    }

    @Test
    public void testAUnusableDestinationChangesNothing() throws Exception {
        Path directory = directoryWithSource("jarwriter-unusable");
        ClassSpace space = load(directory.resolve("source.jar"));
        List<String> before = listing(directory);

        // the directory of the destination does not exist
        Assert.expectThrows(NoSuchFileException.class, () -> space.write(directory.resolve("missing").resolve("out.jar")));
        Assert.assertEquals(listing(directory), before);

        // the destination is a directory of its own
        Path asDirectory = Files.createDirectory(directory.resolve("out.jar"));
        List<String> withTheDirectory = listing(directory);
        Assert.expectThrows(IOException.class, () -> space.write(asDirectory));
        Assert.assertTrue(Files.isDirectory(asDirectory), "the directory is still there");
        Assert.assertEquals(listing(directory), withTheDirectory, "nothing was written into or next to it");
    }
}
