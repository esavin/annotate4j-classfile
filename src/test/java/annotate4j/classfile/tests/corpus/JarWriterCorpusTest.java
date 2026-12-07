package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.JarComparison;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.JarWriteReport;
import annotate4j.classfile.space.StoredEntry;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The jar writer of plan task 1.2 over the corpus (acceptance criterion 1 of the plan):
 * each of the seven artifacts is loaded into a class space and written back, and the jar
 * is equal to the artifact at the promised level — the names of the entries and their
 * order, the content of every entry, the time and the comment; the multi-release entries
 * of jackson-core and snakeyaml are all in place, the module descriptors included. The
 * loads and the writes run in parallel: every artifact has a space of its own.
 * <p>
 * The method depends on the focused tests of the writer, so that a defect shows there
 * first (plan task 1.3); when the class runs alone, the dependency is ignored.
 *
 * @author Eugene Savin
 */
public class JarWriterCorpusTest {

    /** What an artifact must give: its class files, its versioned class files, its entries. */
    private record Artifact(String name, String marker, int classFiles, int versioned, int entries) {
    }

    private static final List<Artifact> ARTIFACTS = List.of(
            new Artifact("lucene-core-2.9.4", "org/apache/lucene/index/ByteSliceReader.class", 747, 0, 768),
            new Artifact("guava-r07", "com/google/common/base/CaseFormat.class", 838, 0, 857),
            new Artifact("jsr305-3.0.2", "javax/annotation/Nonnull.class", 35, 0, 46),
            new Artifact("commons-lang3-3.4", "org/apache/commons/lang3/StringUtils.class", 224, 0, 248),
            new Artifact("kotlin-stdlib-1.0.7", "kotlin/collections/ArraysKt___ArraysKt.class", 299, 0, 321),
            new Artifact("jackson-core-2.18.3", "com/fasterxml/jackson/core/JsonFactory.class", 221, 10, 293),
            new Artifact("snakeyaml-2.3", "org/yaml/snakeyaml/Yaml.class", 238, 3, 284));

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testEveryArtifactIsWrittenBackEqualToItself() throws Exception {
        Path directory = Files.createTempDirectory("jarwriter-corpus");
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            ARTIFACTS.parallelStream().forEach(artifact -> {
                try {
                    failures.addAll(roundTrip(artifact, directory));
                } catch (Exception e) {
                    failures.add(artifact.name() + ": the round trip threw " + e);
                }
            });
        }
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), "every artifact must be written back equal to itself:\n"
                + String.join("\n", failures));
        System.out.println("[corpus] the jar writer round-tripped "
                + ARTIFACTS.stream().mapToInt(a -> a.classFiles()).sum() + " class entries ("
                + ARTIFACTS.stream().mapToInt(a -> a.versioned()).sum() + " multi-release) and "
                + ARTIFACTS.stream().mapToInt(a -> a.entries()).sum() + " entries of " + ARTIFACTS.size() + " artifacts");
    }

    private static List<String> roundTrip(Artifact artifact, Path directory) throws Exception {
        Path jar = jarOf(artifact.marker());
        ClassSpace space = ClassSpace.load(jar);
        int classFiles = 0;
        int versioned = 0;
        for (StoredEntry entry : space.entries()) {
            if (entry instanceof annotate4j.classfile.space.ClassFileEntry file) {
                classFiles++;
                if (file.version() > 0) {
                    versioned++;
                }
            }
        }
        Path out = directory.resolve(artifact.name() + ".out.jar");
        JarWriteReport report = space.write(out);
        List<String> failures = new ArrayList<String>();
        if (classFiles != artifact.classFiles()) {
            failures.add(artifact.name() + ": " + classFiles + " class entries, expected " + artifact.classFiles());
        }
        if (versioned != artifact.versioned()) {
            failures.add(artifact.name() + ": " + versioned + " multi-release class entries, expected " + artifact.versioned());
        }
        if (space.entries().size() != artifact.entries()) {
            failures.add(artifact.name() + ": " + space.entries().size() + " entries, expected " + artifact.entries());
        }
        if (!report.problems().isEmpty()) {
            failures.add(artifact.name() + ": the writer reported " + report.problems());
        }
        List<String> differences = JarComparison.differences(jar, out);
        for (String difference : differences.subList(0, Math.min(differences.size(), 5))) {
            failures.add(artifact.name() + ": " + difference);
        }
        if (differences.size() > 5) {
            failures.add(artifact.name() + ": ... and " + (differences.size() - 5) + " more differences");
        }
        return failures;
    }

    /**
     * The jar an artifact of the corpus is: a class file inside it identifies it on the
     * class path. The lookup of {@code Corpus.ArtifactSource.locateJar}; the
     * {@code Corpus.artifacts()} of plan task 1.3 will replace it.
     */
    private static Path jarOf(String marker) throws Exception {
        URL resource = Corpus.class.getClassLoader().getResource(marker);
        if (resource == null || !"jar".equals(resource.getProtocol())) {
            throw new IllegalStateException("the corpus artifact of " + marker + " is not a jar on the class path: " + resource);
        }
        return Paths.get(((JarURLConnection) resource.openConnection()).getJarFileURL().toURI());
    }
}
