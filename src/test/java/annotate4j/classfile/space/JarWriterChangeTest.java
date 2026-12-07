package annotate4j.classfile.space;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarComparison;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The jar writer of plan task 1.2 on what it promises and on a changed space: a synthetic
 * jar — a class under a path that is not its own, directory entries stored and deflated,
 * entries stored and deflated, an extra field, an archive comment — is written back equal
 * at the promised level and no further; a class file whose content changed keeps the path
 * it was stored under, the file of a multi-release version included; written and loaded
 * again, a space keeps the identity of its nodes; versioned entries in an output whose
 * manifest does not say {@code Multi-Release} are reported.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class JarWriterChangeTest {

    /** The Info-Zip Unix field, the extra field a jar made on Unix carries. */
    private static final int UNIX_EXTRA_ID = 0x7875;

    private static Path directory(String name) throws IOException {
        return Files.createTempDirectory(name);
    }

    private static ClassSpace load(Path source) throws Exception {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(source);
        }
    }

    @Test
    public void testTheJarIsWrittenBackAtThePromisedLevelAndNoFurther() throws Exception {
        Path classes = ClassSpaceTest.compiledClasses();
        FileTime odd = FileTime.fromMillis(JarFixtures.DEFAULT_TIME.toMillis() + 789);     // not a whole second
        Path source = JarFixtures.jar()
                .add(JarFixtures.directory("META-INF/"))
                .add(JarFixtures.directory("com/").deflated())
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0"))
                        .extra(JarFixtures.unixExtra(1000, 1000)))
                .add(JarFixtures.file("other/Beta.class", Files.readAllBytes(classes.resolve("pkg/Beta.class")))
                        .stored().comment("kept").extra(JarFixtures.customExtra(0x1349, new byte[]{1, 2})))
                .add(JarFixtures.file("pkg/Alpha.class", Files.readAllBytes(classes.resolve("pkg/Alpha.class"))).deflated())
                .add(JarFixtures.file("pkg/readme.txt", "not a class file".getBytes(StandardCharsets.UTF_8)).comment("the readme").time(odd))
                .archiveComment("an archive comment")
                .write(directory("jarwriter-boundary").resolve("source.jar"));
        Path out = source.getParent().resolve("out.jar");

        JarWriteReport report = load(source).write(out);

        // promised: the names and their order, the content, the time to the second, the comments, the directories
        Assert.assertEquals(report.problems(), List.of());
        Assert.assertEquals(JarComparison.names(out), JarComparison.names(source));
        Assert.assertEquals(JarComparison.differences(source, out), List.of());
        try (ZipFile before = new ZipFile(source.toFile()); ZipFile after = new ZipFile(out.toFile())) {
            Assert.assertTrue(after.getEntry("META-INF/").isDirectory());
            Assert.assertTrue(after.getEntry("com/").isDirectory());
            Assert.assertEquals(after.getEntry("other/Beta.class").getComment(), "kept");
            Assert.assertEquals(after.getEntry("pkg/readme.txt").getComment(), "the readme");
            Assert.assertEquals(after.getEntry("pkg/readme.txt").getLastModifiedTime().toInstant().getEpochSecond(),
                    odd.toInstant().getEpochSecond(), "the time to the second");

            // not promised, and not carried over: the extra fields and the archive comment
            Assert.assertEquals(before.getComment(), "an archive comment");
            Assert.assertNull(after.getComment(), "the archive comment is not part of the promise");
            Assert.assertTrue(hasExtraField(before.getEntry("META-INF/MANIFEST.MF"), UNIX_EXTRA_ID));
            Assert.assertFalse(hasExtraField(after.getEntry("META-INF/MANIFEST.MF"), UNIX_EXTRA_ID), "the extra fields are not part of the promise");
        }
    }

    @Test
    public void testAContentOnlyChangeKeepsThePathOfTheEntry() throws Exception {
        Path source = ClassSpaceJarTest.multiRelease().writeTo(directory("jarwriter-content"));
        ClassSpace space = load(source);
        ClassNode v = space.node("pkg/V");
        ClassFileEntry base = v.base().orElseThrow();
        ClassFileEntry versioned = v.files().get(1);                     // META-INF/versions/11/pkg/V.class
        ClassFileEntry only11 = space.node("pkg/Only11").files().get(0); // not changed
        byte[] originalBase = base.originalBytes();
        byte[] originalVersioned = versioned.originalBytes();

        // change the content of two class files through their models — a new name of the source file — and announce it
        changeSourceFileName(base, "VChanged.java");
        changeSourceFileName(versioned, "VChanged.java");
        space.markChanged(base);
        space.markChanged(versioned);
        Path out = source.getParent().resolve("out.jar");

        space.write(out);

        Assert.assertEquals(JarComparison.names(out), JarComparison.names(source), "no path moves: no name changed");
        Assert.assertEquals(names(space, out), List.of("pkg/V", "pkg/Only11"));
        byte[] writtenBase = content(out, "pkg/V.class");
        byte[] writtenVersioned = content(out, "META-INF/versions/11/pkg/V.class");
        Assert.assertFalse(java.util.Arrays.equals(writtenBase, originalBase), "the changed base file is written from its model");
        Assert.assertFalse(java.util.Arrays.equals(writtenVersioned, originalVersioned));
        Assert.assertEquals(writtenBase, dump(base.classFile()));
        Assert.assertEquals(writtenVersioned, dump(versioned.classFile()));
        Assert.assertEquals(content(out, "META-INF/versions/11/pkg/Only11.class"), only11.originalBytes(),
                "an entry that was not changed is written from its original bytes");
        Assert.assertEquals(content(out, "META-INF/MANIFEST.MF"), JarFixtures.manifest("Multi-Release: true"));

        // the written file is the class file of the changed model
        ClassFile written = ClassFileFixtures.load(writtenBase);
        Assert.assertEquals(sourceFileOf(written), "VChanged.java");

        // a changed class under a path that is not its own keeps that path too
        Path odd = ClassSpaceJarTest.everyKindOfEntry().writeTo(directory("jarwriter-content"));
        ClassSpace spaceUnderOddPath = load(odd);
        ClassFileEntry beta = spaceUnderOddPath.node("pkg/Beta").base().orElseThrow();
        Assert.assertEquals(beta.originalPath(), "other/Beta.class");
        changeSourceFileName(beta, "BetaChanged.java");
        spaceUnderOddPath.markChanged(beta);
        Path oddOut = odd.getParent().resolve("out.jar");
        spaceUnderOddPath.write(oddOut);
        Assert.assertEquals(JarComparison.names(oddOut), JarComparison.names(odd), "the path of the changed class does not move");
        Assert.assertEquals(content(oddOut, "other/Beta.class"), dump(beta.classFile()));
        Assert.assertTrue(java.util.Arrays.equals(content(oddOut, "pkg/Alpha.class"),
                spaceUnderOddPath.node("pkg/Alpha").base().orElseThrow().originalBytes()));
    }

    @Test
    public void testWriteAndLoadAgainKeepsTheIdentityOfTheNodes() throws Exception {
        Path source = ClassSpaceJarTest.everyKindOfEntry().writeTo(directory("jarwriter-identity"));
        byte[] gammaBytes = Files.readAllBytes(ClassFileFixtures.compileDirectory(
                Map.of("pkg/Gamma.java", "package pkg;\n\npublic class Gamma {\n}\n"), "--release", "8").resolve("pkg/Gamma.class"));
        ClassSpace space;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            space = ClassSpace.load(source).addClass("pkg/Gamma", ClassFileFixtures.load(gammaBytes));
        }
        Path out = source.getParent().resolve("out.jar");

        space.write(out);

        ClassSpace again = load(out);
        Assert.assertEquals(new ArrayList<>(names(again)), new ArrayList<>(names(space)));
        for (ClassNode node : space.classes()) {
            ClassNode reloaded = again.node(node.name());
            Assert.assertNotNull(reloaded, "the node " + node.name() + " is found again");
            Assert.assertEquals(reloaded.isModule(), node.isModule());
            Assert.assertEquals(versions(reloaded), versions(node), "the files of " + node.name() + " by version");
            for (int i = 0; i < node.files().size(); i++) {
                Assert.assertEquals(reloaded.files().get(i).outputPath(), node.files().get(i).outputPath());
            }
        }
        // the class under a path that is not its own is still there under that path; the class added by hand is under its canonical path
        Assert.assertEquals(again.node("pkg/Beta").base().orElseThrow().originalPath(), "other/Beta.class");
        Assert.assertEquals(again.node("pkg/Alpha").base().orElseThrow().originalPath(), "pkg/Alpha.class");
        ClassFileEntry gamma = again.node("pkg/Gamma").base().orElseThrow();
        Assert.assertEquals(gamma.originalPath(), "pkg/Gamma.class", "a class added by hand is written under its canonical path, at the end");
        Assert.assertEquals(gamma.originalBytes(), gammaBytes);
        Assert.assertEquals(JarComparison.names(out).get(JarComparison.names(out).size() - 1), "pkg/Gamma.class");
        Assert.assertEquals(again.entry("META-INF/").orElseThrow().isDirectory(), true);
        Assert.assertEquals(again.entry("pkg/readme.txt").orElseThrow().originalBytes(), "not a class file".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void testAModuleDescriptorKeepsItsPath() throws Exception {
        byte[] nine = ClassFileFixtures.compile("module-info", "module corpus.nine {\n    requires java.base;\n}\n", "--release", "9");
        byte[] ten = ClassFileFixtures.compile("module-info", "module corpus.ten {\n    requires java.base;\n}\n", "--release", "9");
        Path source = JarFixtures.jar()
                .add(JarFixtures.file("module-info.class", nine))
                .add(JarFixtures.file("META-INF/versions/9/module-info.class", ten))
                .writeTo(directory("jarwriter-module"));
        ClassSpace space = load(source);
        ClassFileEntry descriptor = space.node("corpus.nine").base().orElseThrow();
        changeSourceFileName(descriptor, "module-info.java");     // some change, to have a changed descriptor
        space.markChanged(descriptor);
        Path out = source.getParent().resolve("out.jar");

        space.write(out);

        Assert.assertEquals(JarComparison.names(out), List.of("module-info.class", "META-INF/versions/9/module-info.class"),
                "a descriptor is written under the path it was stored under, changed or not");
        Assert.assertEquals(content(out, "module-info.class"), dump(descriptor.classFile()));
        Assert.assertEquals(names(load(out)), List.of("corpus.nine", "corpus.ten"));
    }

    @Test
    public void testVersionedEntriesWithoutAMultiReleaseManifestAreReported() throws Exception {
        Path declared = ClassSpaceJarTest.multiRelease().writeTo(directory("jarwriter-mr"));

        // the manifest says Multi-Release: nothing to report
        JarWriteReport said = load(declared).write(declared.getParent().resolve("said.jar"));
        Assert.assertEquals(said.problems(), List.of());

        // the same versioned entries behind a manifest that does not say it
        JarFixtures.Jar plain = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Manifest-Version: 1.0")));
        for (Map.Entry<String, byte[]> entry : entriesOf(declared).entrySet()) {
            if (!entry.getKey().equals("META-INF/MANIFEST.MF")) {
                plain.add(JarFixtures.file(entry.getKey(), entry.getValue()));
            }
        }
        Path undeclared = plain.writeTo(directory("jarwriter-mr"));
        JarWriteReport unsaid = load(undeclared).write(undeclared.getParent().resolve("unsaid.jar"));
        Assert.assertEquals(unsaid.problems().size(), 1, unsaid.problems().toString());
        Assert.assertEquals(unsaid.problems().get(0).code(), "W-MR-MANIFEST");
        Assert.assertEquals(unsaid.problems().get(0).location(), "META-INF/MANIFEST.MF");
        Assert.assertTrue(unsaid.problems().get(0).message().contains("Multi-Release"), unsaid.problems().get(0).message());

        // the classes of a multi-release jar added without their manifest: no manifest to say it
        ClassSpace without;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            without = new ClassSpace().addClasses(declared);
        }
        JarWriteReport noManifest = without.write(declared.getParent().resolve("no-manifest.jar"));
        Assert.assertEquals(noManifest.problems().size(), 1, noManifest.problems().toString());
        Assert.assertEquals(noManifest.problems().get(0).code(), "W-MR-MANIFEST");

        // no versioned entry, nothing to say
        Path single = ClassSpaceJarTest.everyKindOfEntry().writeTo(directory("jarwriter-mr"));
        Assert.assertEquals(load(single).write(single.getParent().resolve("single.jar")).problems(), List.of());
    }

    // ---- helpers

    /** The names of the entries of a jar written from the space, as far as they are class files: the nodes they belong to. */
    private static List<String> names(ClassSpace space, Path jar) throws Exception {
        return names(load(jar));
    }

    private static List<String> names(ClassSpace space) {
        return ClassSpaceTest.names(space);
    }

    private static List<Integer> versions(ClassNode node) {
        List<Integer> versions = new ArrayList<Integer>();
        for (ClassFileEntry file : node.files()) {
            versions.add(file.version());
        }
        return versions;
    }

    /** The content of an entry of a jar. */
    static byte[] content(Path jar, String path) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(path);
            Assert.assertNotNull(entry, path + " is in " + jar);
            try (var in = zip.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    /** The dump of a model with the dumper of the project. */
    static byte[] dump(ClassFile file) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new EntrySizeDumpBuilder(out).dump(file);
        return out.toByteArray();
    }

    /** Every entry of a jar by path. */
    private static Map<String, byte[]> entriesOf(Path jar) throws IOException {
        Map<String, byte[]> entries = new java.util.HashMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                if (!entry.isDirectory()) {
                    try (var in = zip.getInputStream(entry)) {
                        entries.put(entry.getName(), in.readAllBytes());
                    }
                }
            }
        }
        return entries;
    }

    private static boolean hasExtraField(ZipEntry entry, int id) {
        byte[] extra = entry.getExtra();
        for (int i = 0; extra != null && i + 4 <= extra.length; ) {
            int header = (extra[i] & 0xFF) | (extra[i + 1] & 0xFF) << 8;
            int size = (extra[i + 2] & 0xFF) | (extra[i + 3] & 0xFF) << 8;
            if (header == id) {
                return true;
            }
            i += 4 + size;
        }
        return false;
    }

    /**
     * Changes the content of a class file through its model the way the renaming mechanism
     * will: a new {@code CONSTANT_Utf8_info} at the end of the pool and an index that
     * points to it — the name of the source file of the class.
     */
    static void changeSourceFileName(ClassFileEntry entry, String newName) {
        ClassFile file = entry.classFile();
        List<ConstantPoolItem> pool = file.getConstantPoolList();
        byte[] bytes = newName.getBytes(StandardCharsets.UTF_8);
        Utf8Info utf8 = new Utf8Info();
        utf8.setTag((byte) 1);
        utf8.setLength((short) bytes.length);
        utf8.setBytes(bytes);
        utf8.setConstantPoolList(pool);
        pool.add(utf8);
        file.setConstantPoolCount((short) (pool.size() + 1));
        int index = pool.size();
        for (Attribute attribute : file.getAttributeList()) {
            if (attribute instanceof SourceFileAttribute sourceFile) {
                sourceFile.setSourceFileIndex((short) index);
                return;
            }
        }
        throw new AssertionError("no SourceFile attribute in " + entry.location());
    }

    private static String sourceFileOf(ClassFile file) {
        for (Attribute attribute : file.getAttributeList()) {
            if (attribute instanceof SourceFileAttribute sourceFile) {
                return ((Utf8Info) file.getConstantPoolList().get((sourceFile.getSourceFileIndex() & 0xFFFF) - 1)).getBytesStr();
            }
        }
        throw new AssertionError("no SourceFile attribute");
    }
}
