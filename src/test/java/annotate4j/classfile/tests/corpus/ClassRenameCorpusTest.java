package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.rename.RenameChange;
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameOracles;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.utils.Descriptors;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Every ordinary class of three artifacts of the corpus is renamed behind the package
 * prefix {@code renamed/} — the packages keep their relation to each other, so no access
 * and no override relation changes —, the string constants that spell an old name are
 * adapted, and every oracle is asked of the jar the renaming wrote (plan task 5.7,
 * acceptance criterion 2 of the plan): the model reads every file and the validator finds
 * what it found before; every class file is written again as it was read; no parsed text
 * names a class by its old name where it is read as a type; every class reference inside
 * the jar resolves inside it; the state of the references is the expected one in every
 * runtime view; and the classes the virtual machine can not initialize are the classes it
 * could not initialize before the renaming, in both directions.
 * <p>
 * snakeyaml 2.3 and jackson-core 2.18.3 are multi-release jars: every physical file of
 * every version is renamed, and the loader of the virtual machine reads the version of
 * its own runtime.
 *
 * @author Eugene Savin
 */
public class ClassRenameCorpusTest {

    /** The artifacts of {@code mvn test} (the plan, section 5.1): their ordinary classes, their physical class entries. */
    private record Artifact(String name, int classes, int entries) {
    }

    private static final List<Artifact> ARTIFACTS = List.of(
            new Artifact("snakeyaml-2.3", 235, 238),
            new Artifact("jackson-core-2.18.3", 211, 221),
            new Artifact("guava-r07", 838, 838));

    private static final String PREFIX = "renamed/";

    @Test(dependsOnMethods = "annotate4j.classfile.rename.RenameOraclesTest.testEveryOracleFindsNothingAfterASoundRenaming")
    public void testEveryClassOfThreeArtifactsIsRenamedBehindAPrefixAndEveryOracleIsGreen() throws Exception {
        Map<String, Path> jars;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            jars = Corpus.artifacts();
        }
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        Map<String, String> counters = Collections.synchronizedMap(new TreeMap<String, String>());
        ARTIFACTS.parallelStream().forEach(artifact -> {
            try {
                counters.put(artifact.name(), sweep(artifact, jars.get(artifact.name()), failures));
            } catch (Exception e) {
                failures.add(artifact.name() + ": the sweep threw " + e);
            }
        });
        Collections.sort(failures);
        for (Map.Entry<String, String> counter : counters.entrySet()) {
            System.out.println("[corpus] class renaming " + counter.getKey() + ": " + counter.getValue());
        }
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private static String sweep(Artifact artifact, Path jar, List<String> failures) throws Exception {
        long start = System.nanoTime();
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            ClassSpace space = ClassSpace.load(jar);
            Map<String, String> classes = new LinkedHashMap<String, String>();
            for (ClassNode node : space.classes()) {
                if (!node.isModule()) {
                    classes.put(node.name(), PREFIX + node.name());
                }
            }
            Assert.assertEquals(classes.size(), artifact.classes(), artifact.name() + ": the ordinary classes");
            Map<String, String> oldByNew = new LinkedHashMap<String, String>();
            for (Map.Entry<String, String> entry : classes.entrySet()) {
                oldByNew.put(entry.getValue(), entry.getKey());
            }
            RenameOracles.Baseline baseline = RenameOracles.baseline(space);
            // the classes the virtual machine can not initialize before the renaming, in the order of the old names
            List<String> order = new ArrayList<String>(classes.keySet());
            Collections.sort(order);
            Map<String, String> before = RenameOracles.initializationFailures(jar, order);
            long loaded = System.nanoTime();

            Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
            for (Map.Entry<String, String> entry : classes.entrySet()) {
                renamer.renameClass(entry.getKey(), entry.getValue());
            }
            RenameReport report = renamer.check();
            if (report.hasErrors()) {
                failures.add(artifact.name() + ": the renaming is refused: "
                        + report.problems().stream().filter(RenameProblem::isError).limit(5).toList());
                return "refused";
            }
            // the state the renaming expects, built by the test from the snapshot before the application
            LinkSnapshot expected = expected(space.linker().snapshot(), classes);
            long checked = System.nanoTime();
            report = renamer.apply();
            Assert.assertEquals(report.renames().stream().filter(change -> change.kind().equals(RenameChange.CLASS)).count(),
                    artifact.classes(), artifact.name() + ": every class is renamed");
            long applied = System.nanoTime();
            Path out = Files.createTempDirectory("class-rename-corpus").resolve(artifact.name() + ".jar");
            space.write(out);
            ClassSpace reloaded = ClassSpace.load(out);
            long written = System.nanoTime();

            // the nodes: every class under its new name and under no other
            for (Map.Entry<String, String> entry : classes.entrySet()) {
                if (space.node(entry.getKey()) != null || space.node(entry.getValue()) == null
                        || reloaded.node(entry.getKey()) != null || reloaded.node(entry.getValue()) == null) {
                    failures.add(artifact.name() + ": the class " + entry.getKey() + " is not found under " + entry.getValue()
                            + " alone");
                }
            }
            int entries = 0;
            for (StoredEntry stored : reloaded.entries()) {
                if (stored instanceof ClassFileEntry file) {
                    entries++;
                    if (!file.binaryName().startsWith(PREFIX) && !file.isModule()) {
                        failures.add(artifact.name() + ": the file " + file.outputPath() + " names " + file.binaryName());
                    }
                }
            }
            if (entries != artifact.entries()) {
                failures.add(artifact.name() + ": " + entries + " class entries written, " + artifact.entries() + " expected");
            }

            // the oracles
            List<String> violations = RenameOracles.newViolations(baseline, RenameOracles.state(reloaded, oldByNew));
            if (!violations.isEmpty()) {
                failures.add(artifact.name() + ": the validator finds " + violations.size() + " differences: "
                        + violations.subList(0, Math.min(violations.size(), 5)));
            }
            List<String> bytes = RenameOracles.redumpDifferences(reloaded);
            if (!bytes.isEmpty()) {
                failures.add(artifact.name() + ": " + bytes.size() + " class files are not written again as they were read: "
                        + bytes.subList(0, Math.min(bytes.size(), 5)));
            }
            List<String> stale = RenameOracles.staleTypes(reloaded, classes);
            if (!stale.isEmpty()) {
                failures.add(artifact.name() + ": " + stale.size() + " places still name a class by its old name: "
                        + stale.subList(0, Math.min(stale.size(), 5)));
            }
            List<String> outside = RenameOracles.referencesOutside(reloaded, classes);
            if (!outside.isEmpty()) {
                failures.add(artifact.name() + ": " + outside.size() + " references inside the jar resolve outside it: "
                        + outside.subList(0, Math.min(outside.size(), 5)));
            }
            List<String> postLink = RenameOracles.postLinkDifferences(expected, space.linker().snapshot());
            if (!postLink.isEmpty()) {
                failures.add(artifact.name() + ": the state of the references after the application is not the expected one: "
                        + postLink.subList(0, Math.min(postLink.size(), 5)));
            }
            long oracles = System.nanoTime();
            Map<String, String> after = new LinkedHashMap<String, String>();
            for (Map.Entry<String, String> failure : RenameOracles.initializationFailures(out,
                    order.stream().map(classes::get).toList()).entrySet()) {
                after.put(oldByNew.get(failure.getKey()), failure.getValue());
            }
            for (String old : before.keySet()) {
                if (!after.containsKey(old)) {
                    failures.add(artifact.name() + ": the class " + old + " could not be initialized before the renaming ("
                            + before.get(old) + ") and can be after it");
                }
            }
            for (String old : after.keySet()) {
                if (!before.containsKey(old)) {
                    failures.add(artifact.name() + ": the class " + old + " can not be initialized after the renaming ("
                            + after.get(old) + ") and could be before it");
                }
            }
            long done = System.nanoTime();
            Map<String, AtomicInteger> warnings = new TreeMap<String, AtomicInteger>();
            for (RenameProblem problem : report.problems()) {
                warnings.computeIfAbsent(problem.code(), key -> new AtomicInteger()).incrementAndGet();
            }
            return classes.size() + " classes renamed, "
                    + report.renames().stream().filter(change -> change.kind().equals(RenameChange.STRING)).count()
                    + " string constants adapted, " + entries + " class files written and read again, "
                    + space.linker().views().size() + " runtime views, " + before.size() + " classes the virtual machine can not"
                    + " initialize before and after, warnings " + warnings + "; load " + seconds(loaded, start) + ", check "
                    + seconds(checked, loaded) + ", apply " + seconds(applied, checked) + ", write and reload "
                    + seconds(written, applied) + ", oracles " + seconds(oracles, written) + ", virtual machine "
                    + seconds(done, oracles);
        }
    }

    private static String seconds(long end, long start) {
        return String.format("%.1f s", (end - start) / 1e9);
    }

    /**
     * The state of the references the renaming expects, built from the snapshot before
     * the application: every class under the name it gets, every member under its new
     * owner — an owner that is an array type with the renamed classes written into its
     * descriptor — and its descriptor with them written into it.
     */
    static LinkSnapshot expected(LinkSnapshot before, Map<String, String> classes) {
        java.util.function.UnaryOperator<String> classNames = old -> classes.getOrDefault(old, old);
        return before.renamed(classNames, key -> {
            String owner = key.owner().startsWith("[")
                    ? Descriptors.rewrite(key.owner(), classNames).orElse(key.owner()) : classNames.apply(key.owner());
            return MemberKey.of(owner, key.name(), Descriptors.rewrite(key.descriptor(), classNames).orElse(key.descriptor()));
        });
    }
}
