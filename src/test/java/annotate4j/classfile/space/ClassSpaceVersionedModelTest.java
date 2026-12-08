package annotate4j.classfile.space;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * A model of a multi-release version added to a class space by hand (plan task 5.4):
 * {@code addClass(binaryName, version, file)} makes a model the file of that version of
 * the node of its class — the base file for the version 0, the file of version {@code N}
 * under {@code META-INF/versions/N/} for a version of 9 or above — the way a jar gives
 * one file per version. The renaming mechanism rehearses a plan on a space built this
 * way from copies of the files it changes.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ClassSpaceVersionedModelTest {

    private static ClassFile alpha(int release) throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of("pkg/Alpha.java",
                "package pkg;\n\npublic class Alpha {\n    public int value() {\n        return " + release + ";\n    }\n}\n"),
                "--release", Integer.toString(release));
        return ClassFileFixtures.load(Files.readAllBytes(classes.resolve("pkg/Alpha.class")));
    }

    @Test
    public void testAModelAddedForAVersionIsTheFileOfThatVersion() throws Exception {
        ClassSpace space = new ClassSpace();
        ClassFile base = alpha(8);
        ClassFile eleven = alpha(11);
        space.addClass("pkg/Alpha", base).addClass("pkg/Alpha", 11, eleven);

        ClassNode node = space.node("pkg/Alpha");
        Assert.assertNotNull(node);
        Assert.assertEquals(node.files().size(), 2, "the base file and the file of version 11");
        Assert.assertSame(node.base().orElseThrow().classFile(), base, "the very object given");
        Assert.assertEquals(node.version(node.files().get(1)).orElseThrow(), 11);
        Assert.assertSame(node.files().get(1).classFile(), eleven);
        Assert.assertEquals(space.entries().size(), 2, "two entries of one source added by hand");
        Assert.assertEquals(node.files().get(0).outputPath(), "pkg/Alpha.class");
        Assert.assertEquals(node.files().get(1).outputPath(), "META-INF/versions/11/pkg/Alpha.class");
        Assert.assertEquals(space.versionStamp(), 2);
    }

    @Test
    public void testAFileOfAVersionIsWrittenUnderTheDirectoryOfItsVersion() throws Exception {
        ClassSpace space = new ClassSpace();
        space.addClass("pkg/Alpha", 11, alpha(11));
        ClassNode node = space.node("pkg/Alpha");
        Assert.assertTrue(node.base().isEmpty(), "a class that exists only as a versioned file has no base file");
        Path jar = Files.createTempDirectory("classspace-versioned").resolve("out.jar");
        space.write(jar);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            List<String> names = zip.stream().map(java.util.zip.ZipEntry::getName).toList();
            Assert.assertEquals(names, List.of("META-INF/versions/11/pkg/Alpha.class"));
        }
    }

    @Test
    public void testTheVersionOfAModelAddedByHandIsANumberOfTheStrictForm() throws Exception {
        ClassSpace space = new ClassSpace();
        Assert.assertThrows(IllegalArgumentException.class, () -> space.addClass("pkg/Alpha", 1, alpha(8)));
        Assert.assertThrows(IllegalArgumentException.class, () -> space.addClass("pkg/Alpha", 8, alpha(8)));
        Assert.assertThrows(IllegalArgumentException.class, () -> space.addClass("pkg/Alpha", -1, alpha(8)));
        Assert.assertTrue(space.classes().isEmpty());
        Assert.assertEquals(space.versionStamp(), 0, "nothing was attached");
    }

    @Test
    public void testASecondFileOfOneVersionIsRefused() throws Exception {
        ClassSpace space = new ClassSpace().addClass("pkg/Alpha", 11, alpha(11));
        ClassSpaceException refused = Assert.expectThrows(ClassSpaceException.class,
                () -> space.addClass("pkg/Alpha", 11, alpha(11)));
        Assert.assertTrue(refused.getMessage().contains("version 11"), refused.getMessage());
        Assert.assertEquals(space.node("pkg/Alpha").files().size(), 1);
    }
}
