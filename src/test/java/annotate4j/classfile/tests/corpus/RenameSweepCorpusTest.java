package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.handler.RenameSweep;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * {@code RenameSweep roundtrip} over the artifacts of the corpus (plan task 1.4,
 * acceptance criterion 1 of the plan): every artifact is loaded, written and compared with
 * itself by the tool, exactly as the CI job of plan task 7.3 runs it, and the tool ends
 * with {@code RESULT: OK}. The seven artifacts run in parallel; every run has a sweep of
 * its own. The method depends on the focused tests of the sweep; when the class runs
 * alone, the dependency is ignored.
 *
 * @author Eugene Savin
 */
public class RenameSweepCorpusTest {

    /** What an artifact must give: its class entries, its base entries, its versioned entries. */
    private record Artifact(String name, int classEntries, int base, int versioned) {
    }

    private static final List<Artifact> ARTIFACTS = List.of(
            new Artifact("lucene-core-2.9.4", 747, 747, 0),
            new Artifact("guava-r07", 838, 838, 0),
            new Artifact("jsr305-3.0.2", 35, 35, 0),
            new Artifact("commons-lang3-3.4", 224, 224, 0),
            new Artifact("kotlin-stdlib-1.0.7", 299, 299, 0),
            new Artifact("jackson-core-2.18.3", 221, 211, 10),
            new Artifact("snakeyaml-2.3", 238, 235, 3));

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testRoundTripEndsWithTheResultOkOnEveryArtifact() throws Exception {
        java.util.Map<String, java.nio.file.Path> jars = Corpus.artifacts();
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        // the main of the tool silences the injection warnings of core; the test does the same for the run of the tool
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            ARTIFACTS.parallelStream().forEach(artifact -> {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int exitCode;
                try {
                    exitCode = new RenameSweep().run(new String[]{"roundtrip", "--expect-jars", "1", jars.get(artifact.name()).toString()},
                            new PrintStream(out, true, StandardCharsets.UTF_8));
                } catch (Exception e) {
                    failures.add(artifact.name() + ": the sweep threw " + e);
                    return;
                }
                String summary = out.toString(StandardCharsets.UTF_8);
                String entries = "class entries: " + artifact.classEntries() + " (base " + artifact.base() + ", multi-release "
                        + artifact.versioned() + ")\n";
                if (exitCode != 0 || !summary.endsWith("RESULT: OK\n")) {
                    failures.add(artifact.name() + ": exit code " + exitCode + "\n" + summary);
                } else if (!summary.contains(entries)) {
                    failures.add(artifact.name() + ": the summary does not count " + entries.trim() + ":\n" + summary);
                }
            });
        }
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
        int classEntries = ARTIFACTS.stream().mapToInt(a -> a.classEntries()).sum();
        System.out.println("[corpus] RenameSweep roundtrip: RESULT: OK on " + ARTIFACTS.size() + " artifacts, " + classEntries
                + " class entries (" + ARTIFACTS.stream().mapToInt(a -> a.versioned()).sum() + " multi-release)");
    }
}
