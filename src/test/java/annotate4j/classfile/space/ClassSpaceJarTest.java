package annotate4j.classfile.space;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The class space of plan task 1.1 on jars a test builds: a jar is read entry by entry in
 * the order of its central directory — directory entries and resources included — a node
 * is keyed by {@code this_class} whatever the path of the file, a multi-release jar gives
 * one node with one file per version (the flags may differ per version), and a module
 * descriptor is a node named by its module, never by {@code module-info}.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ClassSpaceJarTest {

    private static final long TIME = JarFixtures.DEFAULT_TIME.toMillis();

    /** A jar with every kind of entry: two directory entries, a manifest, a class under a path that is not its own. */
    static JarFixtures.Jar everyKindOfEntry() throws IOException {
        Path classes = ClassSpaceTest.compiledClasses();
        return JarFixtures.jar()
                .add(JarFixtures.directory("META-INF/").deflated())
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")))
                .add(JarFixtures.directory("pkg/"))
                .add(JarFixtures.file("other/Beta.class", Files.readAllBytes(classes.resolve("pkg/Beta.class"))))
                .add(JarFixtures.file("pkg/Alpha.class", Files.readAllBytes(classes.resolve("pkg/Alpha.class")))
                        .stored().time(FileTime.fromMillis(TIME + 1000)).comment("the class"))
                .add(JarFixtures.file("pkg/readme.txt", "not a class file".getBytes(StandardCharsets.UTF_8)));
    }

    /** The class files of the sources, compiled with the options. */
    static Map<String, byte[]> compiled(Map<String, String> sources, String... options) throws IOException {
        Path classes = ClassFileFixtures.compileDirectory(sources, options);
        Map<String, byte[]> files = new HashMap<String, byte[]>();
        try (var stream = Files.walk(classes)) {
            for (Path file : stream.filter(f -> f.toString().endsWith(".class")).toList()) {
                files.put(classes.relativize(file).toString(), Files.readAllBytes(file));
            }
        }
        return files;
    }

    /** The sources of the class {@code pkg.V} for three releases; the declarations differ, as in a real multi-release jar. */
    static final String V_BASE = "package pkg;\n\npublic class V {\n    public int base() {\n        return 1;\n    }\n}\n";
    static final String V_11 = "package pkg;\n\npublic final class V {\n    public int versioned() {\n        return 11;\n    }\n}\n";
    static final String V_17 = "package pkg;\n\npublic final class V {\n    public int versioned() {\n        return 17;\n    }\n}\n";
    static final String ONLY_11 = "package pkg;\n\npublic class Only11 {\n}\n";

    /** A multi-release jar: {@code pkg/V} in the base and in the versions 11 and 17, {@code pkg.Only11} in the version 11 only. */
    static JarFixtures.Jar multiRelease() throws IOException {
        return JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .add(JarFixtures.file("pkg/V.class", compiled(Map.of("pkg/V.java", V_BASE), "--release", "8").get("pkg/V.class")))
                .add(JarFixtures.file("META-INF/versions/11/pkg/V.class",
                        compiled(Map.of("pkg/V.java", V_11), "--release", "11").get("pkg/V.class")))
                .add(JarFixtures.file("META-INF/versions/17/pkg/V.class",
                        compiled(Map.of("pkg/V.java", V_17), "--release", "17").get("pkg/V.class")))
                .add(JarFixtures.file("META-INF/versions/11/pkg/Only11.class",
                        compiled(Map.of("pkg/Only11.java", ONLY_11), "--release", "11").get("pkg/Only11.class")));
    }

    static ClassSpace load(Path jar) throws Exception {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(jar);
        }
    }

    @Test
    public void testAJarIsReadWithItsClassesItsResourcesAndItsDirectoryEntries() throws Exception {
        Path jar = everyKindOfEntry().writeTo(Files.createTempDirectory("classspace-jar"));

        ClassSpace space = load(jar);

        // the nodes in the order the jar names their classes; the path of a file is not its key
        Assert.assertEquals(ClassSpaceTest.names(space), List.of("pkg/Beta", "pkg/Alpha"));
        List<String> paths = new ArrayList<String>();
        for (StoredEntry entry : space.entries()) {
            paths.add(entry.originalPath());
        }
        Assert.assertEquals(paths, List.of("META-INF/", "META-INF/MANIFEST.MF", "pkg/", "other/Beta.class",
                "pkg/Alpha.class", "pkg/readme.txt"), "every entry of the jar, in its order");

        for (int i = 0; i < 6; i++) {
            StoredEntry entry = space.entries().get(i);
            Assert.assertEquals(entry.source(), Optional.of(jar), entry.originalPath());
            Assert.assertEquals(entry.sourceSequence(), 0);
            Assert.assertEquals(entry.ordinal(), i, entry.originalPath());
            Assert.assertEquals(entry.outputPath(), entry.originalPath(), entry.originalPath());
        }
        StoredEntry metaInf = space.entries().get(0);
        Assert.assertTrue(metaInf.isDirectory());
        Assert.assertFalse(metaInf.isClassFile());
        Assert.assertNull(metaInf.originalBytes(), "a directory entry holds no bytes");
        Assert.assertEquals(metaInf.method(), ZipEntry.DEFLATED, "the method the entry was stored with");
        Assert.assertEquals(space.entries().get(2).method(), ZipEntry.STORED);
        StoredEntry manifest = space.entries().get(1);
        Assert.assertEquals(manifest.originalBytes(), JarFixtures.manifest("Manifest-Version: 1.0"));
        Assert.assertEquals(manifest.lastModifiedTime(), FileTime.fromMillis(TIME));
        ClassFileEntry beta = (ClassFileEntry) space.entries().get(3);
        Assert.assertSame(space.node("pkg/Beta").base().orElseThrow(), beta, "the node is keyed by this_class");
        Assert.assertEquals(beta.originalPath(), "other/Beta.class", "the path is kept as it was");
        Assert.assertTrue(space.entry("pkg/Beta.class").isEmpty(), "the file is not under its canonical path");
        Assert.assertSame(space.entry("other/Beta.class").orElseThrow(), beta);
        ClassFileEntry alpha = (ClassFileEntry) space.entries().get(4);
        Assert.assertEquals(alpha.method(), ZipEntry.STORED);
        Assert.assertEquals(alpha.lastModifiedTime(), FileTime.fromMillis(TIME + 1000));
        Assert.assertEquals(alpha.comment(), "the class");
        Assert.assertEquals(alpha.originalBytes(), Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Alpha.class")));
        StoredEntry readme = space.entries().get(5);
        Assert.assertFalse(readme.isClassFile());
        Assert.assertEquals(readme.originalBytes(), "not a class file".getBytes(StandardCharsets.UTF_8));
        Assert.assertNull(readme.comment());
    }

    @Test
    public void testAMultiReleaseJarHasOneNodeWithOneFilePerVersion() throws Exception {
        Path jar = multiRelease().writeTo(Files.createTempDirectory("classspace-mr"));

        ClassSpace space = load(jar);

        Assert.assertEquals(ClassSpaceTest.names(space), List.of("pkg/V", "pkg/Only11"));
        ClassNode v = space.node("pkg/V");
        List<ClassFileEntry> files = v.files();
        Assert.assertEquals(files.size(), 3, "the base file and two versioned files");
        Assert.assertEquals(files.stream().map(ClassFileEntry::version).toList(), List.of(0, 11, 17),
                "the base file first, then the versioned files by ascending version");
        Assert.assertSame(v.base().orElseThrow(), files.get(0));
        Assert.assertEquals(v.version(files.get(1)), OptionalInt.of(11));
        Assert.assertEquals(v.version(files.get(2)), OptionalInt.of(17));

        Assert.assertEquals(files.get(0).originalPath(), "pkg/V.class");
        Assert.assertEquals(files.get(1).originalPath(), "META-INF/versions/11/pkg/V.class");
        Assert.assertEquals(files.get(2).originalPath(), "META-INF/versions/17/pkg/V.class");
        Assert.assertEquals(files.get(2).outputPath(), "META-INF/versions/17/pkg/V.class", "an unchanged file keeps its path");
        Assert.assertEquals(files.get(0).ordinal(), 1);
        Assert.assertEquals(files.get(1).ordinal(), 2);
        Assert.assertEquals(files.get(2).ordinal(), 3);

        // every file is the class file of its own release, and every file is the class pkg/V
        Assert.assertEquals(files.get(0).classFile().getMajorVersion(), (short) 52);
        Assert.assertEquals(files.get(1).classFile().getMajorVersion(), (short) 55);
        Assert.assertEquals(files.get(2).classFile().getMajorVersion(), (short) 61);
        for (ClassFileEntry file : files) {
            Assert.assertEquals(file.binaryName(), "pkg/V");
            Assert.assertFalse(file.isModule());
        }

        // the flags of the physical files differ: the class is final from the version 11 on
        Assert.assertEquals(v.accessFlags(files.get(0)), 0x0021, "public super in the base file");
        Assert.assertEquals(v.accessFlags(files.get(1)), 0x0031, "public final super in the version 11");
        Assert.assertEquals(v.accessFlags(files.get(2)), 0x0031);
        Assert.assertEquals(files.get(0).classFile().getAccessFlag(), (short) 0x0021);
        Assert.assertEquals(files.get(1).classFile().getAccessFlag(), (short) 0x0031);

        // a class that exists only as a versioned file
        ClassNode only11 = space.node("pkg/Only11");
        Assert.assertTrue(only11.base().isEmpty(), "no base file");
        Assert.assertEquals(only11.files().size(), 1);
        Assert.assertEquals(only11.files().get(0).version(), 11);
        Assert.assertEquals(only11.files().get(0).ordinal(), 4);

        Assert.assertEquals(space.entries().size(), 5, "the manifest and four class files");
    }

    @Test
    public void testAModuleDescriptorIsANodeNamedByItsModule() throws Exception {
        byte[] nine = ClassFileFixtures.compile("module-info", "module corpus.nine {\n    requires java.base;\n}\n",
                "--release", "9");
        byte[] ten = ClassFileFixtures.compile("module-info", "module corpus.ten {\n    requires java.base;\n}\n",
                "--release", "9");
        Path jar = JarFixtures.jar()
                .add(JarFixtures.file("module-info.class", nine))
                .add(JarFixtures.file("META-INF/versions/9/module-info.class", ten))
                .writeTo(Files.createTempDirectory("classspace-modules"));

        ClassSpace space = load(jar);

        Assert.assertEquals(ClassSpaceTest.names(space), List.of("corpus.nine", "corpus.ten"));
        Assert.assertNull(space.node("module-info"), "module-info is the this_class of every descriptor, not a key");

        ClassNode module = space.node("corpus.nine");
        Assert.assertTrue(module.isModule());
        ClassFileEntry descriptor = module.base().orElseThrow();
        Assert.assertTrue(descriptor.isModule());
        Assert.assertEquals(descriptor.binaryName(), "corpus.nine");
        Assert.assertEquals(descriptor.version(), 0);
        Assert.assertEquals(descriptor.outputPath(), "module-info.class", "a descriptor keeps its path");
        Assert.assertEquals(module.accessFlags(descriptor), 0x8000, "ACC_MODULE");
        Assert.assertEquals(thisClassName(descriptor.classFile()), "module-info", "the this_class of the descriptor");

        ClassNode versioned = space.node("corpus.ten");
        Assert.assertTrue(versioned.isModule());
        Assert.assertTrue(versioned.base().isEmpty(), "a descriptor that exists only as a versioned file");
        ClassFileEntry versionedDescriptor = versioned.files().get(0);
        Assert.assertEquals(versionedDescriptor.version(), 9);
        Assert.assertEquals(versionedDescriptor.outputPath(), "META-INF/versions/9/module-info.class",
                "a versioned descriptor keeps its path");
    }

    @Test
    public void testAddClassesTakesTheClassFilesOfAJarOnly() throws Exception {
        Path jar = everyKindOfEntry().writeTo(Files.createTempDirectory("classspace-classes-only"));

        ClassSpace space;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            space = new ClassSpace().addClasses(jar);
        }

        Assert.assertEquals(ClassSpaceTest.names(space), List.of("pkg/Beta", "pkg/Alpha"));
        Assert.assertEquals(space.entries().size(), 2, "no manifest, no resource, no directory entry");
        Assert.assertTrue(space.entry("META-INF/MANIFEST.MF").isEmpty());
        Assert.assertEquals(space.entries().get(0).originalPath(), "other/Beta.class");
        Assert.assertEquals(space.entries().get(0).ordinal(), 3, "the ordinal is the position in the source, the entries left out included");
        Assert.assertEquals(space.entries().get(1).originalPath(), "pkg/Alpha.class");
        Assert.assertEquals(space.entries().get(1).ordinal(), 4);
        Assert.assertEquals(space.versionStamp(), 1);
    }

    @Test
    public void testAClassFileInAnAmbiguousMultiReleasePathIsRefused() throws Exception {
        byte[] alpha = Files.readAllBytes(ClassSpaceTest.compiledClasses().resolve("pkg/Alpha.class"));
        Path directory = Files.createTempDirectory("classspace-ambiguous");
        // a version with leading zeros, a version below 9, no version at all, a version that is not a decimal number
        for (String path : List.of("META-INF/versions/09/pkg/Alpha.class", "META-INF/versions/8/pkg/Alpha.class",
                "META-INF/versions/x/pkg/Alpha.class", "META-INF/versions/9.0/pkg/Alpha.class",
                "META-INF/versions/pkg/Alpha.class", "META-INF/versions/Alpha.class")) {
            Path jar = JarFixtures.jar().add(JarFixtures.file(path, alpha)).writeTo(directory);
            ClassSpaceException refused = Assert.expectThrows(ClassSpaceException.class, () -> ClassSpace.load(jar));
            Assert.assertTrue(refused.getMessage().contains(path), "the message names the entry: " + refused.getMessage());
            Assert.assertTrue(refused.getMessage().contains(jar.toString()), "the message names the source: " + refused.getMessage());
        }

        // the same path in a directory source
        Path source = directory.resolve("dir");
        Files.createDirectories(source.resolve("META-INF/versions/09/pkg"));
        Files.write(source.resolve("META-INF/versions/09/pkg/Alpha.class"), alpha);
        Assert.expectThrows(ClassSpaceException.class, () -> ClassSpace.load(source));

        // a resource under such a path is a resource: nothing is interpreted, nothing is refused
        Path withResource = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/versions/09/readme.txt", "a resource".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("META-INF/versions/9/pkg/Alpha.class", alpha))
                .writeTo(directory);
        ClassSpace space = load(withResource);
        ClassNode versioned = space.node("pkg/Alpha");
        Assert.assertTrue(versioned.base().isEmpty(), "the class exists as a versioned file only");
        Assert.assertEquals(versioned.files().size(), 1);
        Assert.assertEquals(versioned.files().get(0).version(), 9, "9 is a strict version");
        StoredEntry resource = space.entry("META-INF/versions/09/readme.txt").orElseThrow();
        Assert.assertFalse(resource.isClassFile());
        Assert.assertEquals(resource.outputPath(), "META-INF/versions/09/readme.txt");
    }

    @Test
    public void testAVersionedEntryIsRecognizedWhateverTheManifestSays() throws Exception {
        // the same versioned entries as in multiRelease(), behind a manifest that does not say Multi-Release
        JarFixtures.Jar layout = multiRelease();
        JarFixtures.Jar plain = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")));
        for (String path : layout.paths()) {
            if (!path.equals("META-INF/MANIFEST.MF")) {
                plain.add(JarFixtures.file(path, entriesOf(layout).get(path)));
            }
        }
        Path withAttribute = layout.writeTo(Files.createTempDirectory("classspace-mr-attribute"));
        Path withoutAttribute = plain.writeTo(Files.createTempDirectory("classspace-mr-plain"));

        ClassNode declared = load(withAttribute).node("pkg/V");
        ClassNode undeclared = load(withoutAttribute).node("pkg/V");
        // the layout is analyzed as it is: whether the runtime would select the versioned files is another question
        Assert.assertEquals(undeclared.files().size(), declared.files().size(), "the manifest does not change the nodes");
        Assert.assertEquals(undeclared.files().stream().map(ClassFileEntry::version).toList(), List.of(0, 11, 17));
    }

    @Test
    public void testTheEntriesOfSeveralSourcesKeepTheirGlobalOrder() throws Exception {
        Path classes = ClassSpaceTest.compiledClasses();
        Path first = JarFixtures.jar()
                .add(JarFixtures.file("a.txt", "first".getBytes(StandardCharsets.UTF_8)))
                .add(JarFixtures.file("pkg/Alpha.class", Files.readAllBytes(classes.resolve("pkg/Alpha.class"))))
                .writeTo(Files.createTempDirectory("classspace-order"));
        Path second = JarFixtures.jar()
                .add(JarFixtures.file("other/Beta.class", Files.readAllBytes(classes.resolve("pkg/Beta.class"))))
                .add(JarFixtures.file("b.txt", "second".getBytes(StandardCharsets.UTF_8)))
                .writeTo(Files.createTempDirectory("classspace-order"));
        byte[] gammaBytes = Files.readAllBytes(ClassFileFixtures.compileDirectory(
                Map.of("pkg/Gamma.java", "package pkg;\n\npublic class Gamma {\n}\n"), "--release", "8")
                .resolve("pkg/Gamma.class"));
        ClassFile gamma = ClassFileFixtures.load(gammaBytes);

        ClassSpace space;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            space = ClassSpace.load(first).add(second).addClass("pkg/Gamma", gamma);
        }

        // the sources in the order they were added, the entries of a source in the order of the source
        List<String> order = new ArrayList<String>();
        for (StoredEntry entry : space.entries()) {
            order.add(entry.sourceSequence() + ":" + entry.ordinal() + " " + entry.originalPath());
        }
        Assert.assertEquals(order, List.of("0:0 a.txt", "0:1 pkg/Alpha.class", "1:0 other/Beta.class", "1:1 b.txt", "2:0 null"));
        StoredEntry added = space.entries().get(4);
        Assert.assertEquals(added.sourceSequence(), 2, "a class added by hand is a source of its own");
        Assert.assertEquals(added.ordinal(), 0);
        Assert.assertEquals(added.outputPath(), "pkg/Gamma.class");
        Assert.assertEquals(added.source(), Optional.empty());
        Assert.assertEquals(space.entries().get(2).source(), Optional.of(second));
        Assert.assertEquals(space.versionStamp(), 3);
    }

    /** The content of every entry of a jar under construction, by path. */
    private static Map<String, byte[]> entriesOf(JarFixtures.Jar jar) throws IOException {
        Map<String, byte[]> entries = new HashMap<String, byte[]>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar.bytes()))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        }
        return entries;
    }

    /** The name behind {@code this_class} of a class file. */
    static String thisClassName(ClassFile file) {
        ConstantPoolItem item = file.getConstantPoolList().get((file.getThisClassIndex() & 0xFFFF) - 1);
        int nameIndex = ((ClassInfo) item).getNameIndex() & 0xFFFF;
        return ((Utf8Info) file.getConstantPoolList().get(nameIndex - 1)).getBytesStr();
    }
}
