package annotate4j.classfile.handler;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.rename.EditPlanTest.FullPoolClass;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodRefInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
        return classes("8");
    }

    /** {@code pkg/Alpha} with a method and {@code pkg/Beta} without one, compiled for a release. */
    private static Path classes(String release) throws IOException {
        return ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Alpha.java", "package pkg;\n\npublic class Alpha {\n    public int value() {\n        return 1;\n    }\n}\n",
                "pkg/Beta.java", "package pkg;\n\npublic class Beta {\n}\n"), "--release", release);
    }

    /** A jar with two classes under their paths, a resource and two directory entries. */
    private static Path soundJar(Path directory) throws IOException {
        return soundJar(directory, "8");
    }

    private static Path soundJar(Path directory, String release) throws IOException {
        Path classes = classes(release);
        return JarFixtures.jar()
                .add(JarFixtures.directory("META-INF/"))
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .addAll(JarFixtures.classFiles(classes))
                .add(JarFixtures.file("pkg/readme.txt", "not a class file".getBytes(StandardCharsets.UTF_8)))
                .write(directory.resolve("sound.jar"));
    }

    private static Run sweep(RenameSweep tool, String... args) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int exitCode = tool.run(args, new PrintStream(out, true, StandardCharsets.UTF_8));
        return new Run(exitCode, out.toString(StandardCharsets.UTF_8));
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
        expectRejected("cleanup", "x");
        expectRejected("roundtrip", "notes.txt");
        expectRejected("roundtrip", "--adapt-strings", "x");
    }

    // ---- the modes members and families (plan task 6.5) ----

    /** A jar with a field and a private or static method each, and a family of two. */
    private static Path memberJar(Path directory) throws IOException {
        Path classes = ClassFileFixtures.compileDirectory(java.util.Map.of(
                "pkg/Alpha.java", "package pkg;\n\npublic class Alpha {\n    private int hidden = 1;\n\n"
                        + "    public int value() {\n        return hidden;\n    }\n}\n",
                "pkg/Task.java", "package pkg;\n\npublic interface Task {\n    void run();\n}\n",
                "pkg/One.java", "package pkg;\n\npublic class One implements Task {\n    public void run() {\n    }\n}\n",
                "pkg/Beta.java", "package pkg;\n\npublic class Beta {\n}\n"), "--release", "8");
        return JarFixtures.jar()
                .add(JarFixtures.directory("META-INF/"))
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .addAll(JarFixtures.classFiles(classes))
                .write(directory.resolve("members.jar"));
    }

    @Test
    public void testEveryPrivateMemberOfAJarIsRenamedWithTheResultOk() throws Exception {
        Path jar = memberJar(Files.createTempDirectory("renamesweep-members"));

        Run run = sweep("members", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().contains("mode: members\n"), run.summary());
        // the field of Alpha is renamed; the constructors are refused with E-RESERVED-NAME
        Assert.assertTrue(run.summary().contains("members: 1 candidates, 1 renamed, 0 diagnosed rejected\n"),
                run.summary());
        Assert.assertTrue(run.summary().contains("RESULT: OK\n"), run.summary());
    }

    @Test
    public void testEveryFamilyOfAJarIsRenamedWithOneNamePerFamily() throws Exception {
        Path jar = memberJar(Files.createTempDirectory("renamesweep-families"));

        Run run = sweep("families", "--adapt-strings", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().contains("mode: families\n"), run.summary());
        // the field, the method of Alpha, and the family of run() of the interface and of its implementation
        Assert.assertTrue(run.summary().contains("members and families: 3 candidates, 3 renamed, 0 diagnosed rejected\n"),
                run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
    }

    @Test
    public void testTheModesMembersAndFamiliesRejectABadCommandLine() throws Exception {
        expectRejected("members");
        expectRejected("members", "--unknown", "x.jar");
        expectRejected("families", "--expect-jars");
        expectRejected("unknown", "x.jar");
    }

    // ---- the mode classes (plan task 5.7) ----

    private static final String HIGH = "package p;\n\npublic interface High {\n}\n";

    @Test
    public void testEveryClassOfAJarIsRenamedAndTheOraclesAreGreenWithTheResultOk() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));

        Run run = sweep("classes", "--adapt-strings", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().contains("mode: classes\n"), run.summary());
        Assert.assertTrue(run.summary().contains("classes: 2 candidates, 2 renamed, 0 diagnosed rejected\n"), run.summary());
        Assert.assertTrue(run.summary().contains("class files written and read again: 2\n"), run.summary());
        Assert.assertTrue(run.summary().contains("failures: 0 ("), run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
    }

    @Test
    public void testEveryJarOfADirectoryIsRenamedAndTheCountersAreSummed() throws Exception {
        // two jars in two directories of the source, one of them below another: the source is searched recursively
        Path root = Files.createTempDirectory("renamesweep-classes");
        soundJar(Files.createDirectory(root.resolve("one")));
        soundJar(Files.createDirectory(Files.createDirectory(root.resolve("two")).resolve("nested")));

        Run run = sweep("classes", "--adapt-strings", "--expect-jars", "2", root.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().contains("jars: 2 found, expected 2\n"), run.summary());
        Assert.assertTrue(run.summary().contains("classes: 4 candidates, 4 renamed, 0 diagnosed rejected\n"), run.summary());
        Assert.assertTrue(run.summary().contains("class files written and read again: 4\n"), run.summary());
        Assert.assertTrue(run.summary().contains("runtime views of the spaces: 2\n"), run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
    }

    @Test
    public void testAClassTheRenamingCanNotBeAppliedForIsDiagnosedAndRejected() throws Exception {
        // the class with the full pool of the test of plan task 5.1 implements p/High twice through one class entry
        // and loads the binary name of p/High as a string constant: the entry of that name is shared, so the new
        // name of p/High needs an entry in a pool that can hold none — p/High can not be renamed in this jar,
        // whichever other class is renamed with it. The own name of sample/Sample is an entry of its own and is
        // changed in place, and nothing refers to other/Other: the two are renamed
        Path high = ClassFileFixtures.compileDirectory(Map.of("p/High.java", HIGH, "other/Other.java", ""
                + "package other;\n\npublic class Other {\n}\n"), "--release", "8");
        Path jar = JarFixtures.jar()
                .add(JarFixtures.file("p/High.class", Files.readAllBytes(high.resolve("p/High.class"))))
                .add(JarFixtures.file("other/Other.class", Files.readAllBytes(high.resolve("other/Other.class"))))
                .add(JarFixtures.file("sample/Sample.class", FullPoolClass.bytes("p/High")))
                .write(Files.createTempDirectory("renamesweep-classes").resolve("full.jar"));

        Run run = sweep("classes", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().contains("classes: 3 candidates, 2 renamed, 1 diagnosed rejected\n"), run.summary());
        Assert.assertTrue(run.summary().contains("class files written and read again: 3\n"), run.summary());
        Assert.assertTrue(run.summary().contains("\nfull.jar: p/High is left as it is: [E-POOL-OVERFLOW] sample/Sample@base: the constant pool of"
                + " sample/Sample@base"), run.summary());
        Assert.assertFalse(run.summary().contains("sample/Sample is left as it is"), run.summary());
        Assert.assertFalse(run.summary().contains("other/Other is left as it is"), run.summary());
        Assert.assertTrue(run.summary().endsWith("RESULT: OK\n"), run.summary());
    }

    @Test
    public void testAClassNameTheRenamingDoesNotChangeIsAFailureInThreeOracles() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));
        // the seam of the tests: after the renaming the name of pkg/Alpha is put back in its own file
        RenameSweep tool = new RenameSweep().hook(new RenameSweep.Hook() {
            @Override
            public void afterRenaming(ClassSpace space, Map<String, String> classes) {
                ClassFileEntry alpha = space.node("renamed/pkg/Alpha").files().get(0);
                new PoolEditor(alpha.classFile(), space.linker().file(alpha))
                        .setClassName(alpha.classFile().getThisClassIndex() & 0xFFFF, "pkg/Alpha");
                space.markChanged(alpha);
            }
        });

        Run run = sweep(tool, "classes", jar.toString());

        Assert.assertEquals(run.exitCode(), 1, run.summary());
        Assert.assertTrue(run.summary().contains("RESULT: FAILURES="), run.summary());
        for (String kind : List.of("stale types", "references outside the jar", "virtual machine")) {
            Assert.assertTrue(run.summary().matches("(?s).*failures: [1-9][0-9]* \\(.*" + kind + ": [1-9][0-9]*.*"), kind + " is a failure:\n" + run.summary());
        }
    }

    @Test
    public void testANewViolationOfTheValidatorIsAFailure() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"), "21");
        RenameSweep tool = new RenameSweep().hook(new RenameSweep.Hook() {
            @Override
            public void afterRenaming(ClassSpace space, Map<String, String> classes) {
                // a flag the specification assigns to a method only up to class file 60.0, on a method of 65.0: V-09
                ClassFileEntry beta = space.node("renamed/pkg/Beta").files().get(0);
                beta.classFile().getMethodList().get(0).setAccessFlags((short) (0x0800 | 0x0001));
                space.markChanged(beta);
            }
        });

        Run run = sweep(tool, "classes", jar.toString());

        Assert.assertEquals(run.exitCode(), 1, run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*failures: [1-9][0-9]* \\(.*new validator violations: [1-9][0-9]*.*"), run.summary());
        Assert.assertTrue(run.summary().contains("V-09"), run.summary());
    }

    @Test
    public void testAReferenceThatResolvesToAnotherDeclarationIsAFailure() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Alpha.java", "package pkg;\n\npublic class Alpha {\n    public int value() {\n        return 1;\n    }\n\n"
                        + "    public int other() {\n        return 2;\n    }\n}\n",
                "pkg/Beta.java", "package pkg;\n\npublic class Beta {\n    public int sum() {\n        return new Alpha().value()"
                        + " + new Alpha().other();\n    }\n}\n"), "--release", "8");
        Path jar = JarFixtures.jar().addAll(JarFixtures.classFiles(classes))
                .write(Files.createTempDirectory("renamesweep-classes").resolve("calls.jar"));
        RenameSweep tool = new RenameSweep().hook(new RenameSweep.Hook() {
            @Override
            public void afterRenaming(ClassSpace space, Map<String, String> classes) {
                // the two references of pkg/Beta to the methods of pkg/Alpha are pointed at the name and type of each
                // other: every index is valid, no text names a class by its old name, the written file is written again
                // as it was read, and nothing runs the calls — and each reference resolves to the other declaration
                ClassFileEntry beta = space.node("renamed/pkg/Beta").files().get(0);
                List<ConstantPoolItem> pool = beta.classFile().getConstantPoolList();
                List<MethodRefInfo> references = new ArrayList<MethodRefInfo>();
                for (ConstantPoolItem item : pool) {
                    if (item instanceof MethodRefInfo reference) {
                        NameAndTypeInfo pair = (NameAndTypeInfo) pool.get((reference.getNameAndTypeIndex() & 0xFFFF) - 1);
                        String name = ((Utf8Info) pool.get((pair.getNameIndex() & 0xFFFF) - 1)).getBytesStr();
                        if (name.equals("value") || name.equals("other")) {
                            references.add(reference);
                        }
                    }
                }
                Assert.assertEquals(references.size(), 2, "a reference to value and a reference to other");
                short first = references.get(0).getNameAndTypeIndex();
                references.get(0).setNameAndTypeIndex(references.get(1).getNameAndTypeIndex());
                references.get(1).setNameAndTypeIndex(first);
                space.markChanged(beta);
            }
        });

        Run run = sweep(tool, "classes", jar.toString());

        Assert.assertEquals(run.exitCode(), 1, run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*failures: [1-9][0-9]* \\(.*state of the references: [1-9][0-9]*.*"),
                run.summary());
        for (String kind : List.of("new validator violations", "class files not written again as read", "stale types",
                "references outside the jar", "virtual machine")) {
            Assert.assertTrue(run.summary().matches("(?s).*" + kind + ": 0[,)].*"), kind + " sees nothing:\n" + run.summary());
        }
    }

    @Test
    public void testAFileThatCanBeWrittenOnlyWithAnErrorIsAFailure() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));
        RenameSweep tool = new RenameSweep().hook(new RenameSweep.Hook() {
            @Override
            public void afterRenaming(ClassSpace space, Map<String, String> classes) {
                // the length of a text no longer says how many bytes follow: the dumper refuses the file
                ClassFileEntry beta = space.node("renamed/pkg/Beta").files().get(0);
                for (ConstantPoolItem item : beta.classFile().getConstantPoolList()) {
                    if (item instanceof Utf8Info text) {
                        text.setLength((short) (text.getBytes().length - 1));
                    }
                }
                space.markChanged(beta);
            }
        });

        Run run = sweep(tool, "classes", jar.toString());

        Assert.assertEquals(run.exitCode(), 1, run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*failures: [1-9][0-9]* \\(.*write errors: [1-9][0-9]*.*"), run.summary());
    }

    @Test
    public void testTheModeClassesRejectsABadCommandLine() throws Exception {
        expectRejected("classes");
        expectRejected("classes", "--no-such-option", "x");
        expectRejected("classes", "notes.txt");
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));
        expectRejected("classes", jar.toString(), jar.toString());
        expectRejected("classes", jar.toString(), "--expect-jars");
    }

    // ---- the report of the modes: the timings, the counts and the saved failures (plan task 7.3) ----

    /** A jar whose one class keeps a string constant of the same bytes as its own binary name. */
    private static Path sharedNameJar(Path directory) throws IOException {
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Alpha.java", "package pkg;\n\npublic class Alpha {\n    public String self() {\n"
                        + "        return \"pkg/Alpha\";\n    }\n}\n",
                "pkg/Beta.java", "package pkg;\n\npublic class Beta {\n}\n"), "--release", "8");
        return JarFixtures.jar().addAll(JarFixtures.classFiles(classes))
                .write(directory.resolve("shared.jar"));
    }

    @Test
    public void testTheSummaryHoldsTheTimingsTheCountsAndThePeakHeap() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));

        Run run = sweep("classes", "--adapt-strings", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*timings: load [0-9]+ ms, link [0-9]+ ms, check [0-9]+ ms, "
                + "apply [0-9]+ ms, write [0-9]+ ms, verify [0-9]+ ms\n.*"), run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*sites: [1-9][0-9]* reference sites\n.*"), run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*copies: [0-9]+ pool entries added\n.*"), run.summary());
        Assert.assertTrue(run.summary().contains("requests: 2 rename requests\n"), run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*peak heap: [1-9][0-9]* MB\n.*"), run.summary());
    }

    @Test
    public void testThePoolEntriesTheRenamingAddsAreCounted() throws Exception {
        // the entry of the name of pkg/Alpha is read by a string constant too: the new name
        // of the class needs an entry of its own, and the run says how many were added
        Path jar = sharedNameJar(Files.createTempDirectory("renamesweep-classes"));

        Run run = sweep("classes", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().contains("classes: 2 candidates, 2 renamed, 0 diagnosed rejected\n"),
                run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*copies: [1-9][0-9]* pool entries added\n.*"), run.summary());
    }

    @Test
    public void testTheModeMembersReportsTheTimingsAndTheCountsToo() throws Exception {
        Path jar = memberJar(Files.createTempDirectory("renamesweep-members"));

        Run run = sweep("members", jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*timings: load [0-9]+ ms, link [0-9]+ ms, check [0-9]+ ms, "
                + "apply [0-9]+ ms, write [0-9]+ ms, verify [0-9]+ ms\n.*"), run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*sites: [1-9][0-9]* reference sites\n.*"), run.summary());
        Assert.assertTrue(run.summary().contains("requests: 1 rename requests\n"), run.summary());
        Assert.assertTrue(run.summary().matches("(?s).*peak heap: [1-9][0-9]* MB\n.*"), run.summary());
    }

    @Test
    public void testSaveFailuresWritesTheReportAndKeepsTheJarOfAFailingRun() throws Exception {
        Path saved = Files.createTempDirectory("renamesweep-save");
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));
        // the seam of the tests: after the renaming the name of pkg/Alpha is put back in its own file,
        // which the stale-type, the reference and the virtual-machine oracles see
        RenameSweep tool = new RenameSweep().hook(new RenameSweep.Hook() {
            @Override
            public void afterRenaming(ClassSpace space, Map<String, String> classes) {
                ClassFileEntry alpha = space.node("renamed/pkg/Alpha").files().get(0);
                new PoolEditor(alpha.classFile(), space.linker().file(alpha))
                        .setClassName(alpha.classFile().getThisClassIndex() & 0xFFFF, "pkg/Alpha");
                space.markChanged(alpha);
            }
        });

        Run run = sweep(tool, "classes", "--save-failures", saved.toString(), jar.toString());

        Assert.assertEquals(run.exitCode(), 1, run.summary());
        Path report = saved.resolve("summary.txt");
        Assert.assertTrue(Files.isRegularFile(report), "the report is saved: " + saved);
        Assert.assertTrue(Files.readString(report, StandardCharsets.UTF_8).matches("(?s).*RESULT: FAILURES=[1-9][0-9]*\n"),
                Files.readString(report, StandardCharsets.UTF_8));
        try (Stream<Path> kept = Files.list(saved)) {
            Assert.assertTrue(kept.filter(path -> path.getFileName().toString().endsWith(".jar")).findAny().isPresent(),
                    "the jar of the failing run is kept in " + saved);
        }
    }

    @Test
    public void testASoundRunWithSaveFailuresKeepsTheReportAndNoJar() throws Exception {
        Path saved = Files.createTempDirectory("renamesweep-save");
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));

        Run run = sweep("classes", "--save-failures", saved.toString(), jar.toString());

        Assert.assertEquals(run.exitCode(), 0, run.summary());
        Assert.assertTrue(Files.readString(saved.resolve("summary.txt"), StandardCharsets.UTF_8).endsWith("RESULT: OK\n"),
                "the report is saved");
        try (Stream<Path> kept = Files.list(saved)) {
            Assert.assertEquals(kept.filter(path -> path.getFileName().toString().endsWith(".jar")).count(), 0,
                    "a sound run keeps no jar");
        }
    }

    @Test
    public void testTheOptionSaveFailuresIsGivenADirectory() throws Exception {
        Path jar = soundJar(Files.createTempDirectory("renamesweep-classes"));
        Path file = Files.createTempFile("renamesweep-save", ".txt");
        expectRejected("classes", "--save-failures");
        expectRejected("classes", "--save-failures", file.toString(), jar.toString());
        expectRejected("roundtrip", "--save-failures");
    }
}
