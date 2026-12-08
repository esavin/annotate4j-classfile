package annotate4j.classfile.rename;

import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The oracles of a class renaming (plan task 5.7; the oracles of the prototype, section
 * 3.2 of the plan): independent checks of the result that read the written jar and
 * nothing of the plan. After a sound renaming every oracle finds nothing; after a
 * renaming that leaves a reference behind, the stale-type oracle sees the old name read
 * as a type, the oracle of the references sees a class of the jar that resolves to
 * nothing inside it, and the virtual machine does not load the class that makes the
 * reference; a violation on an entry the renaming added to a pool is a failure whatever
 * the baseline says.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RenameOraclesTest {

    static final Map<String, String> SOURCES = Map.of(
            "p/Foo.java", """
                    package p;

                    import java.util.List;

                    public class Foo {
                        public static final String NAME = "p/Foo";

                        public List<String> lines() {
                            return java.util.Collections.singletonList(NAME);
                        }

                        public class Inner {
                        }
                    }
                    """,
                    "p/User.java", """
                    package p;

                    public class User {
                        // a reference the initializer resolves: the virtual machine sees a class that is not there
                        public static final String LINE = String.valueOf(new Foo().lines().get(0));

                        public Foo foo;

                        public String use() {
                            return LINE + new Foo().new Inner().toString().length();
                        }
                    }
                    """);

    private static Map<String, String> classes(ClassSpace space) {
        Map<String, String> classes = new LinkedHashMap<String, String>();
        for (var node : space.classes()) {
            if (!node.isModule()) {
                classes.put(node.name(), "renamed/" + node.name());
            }
        }
        return classes;
    }

    private static Map<String, String> inverse(Map<String, String> classes) {
        Map<String, String> inverse = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : classes.entrySet()) {
            inverse.put(entry.getValue(), entry.getKey());
        }
        return inverse;
    }

    @Test
    public void testEveryOracleFindsNothingAfterASoundRenaming() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES, "--release", "8");
        Map<String, String> classes = classes(space);
        RenameOracles.Baseline baseline = RenameOracles.baseline(space);
        Linker before = space.linker();
        LinkSnapshot expected = null;

        Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
        for (Map.Entry<String, String> entry : classes.entrySet()) {
            renamer.renameClass(entry.getKey(), entry.getValue());
        }
        expected = renamer.plan().expectedState();
        Assert.assertFalse(renamer.apply().hasErrors());
        Path jar = Files.createTempDirectory("rename-oracles").resolve("out.jar");
        space.write(jar);
        ClassSpace reloaded = RenameFixtures.load(jar);

        RenameOracles.Baseline state = RenameOracles.state(reloaded, inverse(classes));
        Assert.assertTrue(RenameOracles.newViolations(baseline, state).isEmpty(), "the validator finds what it found before");
        Assert.assertTrue(RenameOracles.staleTypes(reloaded, classes).isEmpty(), "no old name is read as a type");
        Assert.assertTrue(RenameOracles.referencesOutside(reloaded, classes).isEmpty(), "every reference inside the jar resolves inside it");
        Assert.assertTrue(RenameOracles.redumpDifferences(reloaded).isEmpty(), "every file is written again as it was read");
        List<String> order = new ArrayList<String>(classes.keySet());
        Map<String, String> failures = RenameOracles.initializationFailures(jar, order.stream().map(classes::get).toList());
        Assert.assertTrue(failures.isEmpty(), failures.toString());
        Assert.assertTrue(RenameOracles.postLinkDifferences(expected, space.linker().snapshot()).isEmpty(),
                "the state after the application is the expected one");
    }

    @Test
    public void testTheOraclesSeeAReferenceLeftBehind() throws Exception {
        // a renaming that changes the name of p/Foo in its own file only: p/User goes on naming p/Foo
        ClassSpace space = RenameFixtures.space(SOURCES, "--release", "8");
        ClassFileEntry foo = RenameFixtures.entry(space, "p/Foo");
        new PoolEditor(foo.classFile(), space.linker().file(foo)).setClassName(foo.classFile().getThisClassIndex() & 0xFFFF, "q/Foo");
        space.markChanged(foo);
        Path jar = Files.createTempDirectory("rename-oracles").resolve("broken.jar");
        space.write(jar);
        ClassSpace reloaded = RenameFixtures.load(jar);
        Map<String, String> classes = Map.of("p/Foo", "q/Foo", "p/User", "renamed/p/User");

        List<String> stale = RenameOracles.staleTypes(reloaded, classes);
        Assert.assertFalse(stale.isEmpty(), "p/Foo is read as a type in p/User");
        Assert.assertTrue(stale.stream().anyMatch(line -> line.contains("p/User") && line.contains("p/Foo")), stale.toString());

        List<String> outside = RenameOracles.referencesOutside(reloaded, classes);
        Assert.assertFalse(outside.isEmpty(), "the reference to p/Foo resolves to nothing inside the jar");
        Assert.assertTrue(outside.stream().anyMatch(line -> line.contains("p/User") && line.contains("p/Foo")), outside.toString());

        Map<String, String> failures = RenameOracles.initializationFailures(jar, List.of("q/Foo", "p/User"));
        Assert.assertEquals(failures.keySet(), Set.of("p/User"), "the class that makes the reference does not load: " + failures);
        Assert.assertTrue(RenameOracles.redumpDifferences(reloaded).isEmpty(), "the files are sound in themselves");
    }

    @Test
    public void testAViolationOnAnEntryTheRenamingAddedIsAlwaysAFailure() {
        Map<String, List<String>> violations = new LinkedHashMap<String, List<String>>();
        violations.put("a/B@base", List.of("V-01 WARNING class: the major version is outside the supported range"));
        Map<String, Integer> poolSizes = new LinkedHashMap<String, Integer>();
        poolSizes.put("a/B@base", 20);
        RenameOracles.Baseline baseline = new RenameOracles.Baseline(violations, poolSizes);

        // the same violation after the renaming: nothing new
        Map<String, List<String>> same = new LinkedHashMap<String, List<String>>();
        same.put("a/B@base", List.of("V-01 WARNING class: the major version is outside the supported range"));
        Map<String, Integer> sameSizes = new LinkedHashMap<String, Integer>();
        sameSizes.put("a/B@base", 25);
        Assert.assertTrue(RenameOracles.newViolations(baseline, new RenameOracles.Baseline(same, sameSizes)).isEmpty());

        // a violation on an entry past the original pool: a failure
        Map<String, List<String>> added = new LinkedHashMap<String, List<String>>();
        added.put("a/B@base", List.of("V-01 WARNING class: the major version is outside the supported range",
                "S-06 ERROR constant_pool #22: an index into the constant pool that leads nowhere"));
        Map<String, Integer> addedSizes = new LinkedHashMap<String, Integer>();
        addedSizes.put("a/B@base", 25);
        List<String> found = RenameOracles.newViolations(baseline, new RenameOracles.Baseline(added, addedSizes));
        Assert.assertEquals(found.size(), 1, found.toString());
        Assert.assertTrue(found.get(0).contains("a/B@base") && found.get(0).contains("constant_pool #22"), found.get(0).toString());

        // the same violation on an entry the original pool held is a failure too
        Map<String, List<String>> inside = new LinkedHashMap<String, List<String>>();
        inside.put("a/B@base", List.of("V-01 WARNING class: the major version is outside the supported range",
                "S-06 ERROR constant_pool #7: an index into the constant pool that leads nowhere"));
        List<String> foundInside = RenameOracles.newViolations(baseline, new RenameOracles.Baseline(inside, addedSizes));
        Assert.assertEquals(foundInside.size(), 1, foundInside.toString());

        // a violation that disappears is a difference too
        Map<String, List<String>> gone = new LinkedHashMap<String, List<String>>();
        gone.put("a/B@base", List.of());
        Assert.assertEquals(RenameOracles.newViolations(baseline, new RenameOracles.Baseline(gone, addedSizes)).size(), 1);

        // a file of the baseline that is not there any more, and one that was not there
        Map<String, List<String>> other = new LinkedHashMap<String, List<String>>();
        other.put("a/C@base", List.of());
        Map<String, Integer> otherSizes = new LinkedHashMap<String, Integer>();
        otherSizes.put("a/C@base", 3);
        Assert.assertEquals(RenameOracles.newViolations(baseline, new RenameOracles.Baseline(other, otherSizes)).size(), 2);
    }

    @Test
    public void testTheStateOfTheReferencesAfterTheApplicationIsTheExpectedOneAndAnotherStateIsNot() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES, "--release", "8");
        Map<String, String> classes = classes(space);
        Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
        for (Map.Entry<String, String> entry : classes.entrySet()) {
            renamer.renameClass(entry.getKey(), entry.getValue());
        }
        LinkSnapshot expected = renamer.plan().expectedState();
        renamer.apply();
        LinkSnapshot found = space.linker().snapshot();
        Assert.assertTrue(RenameOracles.postLinkDifferences(expected, found).isEmpty());

        Linker other = RenameFixtures.space(SOURCES, "--release", "8").linker();
        List<String> differences = RenameOracles.postLinkDifferences(expected, other.snapshot());
        Assert.assertFalse(differences.isEmpty(), "the state of the unrenamed space is not the expected one");
        Assert.assertTrue(differences.stream().anyMatch(line -> line.contains("renamed/p/User")), differences.toString());
    }
}
