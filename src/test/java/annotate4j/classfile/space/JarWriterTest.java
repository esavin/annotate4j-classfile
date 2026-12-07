package annotate4j.classfile.space;

import annotate4j.classfile.JarComparison;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The jar writer of plan task 1.2 on the jars a test builds: the entries of a space are
 * written back under their paths, in their order, with their content, their time and their
 * comments; what a changed model and a jar with signatures do is
 * {@link JarWriterChangeTest}.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class JarWriterTest {

    @Test
    public void testASpaceIsWrittenBackEntryByEntry() throws Exception {
        Path jar = ClassSpaceJarTest.everyKindOfEntry().writeTo(Files.createTempDirectory("jarwriter-in"));
        ClassSpace space = ClassSpaceJarTest.load(jar);
        Path out = Files.createTempDirectory("jarwriter-out").resolve("out.jar");

        JarWriteReport report = space.write(out);

        Assert.assertTrue(Files.isRegularFile(out), "the jar is written");
        Assert.assertEquals(report.problems(), List.of(), "nothing to report for a space that was only read");
        Assert.assertEquals(JarComparison.differences(jar, out), List.of(), "the jars are equal at the promised level");
        Assert.assertEquals(JarComparison.names(out), List.of("META-INF/", "META-INF/MANIFEST.MF", "pkg/",
                "other/Beta.class", "pkg/Alpha.class", "pkg/readme.txt"), "every entry under its path, in its order");
        try (var zip = new java.util.zip.ZipFile(out.toFile())) {
            java.util.zip.ZipEntry alpha = zip.getEntry("pkg/Alpha.class");
            Assert.assertEquals(alpha.getMethod(), java.util.zip.ZipEntry.STORED, "the method of the entry is kept");
            Assert.assertEquals(alpha.getComment(), "the class");
            Assert.assertEquals(zip.getEntry("META-INF/").getMethod(), java.util.zip.ZipEntry.DEFLATED,
                    "a directory entry deflated stays a directory entry deflated");
        }

        // and the writer can be used directly
        Path again = out.getParent().resolve("again.jar");
        new JarWriter(space).write(again);
        Assert.assertEquals(JarComparison.differences(out, again), List.of());
    }

    @Test
    public void testADirectoryIsWrittenAsAJarWithItsEntriesByTheirPaths() throws Exception {
        Path source = ClassSpaceTest.directorySource();
        ClassSpace space;
        try (annotate4j.classfile.tests.corpus.LoaderWarnings ignored = annotate4j.classfile.tests.corpus.LoaderWarnings.silence()) {
            space = ClassSpace.load(source);
        }
        Path out = Files.createTempDirectory("jarwriter-directory").resolve("out.jar");

        space.write(out);

        Assert.assertEquals(JarComparison.names(out), List.of("META-INF/MANIFEST.MF", "pkg/Alpha.class", "pkg/Beta.class", "pkg/readme.txt"),
                "the files of the directory by their relative paths, no directory entry");
        try (var zip = new java.util.zip.ZipFile(out.toFile())) {
            try (var in = zip.getInputStream(zip.getEntry("pkg/readme.txt"))) {
                Assert.assertEquals(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), "not a class file");
            }
        }
    }
}
