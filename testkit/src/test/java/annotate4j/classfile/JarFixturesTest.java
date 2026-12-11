package annotate4j.classfile;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.tests.corpus.Corpus;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import annotate4j.core.bin.loader.InputStreamLoader;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The jar fixtures of plan task 1.3: a jar built from a description keeps what the
 * description says — the order of the entries, directory entries stored and deflated, the
 * compression method, the time, the comment, the extra field, the raw manifest, the archive
 * comment — and the helpers build what they say: a manifest from short lines, the extra
 * fields, a zip with one name twice. A versioned entry of a multi-release layout comes from
 * sources compiled for that release, never from a copy of a file with its version replaced.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class JarFixturesTest {

    private static Path directory(String name) throws IOException {
        return Files.createTempDirectory(name);
    }

    /** The entries of a zip in the order of its central directory. */
    private static List<ZipEntry> entries(ZipFile zip) {
        List<ZipEntry> entries = new ArrayList<ZipEntry>();
        for (ZipEntry entry : Collections.list(zip.entries())) {
            entries.add(entry);
        }
        return entries;
    }

    private static List<String> names(List<ZipEntry> entries) {
        List<String> names = new ArrayList<String>();
        for (ZipEntry entry : entries) {
            names.add(entry.getName());
        }
        return names;
    }

    private static byte[] content(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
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

    @Test
    public void testAJarKeepsWhatItsDescriptionSays() throws IOException {
        FileTime later = FileTime.fromMillis(JarFixtures.DEFAULT_TIME.toMillis() + 60_000);
        byte[] manifest = JarFixtures.manifest("X-Test: yes");
        JarFixtures.Jar jar = JarFixtures.jar()
                .add(JarFixtures.directory("META-INF/"))
                .add(JarFixtures.directory("com/").deflated())
                .add(JarFixtures.file("META-INF/MANIFEST.MF", manifest).extra(JarFixtures.unixExtra(1000, 1000)))
                .add(JarFixtures.file("a.txt", "first".getBytes(StandardCharsets.UTF_8)).stored().time(later).comment("the first"))
                .add(JarFixtures.file("b.bin", new byte[3000]).deflated().extra(JarFixtures.customExtra(0x1349, new byte[]{9})))
                .add(JarFixtures.file("c.txt", "third".getBytes(StandardCharsets.UTF_8)))
                .archiveComment("the archive comment");
        List<String> paths = List.of("META-INF/", "com/", "META-INF/MANIFEST.MF", "a.txt", "b.bin", "c.txt");
        Assert.assertEquals(jar.paths(), paths, "the entries in the order they were added");

        Path file = jar.write(directory("jarfixtures").resolve("built.jar"));

        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<ZipEntry> entries = entries(zip);
            Assert.assertEquals(names(entries), paths);
            Assert.assertEquals(zip.getComment(), "the archive comment");
            ZipEntry metaInf = entries.get(0);
            Assert.assertTrue(metaInf.isDirectory());
            Assert.assertEquals(metaInf.getMethod(), ZipEntry.STORED, "a directory entry is stored by default");
            ZipEntry com = entries.get(1);
            Assert.assertTrue(com.isDirectory());
            Assert.assertEquals(com.getMethod(), ZipEntry.DEFLATED);
            ZipEntry manifestEntry = entries.get(2);
            Assert.assertEquals(content(zip, manifestEntry), manifest, "the manifest as its raw bytes");
            Assert.assertTrue(hasExtraField(manifestEntry, 0x7875), "the Info-Zip Unix field");
            Assert.assertEquals(manifestEntry.getLastModifiedTime(), JarFixtures.DEFAULT_TIME, "the default time");
            ZipEntry a = entries.get(3);
            Assert.assertEquals(a.getMethod(), ZipEntry.STORED);
            Assert.assertEquals(a.getSize(), 5);
            Assert.assertEquals(a.getLastModifiedTime(), later);
            Assert.assertEquals(a.getComment(), "the first");
            ZipEntry b = entries.get(4);
            Assert.assertEquals(b.getMethod(), ZipEntry.DEFLATED);
            Assert.assertTrue(b.getCompressedSize() < b.getSize(), "deflated: smaller than its content");
            Assert.assertTrue(hasExtraField(b, 0x1349), "the custom field");
            Assert.assertFalse(hasExtraField(b, 0x7875));
            ZipEntry c = entries.get(5);
            Assert.assertEquals(c.getLastModifiedTime(), JarFixtures.DEFAULT_TIME, "the time of an entry that says none");
            Assert.assertNull(c.getComment());
        }
    }

    @Test
    public void testTheHelpersBuildWhatTheySay() throws IOException {
        Assert.assertEquals(JarFixtures.manifest("A: b"), "Manifest-Version: 1.0\r\nA: b\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        Assert.assertEquals(JarFixtures.manifest(), "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
        Assert.assertThrows(IllegalArgumentException.class, () -> JarFixtures.manifest("no colon here"));
        Assert.assertThrows(IllegalArgumentException.class, () -> JarFixtures.manifest("Long: " + "x".repeat(80)));
        Assert.assertThrows(IllegalArgumentException.class, () -> JarFixtures.manifest("Multi-Release:true"));
        Assert.assertEquals(JarFixtures.unixExtra(1000, 1000),
                new byte[]{0x75, 0x78, 9, 0, 1, (byte) 0xE8, 3, 0, 0, (byte) 0xE8, 3, 0, 0});
        Assert.assertEquals(JarFixtures.customExtra(0x1349, new byte[]{9}), new byte[]{0x49, 0x13, 1, 0, 9});
        Assert.assertThrows(IllegalArgumentException.class, () -> JarFixtures.customExtra(0x0001, new byte[0]));     // the id of ZIP64
        Assert.assertThrows(IllegalArgumentException.class, () -> JarFixtures.customExtra(0x5455, new byte[0]));     // the id of the timestamps the JDK writes

        // a zip with one name twice: what ZipOutputStream refuses to write, and a zip file is all the same.
        // The two entries cannot be told apart by their name: a reader reaches the content of the last one only.
        Path twice = Files.write(directory("jarfixtures").resolve("twice.jar"),
                JarFixtures.zipWithOneNameTwice("dup.txt", "one".getBytes(StandardCharsets.UTF_8), "two".getBytes(StandardCharsets.UTF_8)));
        try (ZipFile zip = new ZipFile(twice.toFile())) {
            List<ZipEntry> entries = entries(zip);
            Assert.assertEquals(names(entries), List.of("dup.txt", "dup.txt"));
            Assert.assertEquals(content(zip, entries.get(1)), "two".getBytes(StandardCharsets.UTF_8));
            Assert.assertEquals(content(zip, entries.get(0)), "two".getBytes(StandardCharsets.UTF_8),
                    "the first entry of the name cannot be reached: a reader finds the last one");
        }
    }

    @Test
    public void testAVersionedEntryComesFromSourcesCompiledForItsRelease() throws Exception {
        Path base = ClassFileFixtures.compileDirectory(Map.of("pkg/V.java",
                "package pkg;\n\npublic class V {\n    public int base() {\n        return 1;\n    }\n}\n"), "--release", "8");
        Path versioned = ClassFileFixtures.compileDirectory(Map.of("pkg/V.java",
                "package pkg;\n\npublic final class V {\n    public int versioned() {\n        return 11;\n    }\n}\n"), "--release", "11");

        JarFixtures.Jar jar = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .addAll(JarFixtures.classFiles(base))
                .addAll(JarFixtures.versionedClassFiles(versioned, 11));

        Assert.assertEquals(jar.paths(), List.of("META-INF/MANIFEST.MF", "pkg/V.class", "META-INF/versions/11/pkg/V.class"),
                "the files of the directory under the directory of their version");
        byte[] baseBytes;
        byte[] versionedBytes;
        ClassFile baseFile;
        ClassFile versionedFile;
        try (ZipFile zip = new ZipFile(jar.write(directory("jarfixtures").resolve("multi-release.jar")).toFile());
             LoaderWarnings ignored = LoaderWarnings.silence()) {
            baseBytes = content(zip, zip.getEntry("pkg/V.class"));
            versionedBytes = content(zip, zip.getEntry("META-INF/versions/11/pkg/V.class"));
            baseFile = ClassFileFixtures.load(baseBytes);
            versionedFile = ClassFileFixtures.load(versionedBytes);
        }
        // the file of the version 11 is the class file of the sources compiled with --release 11: its own declaration, not another version number on the base file
        Assert.assertEquals(baseFile.getMajorVersion(), (short) 52);
        Assert.assertEquals(versionedFile.getMajorVersion(), (short) 55);
        Assert.assertEquals(baseFile.getAccessFlag(), (short) 0x0021);
        Assert.assertEquals(versionedFile.getAccessFlag(), (short) 0x0031);
        Assert.assertTrue(methods(baseFile).contains("base") && !methods(baseFile).contains("versioned"));
        Assert.assertTrue(methods(versionedFile).contains("versioned") && !methods(versionedFile).contains("base"));
        Assert.assertFalse(java.util.Arrays.equals(baseBytes, versionedBytes));
    }

    @Test
    public void testFixturesAreReadFromAJarOnTheClassPath() throws Exception {
        byte[] top = ClassFileFixtures.compile("T", "public class T {\n    public int answer() {\n        return 42;\n    }\n}\n",
                "--release", "8");
        byte[] nested = ClassFileFixtures.compile("U", "public class U {\n}\n", "--release", "8");
        Path fixtureJar = JarFixtures.jar()
                .add(JarFixtures.directory("classfile/"))
                .add(JarFixtures.directory("classfile/synthetic/"))
                .add(JarFixtures.file("classfile/synthetic/T.class", top))
                .add(JarFixtures.file("classfile/synthetic/nested/U.class", nested))
                .add(JarFixtures.file("classfile/synthetic/src/T.java", "public class T {}\n".getBytes(StandardCharsets.UTF_8)))
                .write(directory("jarfixtures").resolve("fixtures.jar"));

        // A parent-first loader would answer getResource("classfile") from target/classes;
        // with no parent, only the temporary jar answers it, and Corpus is loaded afresh.
        List<URL> urls = List.of(
                fixtureJar.toUri().toURL(),
                codeSource(Corpus.class),
                codeSource(ClassFileDescriptor.class),
                codeSource(InputStreamLoader.class));
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), null) {
            @Override
            public URL getResource(String name) {
                if ("classfile".equals(name) || "classfile/".equals(name)) {
                    URL own = findResource(name);
                    if (own != null) {
                        return own;
                    }
                }
                return super.getResource(name);
            }
        }) {
            Class<?> corpus = Class.forName("annotate4j.classfile.tests.corpus.Corpus", true, loader);
            URL root = corpus.getClassLoader().getResource("classfile");
            Assert.assertNotNull(root, "the temporary jar holds the classfile directory");
            Assert.assertEquals(root.getProtocol(), "jar");

            Class<?> sourceType = Class.forName("annotate4j.classfile.tests.corpus.Corpus$Source", true, loader);
            Method nameOf = sourceType.getMethod("name");
            Method filesOf = sourceType.getMethod("files");
            Object synthetic = null;
            for (Object source : (List<?>) corpus.getMethod("sources").invoke(null)) {
                if ("fixtures synthetic".equals(nameOf.invoke(source))) {
                    synthetic = source;
                }
            }
            Assert.assertNotNull(synthetic, "the jar branch groups classfile/synthetic into a fixture source");

            Class<?> fileType = Class.forName("annotate4j.classfile.tests.corpus.Corpus$CorpusFile", true, loader);
            Method pathOf = fileType.getMethod("path");
            Method bytesOf = fileType.getMethod("bytes");
            Method versionOf = fileType.getMethod("version");
            List<?> files = (List<?>) filesOf.invoke(synthetic);
            Assert.assertEquals(files.size(), 2, "only .class entries become corpus files, sorted by entry name");
            Assert.assertEquals(pathOf.invoke(files.get(0)), "T.class");
            Assert.assertEquals(bytesOf.invoke(files.get(0)), top);
            Assert.assertEquals(versionOf.invoke(files.get(0)), "52.0");
            Assert.assertEquals(pathOf.invoke(files.get(1)), "nested/U.class");
            Assert.assertEquals(bytesOf.invoke(files.get(1)), nested);
        }
    }

    private static URL codeSource(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    private static List<String> methods(ClassFile file) {
        List<String> methods = new ArrayList<String>();
        for (annotate4j.classfile.structure.Method method : file.getMethodList()) {
            int index = (method.getNameIndex() & 0xFFFF) - 1;
            methods.add(((annotate4j.classfile.structure.constantpool.Utf8Info) file.getConstantPoolList().get(index)).getBytesStr());
        }
        return methods;
    }
}
