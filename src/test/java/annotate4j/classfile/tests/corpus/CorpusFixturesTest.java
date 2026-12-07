package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The fixtures of the corpus of plan task 1.3: {@code Corpus.artifacts()} names the seven
 * artifacts and gives the jar of each — the tests of the class space and the jar writer
 * find the real jars through it instead of through a lookup of their own — and every source
 * of the corpus that has no source root of its own becomes a class space through
 * {@code CorpusSpaces}, one class file entry per file of the source, the bytes as they
 * were and the path as it was.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class CorpusFixturesTest {

    private static final List<String> ARTIFACTS = List.of("lucene-core-2.9.4", "guava-r07", "jsr305-3.0.2",
            "commons-lang3-3.4", "kotlin-stdlib-1.0.7", "jackson-core-2.18.3", "snakeyaml-2.3");

    @Test
    public void testTheCorpusNamesItsSevenArtifacts() throws IOException {
        Map<String, Path> artifacts = Corpus.artifacts();

        Assert.assertEquals(new ArrayList<String>(artifacts.keySet()), ARTIFACTS, "the seven artifacts of pom.xml, by name");
        for (Map.Entry<String, Path> artifact : artifacts.entrySet()) {
            Assert.assertTrue(Files.isRegularFile(artifact.getValue()), "the jar of " + artifact.getKey() + " exists: " + artifact.getValue());
            Assert.assertTrue(artifact.getValue().getFileName().toString().endsWith(".jar"), "it is a jar: " + artifact.getValue());
        }
    }

    @Test
    public void testEverySourceWithoutASourceRootBecomesAClassSpace() throws Exception {
        List<String> failures = new ArrayList<String>();
        int sources = 0;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            for (Source source : Corpus.sources()) {
                if (source.name().startsWith("artifact ")) {
                    continue;      // the artifacts are real jars: the tests of the space load them as such
                }
                sources++;
                List<CorpusFile> files = source.files();
                ClassSpace space = CorpusSpaces.spaceOf(source);
                List<ClassFileEntry> entries = new ArrayList<ClassFileEntry>();
                for (var entry : space.entries()) {
                    Assert.assertTrue(entry.isClassFile(), source.name() + " holds class files only: " + entry);
                    entries.add((ClassFileEntry) entry);
                }
                if (entries.size() != files.size()) {
                    failures.add(source.name() + ": " + entries.size() + " class file entries for " + files.size() + " files");
                    continue;
                }
                for (CorpusFile file : files) {
                    boolean found = false;
                    for (ClassFileEntry entry : entries) {
                        found |= entry.originalPath().equals(file.path()) && java.util.Arrays.equals(entry.originalBytes(), file.bytes());
                    }
                    if (!found) {
                        failures.add(source.name() + ": no entry for " + file.path() + " with its bytes");
                    }
                }
            }
        }
        Assert.assertTrue(sources >= 20, "the corpus has the fixtures, the compiled sets and the synthesized files: " + sources);
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    @Test
    public void testOneFileOfTheCorpusBecomesOneClassFileEntry() throws Exception {
        CorpusFile descriptor = null;
        CorpusFile plain = null;
        int checked = 0;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            for (Source source : Corpus.sources()) {
                if (source.name().startsWith("artifact ")) {
                    continue;
                }
                for (CorpusFile file : source.files()) {
                    ClassFileEntry entry = CorpusSpaces.entryOf(file);
                    Assert.assertEquals(entry.originalBytes(), file.bytes(), file.describe());
                    Assert.assertEquals(entry.originalPath(), file.path());
                    ClassFile model = entry.classFile();
                    int thisClass = model.getThisClassIndex() & 0xFFFF;
                    ConstantPoolItem classInfo = model.getConstantPoolList().get(thisClass - 1);
                    Assert.assertTrue(classInfo instanceof ClassInfo, file.describe());
                    String name = ((Utf8Info) model.getConstantPoolList().get((((ClassInfo) classInfo).getNameIndex() & 0xFFFF) - 1)).getBytesStr();
                    if (entry.isModule()) {
                        descriptor = file;
                    } else {
                        Assert.assertEquals(entry.binaryName(), name, "the node of " + file.describe() + " is named by this_class");
                        plain = file;
                    }
                    Assert.assertEquals(entry.version(), file.path().startsWith("META-INF/versions/") ? -1 : 0, "the corpus has no multi-release layout");
                    checked++;
                }
            }
        }
        Assert.assertTrue(checked >= 80, "every class file of the corpus without a source root: " + checked);
        Assert.assertNotNull(descriptor, "a module descriptor of the corpus became a module entry");
        Assert.assertNotNull(plain);
    }
}
