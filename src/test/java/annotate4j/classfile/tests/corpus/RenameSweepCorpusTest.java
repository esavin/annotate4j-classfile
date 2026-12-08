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
import java.util.regex.Pattern;

/**
 * {@code RenameSweep} over the artifacts of the corpus, exactly as the CI job of plan task
 * 7.3 runs it, and the tool ends with {@code RESULT: OK}: the mode {@code roundtrip} (plan
 * task 1.4, acceptance criterion 1 of the plan) loads every artifact, writes it and
 * compares it with itself; the mode {@code classes} (plan task 5.7, acceptance criterion
 * 8 of the plan) renames every ordinary class behind the package prefix {@code renamed/}
 * with the string constants adapted, and asks the oracles of the jar written. The round
 * trip runs over the seven artifacts; the class renaming takes the three the sweep needs
 * the least time for — a renaming costs a rehearsal and six oracles per jar, and the
 * three artifacts of {@code ClassRenameCorpusTest} are already renamed step by step in
 * this suite — and a run over all seven is a run of the tool. The artifacts of a method
 * run in parallel; every run has a sweep of its own. The methods depend on the focused
 * tests of the sweep; when the class runs alone, the dependency is ignored.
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

    /** The artifacts the mode {@code classes} runs over: the least time of the sweep for a multi-release jar with a module descriptor, {@code StackMapTable}s and annotation types. */
    private static final List<String> CLASS_ARTIFACTS = List.of("jsr305-3.0.2", "snakeyaml-2.3", "commons-lang3-3.4");

    /** The line of the summary that counts the classes: {@code classes: 235 candidates, 235 renamed, 0 diagnosed rejected}. */
    private static final Pattern CLASSES = Pattern.compile("^classes: ([0-9]+) candidates, ([0-9]+) renamed, ([0-9]+) diagnosed rejected$",
            Pattern.MULTILINE);

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testClassesEndsWithTheResultOkOnEveryArtifact() throws Exception {
        java.util.Map<String, java.nio.file.Path> jars = Corpus.artifacts();
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            ARTIFACTS.stream().filter(artifact -> CLASS_ARTIFACTS.contains(artifact.name())).parallel().forEach(artifact -> {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int exitCode;
                long start = System.nanoTime();
                try {
                    exitCode = new RenameSweep().run(new String[]{"classes", "--adapt-strings", "--expect-jars", "1",
                            jars.get(artifact.name()).toString()}, new PrintStream(out, true, StandardCharsets.UTF_8));
                } catch (Exception e) {
                    failures.add(artifact.name() + ": the sweep threw " + e);
                    return;
                }
                long seconds = (System.nanoTime() - start) / 1_000_000_000;
                String summary = out.toString(StandardCharsets.UTF_8);
                if (exitCode != 0 || !summary.endsWith("RESULT: OK\n")) {
                    failures.add(artifact.name() + ": exit code " + exitCode + "\n" + summary);
                    return;
                }
                java.util.regex.Matcher classes = CLASSES.matcher(summary);
                if (!classes.find()) {
                    failures.add(artifact.name() + ": the summary does not count the classes:\n" + summary);
                    return;
                }
                // every class of the base entries is a candidate, every one is renamed, and the counters add up
                int candidates = Integer.parseInt(classes.group(1));
                int renamed = Integer.parseInt(classes.group(2));
                int rejected = Integer.parseInt(classes.group(3));
                if (candidates != artifact.base() || renamed + rejected != candidates || rejected != 0) {
                    failures.add(artifact.name() + ": " + classes.group() + " for " + artifact.base() + " ordinary classes");
                }
                if (!summary.contains("class files written and read again: " + artifact.classEntries() + "\n")) {
                    failures.add(artifact.name() + ": not every class file is written and read again:\n" + summary);
                }
                System.out.println("[corpus] RenameSweep classes " + artifact.name() + ": " + classes.group() + ", "
                        + summary.lines().filter(line -> line.startsWith("warnings: ")).findFirst().orElse("") + " in " + seconds
                        + " s");
            });
        }
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
    }
}
