package annotate4j.classfile.handler;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * {@code RenameSweep} in its mode {@code roundtrip} (plan task 1.4) on jars a test builds:
 * a sound jar is loaded, written and equal to itself; a jar built from a model with a
 * changed field, or one whose entry holds bytes the model does not write back, is one
 * failure that names the entry; a missing source, an empty directory, a jar without class
 * entries, a jar that is no zip file and a number of jars other than the expected one are
 * failures, never a false {@code RESULT: OK}; a bad command line is rejected.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RenameSweepTest {

    /** The outcome of one run: the exit code and the summary. */
    private record Run(int exitCode, String summary) {
    }

    private static Path classes() throws IOException {
        return ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Alpha.java", "package pkg;\n\npublic class Alpha {\n    public int value() {\n        return 1;\n    }\n}\n",
                "pkg/Beta.java", "package pkg;\n\npublic class Beta {\n}\n"), "--release", "8");
    }

    /** A jar with two classes under their paths, a resource and two directory entries. */
    private static Path soundJar(Path directory) throws IOException {
        Path classes = classes();
        return JarFixtures.jar()
                .add(JarFixtures.directory("META-INF/"))
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .addAll(JarFixtures.classFiles(classes))
                .add(JarFixtures.file("pkg/readme.txt", "not a class file".getBytes(StandardCharsets.UTF_8)))
                .write(directory.resolve("sound.jar"));
    }

    private static Run sweep(String... args) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int exitCode = new RenameSweep().run(args, new PrintStream(out, true, StandardCharsets.UTF_8));
        return new Run(exitCode, out.toString(StandardCharsets.UTF_8));
    }

    private static void expectRejected(String... args) throws IOException {
        try {
            new RenameSweep().run(args, new PrintStream(OutputStream.nullOutputStream()));
            Assert.fail("the command line must be rejected: " + Arrays.toString(args));
        } catch (IllegalArgumentException e) {
            Assert.assertNotNull(e.getMessage(), "the rejection says why: " + Arrays.toString(args));
        }
    }

    @Test
    public void testASoundJarRoundTripsWithTheResultOk() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-sound"));

        Run run = sweep("roundtrip", jar.toString());

        Assert.assertTrue(run.summary().contains("mode: roundtrip\n"), run.summary());
        Assert.assertTrue(run.summary().contains("jars: 1 found\n"), run.summary());
        Assert.assertTrue(run.summary().contains("class entries: 2 (base 2, multi-release 0)\n"), run.summary());
        Assert.assertTrue(run.summary().contains("jars round-tripped without differences: 1\n"), run.summary());
        Assert.assertTrue(run.summary().contains("failures: 0 ("), run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
        Assert.assertEquals(run.exitCode, 0);
    }

    @Test
    public void testAMultiReleaseJarReportsItsVersionedEntries() throws Exception {
        Path base = ClassFileFixtures.compileDirectory(Map.of("pkg/V.java",
                "package pkg;\n\npublic class V {\n}\n"), "--release", "8");
        Path versioned = ClassFileFixtures.compileDirectory(Map.of("pkg/V.java",
                "package pkg;\n\npublic final class V {\n}\n"), "--release", "11");
        Path jar = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .addAll(JarFixtures.classFiles(base))
                .addAll(JarFixtures.versionedClassFiles(versioned, 11))
                .write(Files.createTempDirectory("renamesweep-mr").resolve("multi-release.jar"));

        Run run = sweep("roundtrip", jar.toString());

        Assert.assertTrue(run.summary().contains("class entries: 2 (base 1, multi-release 1)\n"), run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
        Assert.assertEquals(run.exitCode, 0);
    }

    @Test
    public void testAJarBuiltFromAModelWithAChangedFieldIsOneFailureThatNamesTheEntry() throws Exception {
        Path directory = Files.createTempDirectory("renamesweep-changed");
        ClassFile alpha = ClassFileFixtures.load(Files.readAllBytes(classes().resolve("pkg/Alpha.class")));
        // the model says the SourceFile attribute is 9 bytes long; javac wrote 2: the file cannot be read back
        for (Attribute attribute : alpha.getAttributeList()) {
            if (attribute instanceof SourceFileAttribute) {
                attribute.setAttributeLength(9);
            }
        }
        ByteArrayOutputStream changed = new ByteArrayOutputStream();
        new EntrySizeDumpBuilder(changed).dump(alpha);
        Path jar = JarFixtures.jar()
                .add(JarFixtures.file("pkg/Alpha.class", changed.toByteArray()))
                .add(JarFixtures.file("pkg/Beta.class", Files.readAllBytes(classes().resolve("pkg/Beta.class"))))
                .write(directory.resolve("changed.jar"));

        Run run = sweep("roundtrip", jar.toString());

        Assert.assertTrue(run.summary().contains("class entries: 2 (base 2, multi-release 0)\n"), run.summary());
        Assert.assertTrue(run.summary().contains("failures: 1 ("), run.summary());
        Assert.assertTrue(run.summary().contains("load errors: 1"), run.summary());
        Assert.assertTrue(run.summary().contains("pkg/Alpha.class"), "the entry is named: " + run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: FAILURES=1\n"), run.summary());
        Assert.assertEquals(run.exitCode, 1);
    }

    @Test
    public void testTheComparisonNamesEveryEntryThatDiffers() throws Exception {
        // An entry of a jar the sweep did not change is written from its original bytes, so the round trip of a jar
        // never differs on its own; the comparison is what guards the writer, and it is checked here on two jars.
        Path directory = Files.createTempDirectory("renamesweep-compare");
        Path before = JarFixtures.jar()
                .add(JarFixtures.file("a.txt", "one".getBytes(StandardCharsets.UTF_8)).comment("the comment"))
                .add(JarFixtures.file("b.txt", "two".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.directory("d/"))
                .write(directory.resolve("before.jar"));
        Path after = JarFixtures.jar()
                .add(JarFixtures.file("a.txt", "ONE".getBytes(StandardCharsets.UTF_8)))                  // content and comment differ
                .add(JarFixtures.file("b.txt", "two".getBytes(StandardCharsets.UTF_8)).time(java.nio.file.attribute.FileTime.fromMillis(JarFixtures.DEFAULT_TIME.toMillis() + 2000)))
                .add(JarFixtures.file("d/", new byte[0]))                                                    // still a directory: a name that ends with / is one
                .write(directory.resolve("after.jar"));
        Path more = JarFixtures.jar()
                .add(JarFixtures.file("a.txt", "one".getBytes(StandardCharsets.UTF_8)).comment("the comment"))
                .add(JarFixtures.file("b.txt", "two".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.directory("d/"))
                .add(JarFixtures.file("e.txt", "three".getBytes(StandardCharsets.UTF_8)))
                .write(directory.resolve("more.jar"));

        Assert.assertEquals(RenameSweep.compare(before, before), List.of(), "a jar equals itself");
        List<String> differences = RenameSweep.compare(before, after);
        Assert.assertEquals(differences, List.of(
                "a.txt: the content differs, 3 bytes written instead of 3, first difference at offset 0",
                "a.txt: the comment differs, null written instead of the comment",
                "b.txt: the time differs, " + java.nio.file.attribute.FileTime.fromMillis(JarFixtures.DEFAULT_TIME.toMillis() + 2000)
                        + " written instead of " + JarFixtures.DEFAULT_TIME),
                "every difference names its entry: content, comment, time");
        // a directory in the original and a file in the output is a difference of the name first of all
        Path asFile = JarFixtures.jar()
                .add(JarFixtures.file("a.txt", "one".getBytes(StandardCharsets.UTF_8)).comment("the comment"))
                .add(JarFixtures.file("b.txt", "two".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("d", "a file where a directory was".getBytes(StandardCharsets.UTF_8)))
                .write(directory.resolve("as-file.jar"));
        Assert.assertEquals(RenameSweep.compare(before, asFile),
                List.of("entry #2: expected d/, written d"),
                "the names are compared before anything else");
        Assert.assertEquals(RenameSweep.compare(before, more), List.of("3 entries expected, 4 written"));
        Assert.assertEquals(RenameSweep.compare(more, before), List.of("4 entries expected, 3 written"));
    }

    @Test
    public void testWhatIsNotASoundRunIsAFailureNotAResultOk() throws Exception {
        Path directory = Files.createTempDirectory("renamesweep-failures");

        // an empty directory: no jar to sweep
        Path empty = Files.createDirectory(directory.resolve("empty"));
        Run none = sweep("roundtrip", empty.toString());
        Assert.assertTrue(none.summary().contains("jars: 0 found\n"), none.summary());
        Assert.assertTrue(none.summary().endsWith("RESULT: FAILURES=1\n"), none.summary());
        Assert.assertEquals(none.exitCode, 1);

        // a jar without class entries: nothing was round-tripped
        Path resourcesOnly = JarFixtures.jar()
                .add(JarFixtures.file("readme.txt", "no class here".getBytes(StandardCharsets.UTF_8)))
                .write(directory.resolve("resources-only.jar"));
        Run noClasses = sweep("roundtrip", resourcesOnly.toString());
        Assert.assertTrue(noClasses.summary().contains("class entries: 0 (base 0, multi-release 0)\n"), noClasses.summary());
        Assert.assertTrue(noClasses.summary().contains("jars without class entries: 1"), noClasses.summary());
        Assert.assertTrue(noClasses.summary().contains(resourcesOnly.toString()), noClasses.summary());
        Assert.assertTrue(noClasses.summary().endsWith("RESULT: FAILURES=1\n"), noClasses.summary());
        Assert.assertEquals(noClasses.exitCode, 1);

        // a file with the name of a jar that is no zip file
        Path fake = directory.resolve("fake.jar");
        Files.writeString(fake, "not a zip file", StandardCharsets.UTF_8);
        Run unreadable = sweep("roundtrip", fake.toString());
        Assert.assertTrue(unreadable.summary().contains("unreadable jars: 1"), unreadable.summary());
        Assert.assertTrue(unreadable.summary().endsWith("RESULT: FAILURES=1\n"), unreadable.summary());
        Assert.assertEquals(unreadable.exitCode, 1);

        // fewer jars than the run expects: a full run over the corpus expects exactly seven
        Path sound = soundJar(directory);
        Run expected = sweep("roundtrip", "--expect-jars", "7", sound.toString());
        Assert.assertTrue(expected.summary().contains("jars: 1 found, expected 7\n"), expected.summary());
        Assert.assertTrue(expected.summary().endsWith("RESULT: FAILURES=1\n"), expected.summary());
        Assert.assertEquals(expected.exitCode, 1);
        // one failure more when the jar itself fails too
        Run both = sweep("roundtrip", "--expect-jars", "7", resourcesOnly.toString());
        Assert.assertTrue(both.summary().endsWith("RESULT: FAILURES=2\n"), both.summary());
        Assert.assertEquals(both.exitCode, 1);
    }

    @Test
    public void testADirectoryIsSearchedForJarsAndTheExpectedNumberMayBeGiven() throws Exception {
        Path directory = Files.createTempDirectory("renamesweep-directory");
        Path classes = classes();
        JarFixtures.jar().addAll(JarFixtures.classFiles(classes)).write(directory.resolve("first.jar"));
        JarFixtures.jar().addAll(JarFixtures.classFiles(classes)).write(directory.resolve("second.jar"));
        Files.writeString(directory.resolve("notes.txt"), "not a jar", StandardCharsets.UTF_8);

        Run run = sweep("roundtrip", "--expect-jars", "2", directory.toString());

        Assert.assertTrue(run.summary().contains("jars: 2 found, expected 2\n"), run.summary());
        Assert.assertTrue(run.summary().contains("class entries: 4 (base 4, multi-release 0)\n"), run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
        Assert.assertEquals(run.exitCode, 0);
    }

    @Test
    public void testABadCommandLineIsRejected() throws IOException {
        expectRejected();
        expectRejected("roundtrip");
        expectRejected("roundtrip", "--no-such-option", "x");
        expectRejected("roundtrip", "--expect-jars");
        expectRejected("roundtrip", "--expect-jars", "seven", "x");
        expectRejected("roundtrip", "a", "b");
        expectRejected("classes", "x");
        expectRejected("roundtrip", "notes.txt");
    }
}
