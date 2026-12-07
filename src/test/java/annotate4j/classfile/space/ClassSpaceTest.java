package annotate4j.classfile.space;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The class space of plan task 1.1 on the sources a test makes — a directory, a single
 * class file, a model added by hand: a node is named by {@code this_class}, a resource is
 * reachable by its relative path, the entries keep their source, their path and their
 * order, and a model given to {@code addClass} stays the same object. The jars —
 * multi-release layouts, module descriptors, duplicates, corrupted files — are
 * {@link ClassSpaceJarTest}.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ClassSpaceTest {

    private static final String ALPHA = "package pkg;\n\npublic class Alpha {\n"
            + "    public int value() {\n        return 1;\n    }\n}\n";
    private static final String BETA = "package pkg;\n\npublic class Beta {\n}\n";
    private static final String README = "not a class file";
    private static final String MANIFEST = "Manifest-Version: 1.0\r\n\r\n";

    /** A directory source: two class files of version 52.0, a resource next to them and a manifest. */
    static Path directorySource() throws IOException {
        Path classes = compiledClasses();
        Path source = Files.createTempDirectory("classspace-directory");
        Files.createDirectories(source.resolve("pkg"));
        Files.createDirectories(source.resolve("META-INF"));
        Files.copy(classes.resolve("pkg/Alpha.class"), source.resolve("pkg/Alpha.class"));
        Files.copy(classes.resolve("pkg/Beta.class"), source.resolve("pkg/Beta.class"));
        Files.writeString(source.resolve("pkg/readme.txt"), README, StandardCharsets.UTF_8);
        Files.writeString(source.resolve("META-INF/MANIFEST.MF"), MANIFEST, StandardCharsets.UTF_8);
        return source;
    }

    /** The class files {@code pkg/Alpha} and {@code pkg/Beta} compiled with {@code --release 8}. */
    static Path compiledClasses() throws IOException {
        return ClassFileFixtures.compileDirectory(Map.of("pkg/Alpha.java", ALPHA, "pkg/Beta.java", BETA),
                "--release", "8");
    }

    static List<String> names(ClassSpace space) {
        List<String> names = new ArrayList<>();
        for (ClassNode node : space.classes()) {
            names.add(node.name());
        }
        return names;
    }

    @Test
    public void testADirectoryIsReadIntoClassNodesAndResources() throws Exception {
        Path source = directorySource();

        ClassSpace space = ClassSpace.load(source);

        // the nodes are named by this_class of the files, not by their paths
        Assert.assertEquals(names(space), List.of("pkg/Alpha", "pkg/Beta"));
        ClassNode alpha = space.node("pkg/Alpha");
        Assert.assertNotNull(alpha, "the node of pkg/Alpha");
        Assert.assertEquals(alpha.name(), "pkg/Alpha");
        Assert.assertFalse(alpha.isModule());
        Assert.assertNull(space.node("pkg/Missing"), "a class the space does not hold has no node");

        // a class that is not multi-release has exactly one file, its base file
        ClassFileEntry entry = alpha.base().orElseThrow();
        Assert.assertEquals(alpha.files(), List.of(entry));
        Assert.assertEquals(alpha.version(entry), OptionalInt.of(0));
        Assert.assertEquals(entry.version(), 0);
        Assert.assertEquals(entry.binaryName(), "pkg/Alpha");
        Assert.assertFalse(entry.isModule());
        Assert.assertEquals(entry.classFile().getMajorVersion(), (short) 52, "the model of the file");
        Assert.assertEquals(entry.classFile().getMinorVersion(), (short) 0);

        // the resource is reachable by its relative path and keeps its bytes
        StoredEntry readme = space.entry("pkg/readme.txt").orElseThrow();
        Assert.assertFalse(readme.isClassFile());
        Assert.assertFalse(readme.isDirectory());
        Assert.assertEquals(readme.originalBytes(), README.getBytes(StandardCharsets.UTF_8));
        Assert.assertTrue(space.entry("pkg/Missing.txt").isEmpty(), "a resource the space does not hold");
        StoredEntry byPath = space.entry("pkg/Alpha.class").orElseThrow();
        Assert.assertSame(byPath, entry, "a class file is found by its path too");
    }

    @Test
    public void testTheEntriesKeepTheirSourceTheirPathAndTheirOrder() throws Exception {
        Path source = directorySource();

        ClassSpace space = ClassSpace.load(source);

        // the files of a directory, in the order of their relative paths
        List<String> paths = new ArrayList<>();
        for (StoredEntry entry : space.entries()) {
            paths.add(entry.originalPath());
        }
        Assert.assertEquals(paths, List.of("META-INF/MANIFEST.MF", "pkg/Alpha.class", "pkg/Beta.class", "pkg/readme.txt"));

        for (int i = 0; i < 4; i++) {
            StoredEntry entry = space.entries().get(i);
            Assert.assertEquals(entry.source(), java.util.Optional.of(source), "the source of " + entry.originalPath());
            Assert.assertEquals(entry.sourceSequence(), 0, "the first source has the sequence 0");
            Assert.assertEquals(entry.ordinal(), i, "the ordinal of " + entry.originalPath() + " in its source");
            Assert.assertEquals(entry.outputPath(), entry.originalPath(), "an unchanged entry keeps its path");
        }
        Assert.assertFalse(space.entries().get(0).isClassFile(), "the manifest is a resource");
        Assert.assertTrue(space.entries().get(1).isClassFile(), "pkg/Alpha.class is a class file");
        Assert.assertEquals(space.entries().get(1).originalBytes(),
                Files.readAllBytes(source.resolve("pkg/Alpha.class")), "the original bytes are kept");
        StoredEntry manifest = space.entries().get(0);
        Assert.assertEquals(manifest.lastModifiedTime(), Files.getLastModifiedTime(source.resolve("META-INF/MANIFEST.MF")));
        Assert.assertNull(manifest.comment(), "a file of a directory has no comment");
        Assert.assertEquals(manifest.method(), -1, "a file of a directory does not say how it was compressed");
    }

    @Test
    public void testASingleClassFileIsOneNodeUnderItsFileName() throws Exception {
        Path alpha = compiledClasses().resolve("pkg/Alpha.class");

        ClassSpace space = ClassSpace.load(alpha);

        Assert.assertEquals(names(space), List.of("pkg/Alpha"));
        ClassFileEntry entry = space.node("pkg/Alpha").base().orElseThrow();
        Assert.assertEquals(space.entries(), List.of(entry));
        Assert.assertEquals(entry.originalPath(), "Alpha.class", "a single class file is stored under its file name");
        Assert.assertEquals(entry.source(), java.util.Optional.of(alpha));
        Assert.assertEquals(entry.sourceSequence(), 0);
        Assert.assertEquals(entry.ordinal(), 0);
    }

    @Test
    public void testAClassAddedByHandKeepsItsModelAndGetsTheCanonicalPath() throws Exception {
        Path classes = compiledClasses();
        ClassFile alpha = ClassFileFixtures.load(Files.readAllBytes(classes.resolve("pkg/Alpha.class")));
        ClassFile beta = ClassFileFixtures.load(Files.readAllBytes(classes.resolve("pkg/Beta.class")));

        ClassSpace space = new ClassSpace();
        Assert.assertTrue(space.classes().isEmpty());
        Assert.assertTrue(space.entries().isEmpty());
        Assert.assertEquals(space.versionStamp(), 0, "an empty space has the stamp 0");

        Assert.assertSame(space.addClass("pkg/Alpha", alpha), space, "addClass returns the space");

        Assert.assertEquals(names(space), List.of("pkg/Alpha"));
        ClassFileEntry entry = space.node("pkg/Alpha").base().orElseThrow();
        Assert.assertSame(entry.classFile(), alpha, "the space keeps the model it was given");
        Assert.assertEquals(space.entries(), List.of(entry));
        Assert.assertTrue(entry.source().isEmpty(), "a model added by hand has no source");
        Assert.assertNull(entry.originalPath(), "a model added by hand has no original path");
        Assert.assertNull(entry.originalBytes(), "a model added by hand has no original bytes");
        Assert.assertEquals(entry.outputPath(), "pkg/Alpha.class", "without an original path the path is the canonical one");
        Assert.assertFalse(entry.isChanged(), "nothing was changed in the model yet");
        Assert.assertEquals(space.versionStamp(), 1, "adding a class changes the space");

        // the name must be the this_class of the model
        Assert.assertThrows(IllegalArgumentException.class, () -> space.addClass("pkg/Gamma", beta));
        Assert.assertThrows(IllegalArgumentException.class, () -> space.addClass("pkg/Alpha", beta));
        Assert.assertEquals(space.classes().size(), 1, "a refused class leaves the space as it was");
        Assert.assertEquals(space.versionStamp(), 1);
    }
}
