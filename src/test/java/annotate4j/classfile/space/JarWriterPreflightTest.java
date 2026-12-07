package annotate4j.classfile.space;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The jar writer of plan task 1.2 does not trust the space to be consistent: before it
 * creates anything it checks the paths it is about to write under. Two entries under one
 * path are refused — a zip with one name twice is refused already when it is read — and so
 * is a path that would change the version of a class when written and read again: a class
 * added by hand under {@code META-INF/versions/9/...}, or a base file renamed by hand into
 * such a path. Nothing is written then: no destination, no temporary file.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class JarWriterPreflightTest {

    private static ClassSpace load(Path source) throws Exception {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(source);
        }
    }

    private static List<String> listing(Path directory) throws IOException {
        List<String> names = new ArrayList<String>();
        try (var files = Files.list(directory)) {
            files.forEach(file -> names.add(file.getFileName().toString()));
        }
        names.sort(null);
        return names;
    }

    private static byte[] alphaBytes() throws IOException {
        return Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Alpha.class"));
    }

    /**
     * Renames a class by hand, through its model only: the {@code CONSTANT_Utf8_info} its
     * {@code this_class} names becomes the new name, and the model is announced as changed.
     * The space is not told that the node changed its name — which is what makes the state
     * inconsistent, and what the writer must not trust.
     */
    private static void renameByHand(ClassSpace space, ClassFileEntry entry, String newName) {
        ClassFile file = entry.classFile();
        ConstantPoolItem classInfo = file.getConstantPoolList().get((file.getThisClassIndex() & 0xFFFF) - 1);
        Utf8Info name = (Utf8Info) file.getConstantPoolList().get((((ClassInfo) classInfo).getNameIndex() & 0xFFFF) - 1);
        byte[] bytes = newName.getBytes(StandardCharsets.UTF_8);
        name.setBytes(bytes);
        name.setLength((short) bytes.length);
        space.markChanged(entry);
        Assert.assertEquals(entry.binaryName(), newName, "the model now names the class " + newName);
    }

    @Test
    public void testAZipWithOneNameTwiceIsRefusedWhenItIsRead() throws Exception {
        Path jar = Files.write(Files.createTempDirectory("jarwriter-preflight").resolve("twice.jar"),
                JarFixtures.zipWithOneNameTwice("dup.txt", "one".getBytes(StandardCharsets.UTF_8), "two".getBytes(StandardCharsets.UTF_8)));

        ClassSpaceException refused = Assert.expectThrows(ClassSpaceException.class, () -> load(jar));

        Assert.assertTrue(refused.getMessage().contains("dup.txt"), refused.getMessage());
    }

    @Test
    public void testTheWriterRefusesTwoEntriesUnderOnePathBeforeItWritesAnything() throws Exception {
        Path directory = Files.createTempDirectory("jarwriter-preflight");
        byte[] gamma = Files.readAllBytes(ClassFileFixtures.compileDirectory(
                Map.of("pkg/Gamma.java", "package pkg;\n\npublic class Gamma {\n}\n"), "--release", "8").resolve("pkg/Gamma.class"));
        // the class pkg/Gamma is stored under pkg/Beta.class, a path that is not its own and that it keeps
        Path source = JarFixtures.jar()
                .add(JarFixtures.file("pkg/Beta.class", gamma))
                .add(JarFixtures.file("pkg/Alpha.class", alphaBytes()))
                .write(directory.resolve("source.jar"));
        ClassSpace space = load(source);
        Assert.assertEquals(ClassSpaceTest.names(space), List.of("pkg/Gamma", "pkg/Alpha"));
        // pkg/Alpha is renamed by hand into pkg/Beta: it would be written under its new canonical path
        ClassFileEntry alpha = space.node("pkg/Alpha").base().orElseThrow();
        renameByHand(space, alpha, "pkg/Beta");
        Assert.assertEquals(alpha.outputPath(), "pkg/Beta.class");
        Assert.assertEquals(space.node("pkg/Gamma").base().orElseThrow().outputPath(), "pkg/Beta.class");
        Path out = directory.resolve("out.jar");

        ClassSpaceException refused = Assert.expectThrows(ClassSpaceException.class, () -> space.write(out));

        Assert.assertTrue(refused.getMessage().contains("pkg/Beta.class"), refused.getMessage());
        Assert.assertTrue(refused.getMessage().contains("pkg/Gamma") || refused.getMessage().contains("source.jar"),
                "the message names the entries: " + refused.getMessage());
        Assert.assertFalse(Files.exists(out), "nothing was written");
        Assert.assertEquals(listing(directory), List.of("source.jar"), "and no temporary file either");
    }

    @Test
    public void testAClassAddedByHandUnderAMultiReleasePathIsRefused() throws Exception {
        ClassFile alpha = ClassFileFixtures.load(alphaBytes());
        renameIn(alpha, "META-INF/versions/9/pkg/Alpha");
        ClassSpace space = new ClassSpace();

        ClassSpaceException refused = Assert.expectThrows(ClassSpaceException.class,
                () -> space.addClass("META-INF/versions/9/pkg/Alpha", alpha));

        Assert.assertTrue(refused.getMessage().contains("META-INF/versions/9/pkg/Alpha.class"), refused.getMessage());
        Assert.assertTrue(space.classes().isEmpty(), "the space stays empty");
    }

    @Test
    public void testTheWriterRefusesAPathThatWouldChangeTheVersionOfAClass() throws Exception {
        Path directory = Files.createTempDirectory("jarwriter-preflight");
        Path source = JarFixtures.jar().add(JarFixtures.file("pkg/Alpha.class", alphaBytes())).write(directory.resolve("source.jar"));
        ClassSpace space = load(source);
        // the base file of pkg/Alpha is renamed by hand under META-INF/versions/9: written there and read again,
        // it would be the file of the version 9 of a class that has no base file
        ClassFileEntry alpha = space.node("pkg/Alpha").base().orElseThrow();
        renameByHand(space, alpha, "META-INF/versions/9/pkg/Alpha");
        Assert.assertEquals(alpha.version(), 0);
        Assert.assertEquals(alpha.outputPath(), "META-INF/versions/9/pkg/Alpha.class");
        Path out = directory.resolve("out.jar");

        ClassSpaceException refused = Assert.expectThrows(ClassSpaceException.class, () -> space.write(out));

        Assert.assertTrue(refused.getMessage().contains("META-INF/versions/9/pkg/Alpha.class"), refused.getMessage());
        Assert.assertFalse(Files.exists(out), "nothing was written");
        Assert.assertEquals(listing(directory), List.of("source.jar"), "and no temporary file either");
    }

    @Test
    public void testTheVersionedPathsOfAWellFormedSpacePassThePreflight() throws Exception {
        Path directory = Files.createTempDirectory("jarwriter-preflight");
        Path source = ClassSpaceJarTest.multiRelease().write(directory.resolve("source.jar"));
        ClassSpace space = load(source);

        JarWriteReport report = space.write(directory.resolve("out.jar"));

        Assert.assertEquals(report.problems(), List.of(), "the manifest of the jar says Multi-Release: " + report.problems());
    }

    private static void renameIn(ClassFile file, String newName) {
        ConstantPoolItem classInfo = file.getConstantPoolList().get((file.getThisClassIndex() & 0xFFFF) - 1);
        Utf8Info name = (Utf8Info) file.getConstantPoolList().get((((ClassInfo) classInfo).getNameIndex() & 0xFFFF) - 1);
        byte[] bytes = newName.getBytes(StandardCharsets.UTF_8);
        name.setBytes(bytes);
        name.setLength((short) bytes.length);
    }
}
