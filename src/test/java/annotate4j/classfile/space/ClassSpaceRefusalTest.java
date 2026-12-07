package annotate4j.classfile.space;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The class space of plan task 1.1 when it refuses a source or a source fails: the same
 * class — or the same module, or two files of one multi-release version — twice is a
 * {@link ClassSpaceException} that names the class and both files; two modular jars are
 * two modules, never one class named {@code module-info}, but two of their descriptors
 * may be written under one path; a class file that names neither its class nor its module
 * is refused; a class file the model cannot read is a {@link annotate4j.core.bin.exceptions.FieldReadException}
 * that names the entry; and whatever went wrong, the space is exactly as it was.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ClassSpaceRefusalTest {

    private static final String ALPHA_CLASS = "pkg/Alpha.class";

    /** A jar with the class {@code pkg/Alpha} under the given path. */
    static Path jarWithAlpha(String path) throws IOException {
        byte[] alpha = alphaBytes();
        return JarFixtures.jar().add(JarFixtures.file(path, alpha)).writeTo(Files.createTempDirectory("classspace-refusal"));
    }

    static byte[] alphaBytes() throws IOException {
        return Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve(ALPHA_CLASS));
    }

    /** A module descriptor of version 53.0 compiled from the given declaration. */
    static byte[] descriptor(String module) throws IOException {
        return ClassFileFixtures.compile("module-info", "module " + module + " {\n    requires java.base;\n}\n", "--release", "9");
    }

    static ClassSpace load(Path source) throws Exception {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(source);
        }
    }

    @Test
    public void testTheSameClassTwiceIsRefusedAndNamed() throws Exception {
        // two sources: the second holds a class the first already holds
        ClassSpace space = load(jarWithAlpha(ALPHA_CLASS));
        Path second = jarWithAlpha(ALPHA_CLASS);
        ClassSpaceException across = Assert.expectThrows(ClassSpaceException.class, () -> space.add(second));
        Assert.assertTrue(across.getMessage().contains("pkg/Alpha"), across.getMessage());
        Assert.assertTrue(across.getMessage().contains("twice"), across.getMessage());
        Assert.assertTrue(across.getMessage().contains(ALPHA_CLASS), "the message names the first file: " + across.getMessage());

        // one source: one class under two paths
        byte[] alpha = alphaBytes();
        Path twiceInOneJar = JarFixtures.jar()
                .add(JarFixtures.file(ALPHA_CLASS, alpha))
                .add(JarFixtures.file("other/Alpha.class", alpha))
                .writeTo(Files.createTempDirectory("classspace-refusal"));
        ClassSpaceException inside = Assert.expectThrows(ClassSpaceException.class, () -> load(twiceInOneJar));
        Assert.assertTrue(inside.getMessage().contains("pkg/Alpha"), inside.getMessage());
        Assert.assertTrue(inside.getMessage().contains("other/Alpha.class"), inside.getMessage());

        // by hand
        ClassSpaceException added = Assert.expectThrows(ClassSpaceException.class,
                () -> space.addClass("pkg/Alpha", ClassFileFixtures.load(alpha)));
        Assert.assertTrue(added.getMessage().contains("pkg/Alpha"), added.getMessage());

        // two files of one multi-release version are a duplicate too; the base file and the version 11 are not
        byte[] versioned = Files.readAllBytes(ClassFileFixtures.compileDirectory(Map.of("pkg/V.java", ClassSpaceJarTest.V_11),
                "--release", "11").resolve("pkg/V.class"));
        Path twoOfVersion11 = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/versions/11/pkg/V.class", versioned))
                .add(JarFixtures.file("META-INF/versions/11/other/V.class", versioned))
                .writeTo(Files.createTempDirectory("classspace-refusal"));
        ClassSpaceException versions = Assert.expectThrows(ClassSpaceException.class, () -> load(twoOfVersion11));
        Assert.assertTrue(versions.getMessage().contains("version 11"), versions.getMessage());
        Assert.assertTrue(versions.getMessage().contains("META-INF/versions/11/other/V.class"), versions.getMessage());
    }

    @Test
    public void testTwoModularJarsAreTwoModulesUntilTheirPathsCollide() throws Exception {
        // one descriptor in the root of its jar, one in META-INF/versions/9: no false duplicate of module-info
        Path base = JarFixtures.jar().add(JarFixtures.file("module-info.class", descriptor("corpus.base"))).writeTo(Files.createTempDirectory("classspace-modules"));
        Path versioned = JarFixtures.jar().add(JarFixtures.file("META-INF/versions/9/module-info.class", descriptor("corpus.versioned"))).writeTo(Files.createTempDirectory("classspace-modules"));
        ClassSpace two;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            two = new ClassSpace().addClasses(base).addClasses(versioned);
        }
        Assert.assertEquals(ClassSpaceTest.names(two), List.of("corpus.base", "corpus.versioned"));
        Assert.assertNull(two.node("module-info"));
        Assert.assertEquals(two.node("corpus.base").files().get(0).outputPath(), "module-info.class");
        Assert.assertEquals(two.node("corpus.versioned").files().get(0).outputPath(), "META-INF/versions/9/module-info.class");

        // two descriptors of different modules that would both be written as module-info.class: the paths collide
        Path other = JarFixtures.jar().add(JarFixtures.file("module-info.class", descriptor("corpus.other"))).writeTo(Files.createTempDirectory("classspace-modules"));
        ClassSpaceException collision = Assert.expectThrows(ClassSpaceException.class, () -> two.addClasses(other));
        Assert.assertTrue(collision.getMessage().contains("module-info.class"), collision.getMessage());
        Assert.assertTrue(collision.getMessage().contains(other.toString()), "the message names the second source: " + collision.getMessage());
        Assert.assertFalse(collision.getMessage().contains("twice"), "not a duplicate class: " + collision.getMessage());

        // the same module in the same version twice is a duplicate — named as such, not as a collision of paths
        Path same = JarFixtures.jar().add(JarFixtures.file("META-INF/versions/9/module-info.class", descriptor("corpus.versioned"))).writeTo(Files.createTempDirectory("classspace-modules"));
        ClassSpaceException duplicate = Assert.expectThrows(ClassSpaceException.class, () -> two.addClasses(same));
        Assert.assertTrue(duplicate.getMessage().contains("the module corpus.versioned"), duplicate.getMessage());
        Assert.assertTrue(duplicate.getMessage().contains("twice"), duplicate.getMessage());
        Assert.assertTrue(duplicate.getMessage().contains("version 9"), duplicate.getMessage());
    }

    @Test
    public void testTwoManifestsCollideButTheClassesOfTwoJarsDoNot() throws Exception {
        Path first = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .add(JarFixtures.file(ALPHA_CLASS, alphaBytes()))
                .writeTo(Files.createTempDirectory("classspace-manifests"));
        byte[] beta = Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Beta.class"));
        Path second = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .add(JarFixtures.file("pkg/Beta.class", beta))
                .writeTo(Files.createTempDirectory("classspace-manifests"));

        // add() takes the resources of both jars: two manifests are two entries under one path
        ClassSpaceException manifests = Assert.expectThrows(ClassSpaceException.class, () -> load(first).add(second));
        Assert.assertTrue(manifests.getMessage().contains("META-INF/MANIFEST.MF"), manifests.getMessage());
        // addClasses() takes the class files only: the two jars share one space
        ClassSpace shared;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            shared = new ClassSpace().addClasses(first).addClasses(second);
        }
        Assert.assertEquals(ClassSpaceTest.names(shared), List.of("pkg/Alpha", "pkg/Beta"));
        Assert.assertTrue(shared.entry("META-INF/MANIFEST.MF").isEmpty());
        Assert.assertEquals(shared.entries().size(), 2);
    }

    @Test
    public void testAClassFileThatNamesNeitherItsClassNorItsModuleIsRefused() throws Exception {
        // this_class is 0: the file reads, but it names no class
        Path noClass = JarFixtures.jar().add(JarFixtures.file(ALPHA_CLASS, ClassFileFixtures.minimalClassFile(52, 0)))
                .writeTo(Files.createTempDirectory("classspace-names"));
        ClassSpaceException unnamed = Assert.expectThrows(ClassSpaceException.class, () -> load(noClass));
        Assert.assertTrue(unnamed.getMessage().contains(ALPHA_CLASS), unnamed.getMessage());
        Assert.assertTrue(unnamed.getMessage().contains("this_class"), unnamed.getMessage());

        // the ACC_MODULE flag without a Module attribute: the file names no module
        ClassFileFixtures.ClassFileBuilder builder = new ClassFileFixtures.ClassFileBuilder().accessFlags(0x8000);
        byte[] noModule = builder.build(53, 0);
        Path moduleNameMissing = JarFixtures.jar().add(JarFixtures.file("module-info.class", noModule))
                .writeTo(Files.createTempDirectory("classspace-names"));
        ClassSpaceException unmoduled = Assert.expectThrows(ClassSpaceException.class, () -> load(moduleNameMissing));
        Assert.assertTrue(unmoduled.getMessage().contains("module-info.class"), unmoduled.getMessage());
        Assert.assertTrue(unmoduled.getMessage().contains("module_name_index"), unmoduled.getMessage());

        // the same model by hand: an IllegalArgumentException, the name is an argument of the call
        Assert.assertThrows(IllegalArgumentException.class, () -> new ClassSpace().addClass("sample/Sample", ClassFileFixtures.load(noModule)));
    }

    @Test
    public void testASourceOfNoKnownKindOrAMissingSourceIsRefused() throws Exception {
        Path directory = Files.createTempDirectory("classspace-kinds");
        Assert.assertThrows(NoSuchFileException.class, () -> ClassSpace.load(directory.resolve("missing.jar")));
        Path text = directory.resolve("notes.txt");
        Files.writeString(text, "not a jar", StandardCharsets.UTF_8);
        ClassSpaceException kind = Assert.expectThrows(ClassSpaceException.class, () -> ClassSpace.load(text));
        Assert.assertTrue(kind.getMessage().contains("neither a jar or zip file"), kind.getMessage());
        Path fake = directory.resolve("fake.jar");
        Files.writeString(fake, "not a zip file either", StandardCharsets.UTF_8);
        ClassSpaceException notAZip = Assert.expectThrows(ClassSpaceException.class, () -> ClassSpace.load(fake));
        Assert.assertTrue(notAZip.getMessage().contains("not a jar or zip file"), notAZip.getMessage());
    }

    @Test
    public void testAClassFileTheModelCannotReadFailsWithTheEntryNamed() throws Exception {
        byte[] alpha = alphaBytes();
        byte[] broken = Arrays.copyOf(alpha, alpha.length / 3);           // cut inside the constant pool
        Path directory = Files.createTempDirectory("classspace-broken");

        Path jar = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .add(JarFixtures.file("pkg/Broken.class", broken))
                .writeTo(directory);
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            annotate4j.core.bin.exceptions.FieldReadException fromJar = Assert.expectThrows(
                    annotate4j.core.bin.exceptions.FieldReadException.class, () -> ClassSpace.load(jar));
            Assert.assertTrue(fromJar.getMessage().contains("pkg/Broken.class"), fromJar.getMessage());
            Assert.assertTrue(fromJar.getMessage().contains(jar.toString()), fromJar.getMessage());

            Path dir = directory.resolve("classes");
            Files.createDirectories(dir.resolve("pkg"));
            Files.write(dir.resolve("pkg/Broken.class"), broken);
            annotate4j.core.bin.exceptions.FieldReadException fromDirectory = Assert.expectThrows(
                    annotate4j.core.bin.exceptions.FieldReadException.class, () -> ClassSpace.load(dir));
            Assert.assertTrue(fromDirectory.getMessage().contains("pkg/Broken.class"), fromDirectory.getMessage());

            annotate4j.core.bin.exceptions.FieldReadException fromFile = Assert.expectThrows(
                    annotate4j.core.bin.exceptions.FieldReadException.class, () -> ClassSpace.load(dir.resolve("pkg/Broken.class")));
            Assert.assertTrue(fromFile.getMessage().contains("Broken.class"), fromFile.getMessage());
        }
    }

    @Test
    public void testAFailedSourceLeavesTheSpaceAsItWas() throws Exception {
        Path good = jarWithAlpha(ALPHA_CLASS);
        ClassSpace space = load(good);
        long stamp = space.versionStamp();

        byte[] alpha = alphaBytes();
        byte[] broken = Arrays.copyOf(alpha, alpha.length / 3);
        Path bad = JarFixtures.jar()
                .add(JarFixtures.file("pkg/Good.class", Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Beta.class"))))
                .add(JarFixtures.file("pkg/Broken.class", broken))
                .writeTo(Files.createTempDirectory("classspace-atomic"));
        // the duplicate of a class the space holds fails after the whole source was read
        Path duplicate = jarWithAlpha(ALPHA_CLASS);

        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            Assert.expectThrows(annotate4j.core.bin.exceptions.FieldReadException.class, () -> space.add(bad));
            Assert.expectThrows(annotate4j.core.bin.exceptions.FieldReadException.class, () -> space.addClasses(bad));
            Assert.expectThrows(ClassSpaceException.class, () -> space.add(duplicate));
            Assert.expectThrows(ClassSpaceException.class, () -> space.addClasses(duplicate));
        }
        Assert.assertEquals(ClassSpaceTest.names(space), List.of("pkg/Alpha"));
        Assert.assertEquals(space.entries().size(), 1);
        Assert.assertEquals(space.versionStamp(), stamp, "a refused source does not change the space");

        // the next source gets the sequence number the failed ones did not consume
        byte[] beta = Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Beta.class"));
        Path next = JarFixtures.jar().add(JarFixtures.file("pkg/Beta.class", beta)).writeTo(Files.createTempDirectory("classspace-atomic"));
        space.add(next);
        Assert.assertEquals(ClassSpaceTest.names(space), List.of("pkg/Alpha", "pkg/Beta"));
        Assert.assertEquals(space.entries().get(1).sourceSequence(), 1);
        Assert.assertEquals(space.versionStamp(), stamp + 1);
    }

    @Test
    public void testMarkChangedAnnouncesAChangedModelAndAdvancesTheStamp() throws Exception {
        ClassSpace space = load(jarWithAlpha(ALPHA_CLASS));
        ClassFileEntry alpha = space.node("pkg/Alpha").base().orElseThrow();
        long stamp = space.versionStamp();
        Assert.assertFalse(alpha.isChanged());

        // an entry of another space is not ours to mark
        ClassFileEntry foreign = load(jarWithAlpha(ALPHA_CLASS)).node("pkg/Alpha").base().orElseThrow();
        Assert.assertThrows(IllegalArgumentException.class, () -> space.markChanged(foreign));
        Assert.assertEquals(space.versionStamp(), stamp);

        space.markChanged(alpha);
        Assert.assertTrue(alpha.isChanged());
        Assert.assertEquals(space.versionStamp(), stamp + 1);
        Assert.assertSame(alpha.classFile(), space.node("pkg/Alpha").base().orElseThrow().classFile(), "the model is the same object");

        // announcing the same entry again is allowed: the model may have changed again
        space.markChanged(alpha);
        Assert.assertEquals(space.versionStamp(), stamp + 2);
        Assert.assertTrue(alpha.isChanged());
    }
}
