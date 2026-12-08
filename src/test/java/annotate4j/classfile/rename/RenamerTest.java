package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The frame of the renaming mechanism (plan task 5.1, items (a), (b), (g) and (d) of
 * the plan's list): a {@code Renamer} without requests reports nothing and changes
 * nothing; a class renamed through the mechanism is found under its new name and under
 * no other; every request is made against the space as it was when it was made, and a
 * change of the space in between is refused; the plan built by {@code check()} is used
 * again by {@code apply()} at the same version stamp; and a set of requests follows
 * section 4.6 of the plan — an old name is never applied to the result of another
 * request, a name that is taken in the original space stays taken, the same request
 * twice is one request, and two requests that disagree are a conflict.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RenamerTest {

    /** Three classes of one package: a class, a class that extends it and calls it, and a class that names neither. */
    static final Map<String, String> SOURCES = Map.of(
            "pkg/Foo.java", """
                    package pkg;

                    public class Foo {
                        public static int value() {
                            return 1;
                        }
                    }
                    """,
            "pkg/Bar.java", """
                    package pkg;

                    public class Bar extends Foo {
                        public static int twice() {
                            return Foo.value() * 2;
                        }
                    }
                    """,
            "pkg/Other.java", """
                    package pkg;

                    public class Other {
                    }
                    """);

    private static final RenameChange FOO_TO_NEW = new RenameChange(RenameChange.CLASS, "pkg/Foo", "pkg/New");

    // ---- (a) no request ----

    @Test
    public void testWithoutRequestsCheckAndApplyReportNothingAndChangeNothing() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        long stamp = space.versionStamp();
        Map<String, byte[]> bytes = RenameFixtures.bytesOfEveryClass(space);

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        RenameReport checked = renamer.check();
        Assert.assertTrue(checked.problems().isEmpty(), "nothing to report: " + checked.problems());
        Assert.assertTrue(checked.renames().isEmpty(), "nothing renamed: " + checked.renames());
        Assert.assertFalse(checked.hasErrors());
        Assert.assertFalse(checked.hasWarnings());

        RenameReport applied = renamer.apply();
        Assert.assertTrue(applied.problems().isEmpty(), "nothing to report: " + applied.problems());
        Assert.assertTrue(applied.renames().isEmpty());
        Assert.assertEquals(space.versionStamp(), stamp, "nothing changed the space");
        assertNothingChanged(space, bytes);
        Assert.assertNotNull(space.node("pkg/Foo"));
    }

    // ---- (b) the node under its new name ----

    @Test
    public void testAfterApplyTheClassIsFoundUnderItsNewNameAndUnderNoOther() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        long stamp = space.versionStamp();
        ClassFileEntry foo = RenameFixtures.entry(space, "pkg/Foo");
        ClassFileEntry bar = RenameFixtures.entry(space, "pkg/Bar");
        ClassFileEntry other = RenameFixtures.entry(space, "pkg/Other");
        ClassNode barNode = space.node("pkg/Bar");
        int fooFlags = space.node("pkg/Foo").accessFlags(foo);

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New");
        RenameReport report = renamer.apply();

        Assert.assertFalse(report.hasErrors(), "the request goes through: " + report.problems());
        Assert.assertNull(space.node("pkg/Foo"), "the old name names no node");
        Assert.assertNotNull(space.node("pkg/New"), "the new name names the node");
        Assert.assertEquals(space.node("pkg/New").name(), "pkg/New");
        Assert.assertEquals(space.node("pkg/New").files().size(), 1);
        Assert.assertSame(space.node("pkg/New").files().get(0), foo, "the very entry");
        Assert.assertSame(space.node("pkg/New").files().get(0).classFile(), foo.classFile(), "the very model");
        Assert.assertEquals(space.classes().size(), 3, "as many nodes as before");
        Assert.assertSame(space.node("pkg/Bar"), barNode, "the other nodes are the same objects");
        Assert.assertSame(new ArrayList<>(space.classes()).get(1), space.node("pkg/New"),
                "the renamed node keeps its place among the nodes");
        Assert.assertEquals(space.node("pkg/New").accessFlags(foo), fooFlags, "the flags of the file are what they were");
        Assert.assertTrue(foo.isChanged(), "the renamed class is written from its model");
        Assert.assertTrue(bar.isChanged(), "a class that names the renamed class is written from its model");
        Assert.assertFalse(other.isChanged(), "a class that names nothing renamed is written from its bytes");
        Assert.assertTrue(space.versionStamp() > stamp, "the stamp advanced");
        Assert.assertEquals(report.renames(), List.of(FOO_TO_NEW));
        Assert.assertEquals(foo.outputPath(), "pkg/New.class", "a renamed class gets its canonical path");
        Assert.assertEquals(bar.outputPath(), "pkg/Bar.class", "a class that keeps its name keeps its path");
        Assert.assertEquals(space.linker().versionStamp(), space.versionStamp(), "the linker is the one of the new stamp");
        Assert.assertEquals(space.linker().files().size(), 3);

        // the requests are consumed: the renamer has nothing left to do
        RenameReport again = renamer.apply();
        Assert.assertTrue(again.renames().isEmpty(), "the requests were consumed by the successful apply: " + again.renames());
        Assert.assertTrue(again.problems().isEmpty());

        // written and read again, the class is under its new name
        Path jar = Files.createTempDirectory("rename-test").resolve("out.jar");
        space.write(jar);
        ClassSpace reloaded;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            reloaded = ClassSpace.load(jar);
        }
        Assert.assertNull(reloaded.node("pkg/Foo"));
        Assert.assertNotNull(reloaded.node("pkg/New"));
        Assert.assertNotNull(reloaded.node("pkg/Bar"));
        Assert.assertNotNull(reloaded.node("pkg/Other"));
    }

    // ---- (g) the requests follow section 4.6 ----

    @Test
    public void testTheSameRequestTwiceIsOneRequest() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New").renameClass("pkg/Foo", "pkg/New");
        RenameReport report = renamer.apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(report.renames(), List.of(FOO_TO_NEW));
    }

    @Test
    public void testARequestThatChangesNothingIsIgnored() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        long stamp = space.versionStamp();
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/Foo");
        RenameReport report = renamer.apply();
        Assert.assertTrue(report.renames().isEmpty());
        Assert.assertTrue(report.problems().isEmpty());
        Assert.assertFalse(RenameFixtures.entry(space, "pkg/Foo").isChanged());
        Assert.assertEquals(space.versionStamp(), stamp);
    }

    @Test
    public void testTwoRequestsForOneClassThatDisagreeAreAConflict() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        long stamp = space.versionStamp();
        Map<String, byte[]> bytes = RenameFixtures.bytesOfEveryClass(space);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New").renameClass("pkg/Foo", "pkg/Other2");
        RenameReport report = renamer.check();
        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.REQUEST_CONFLICT));
        RenameProblem problem = report.problems().get(0);
        Assert.assertTrue(problem.isError());
        Assert.assertTrue(problem.message().contains("pkg/New") && problem.message().contains("pkg/Other2")
                && problem.message().contains("pkg/Foo"), problem.message());

        // apply without a check refuses the same way and changes nothing
        RenameReport applied = renamer.apply();
        Assert.assertEquals(applied.problems(), report.problems());
        Assert.assertEquals(space.versionStamp(), stamp);
        assertNothingChanged(space, bytes);
        Assert.assertNotNull(space.node("pkg/Foo"));
        Assert.assertNull(space.node("pkg/New"));
        // the requests stay for the analysis
        Assert.assertEquals(RenameFixtures.codes(renamer.check()), List.of(RenameProblem.REQUEST_CONFLICT));
    }

    @Test
    public void testANameTakenInTheOriginalSpaceStaysTakenEvenWhenItsOwnerIsRenamedToo() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        long stamp = space.versionStamp();
        Map<String, byte[]> bytes = RenameFixtures.bytesOfEveryClass(space);

        // the chain pkg/Foo -> pkg/Other -> pkg/Third: the first new name is taken in the original space
        Renamer chain = new Renamer(space, RenameOptions.defaults());
        chain.renameClass("pkg/Foo", "pkg/Other").renameClass("pkg/Other", "pkg/Third");
        RenameReport report = chain.check();
        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_TAKEN));
        RenameProblem problem = report.problems().get(0);
        Assert.assertTrue(problem.isError());
        Assert.assertTrue(problem.message().contains("pkg/Foo") && problem.message().contains("pkg/Other"),
                "the message names the request and the class that is there: " + problem.message());
        Assert.assertTrue(problem.location().startsWith("pkg/Other@"), "the address of the class that is there: "
                + problem.location());

        // the cycle pkg/Foo -> pkg/Bar -> pkg/Foo: both new names are taken in the original space
        Renamer cycle = new Renamer(space, RenameOptions.defaults());
        cycle.renameClass("pkg/Foo", "pkg/Bar").renameClass("pkg/Bar", "pkg/Foo");
        Assert.assertEquals(RenameFixtures.codes(cycle.check()), List.of(RenameProblem.NAME_TAKEN, RenameProblem.NAME_TAKEN));

        // a new name that is a class nobody renames
        Renamer taken = new Renamer(space, RenameOptions.defaults());
        taken.renameClass("pkg/Foo", "pkg/Bar");
        Assert.assertEquals(RenameFixtures.codes(taken.check()), List.of(RenameProblem.NAME_TAKEN));

        Assert.assertEquals(space.versionStamp(), stamp);
        assertNothingChanged(space, bytes);
    }

    @Test
    public void testTwoRequestsThatEndUnderOneNameCollide() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/Same").renameClass("pkg/Other", "pkg/Same");
        RenameReport report = renamer.check();
        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_TAKEN));
        Assert.assertTrue(report.problems().get(0).message().contains("pkg/Same"), report.problems().get(0).message());
        Assert.assertTrue(report.problems().get(0).message().contains("pkg/Foo")
                && report.problems().get(0).message().contains("pkg/Other"), report.problems().get(0).message());
    }

    @Test
    public void testAClassRequestRefinesAPackageRequestOnlyWhenTheyAgree() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);

        // the same final path: one renaming of every class of the package
        Renamer agree = new Renamer(space, RenameOptions.defaults());
        agree.renamePackage("pkg", "q").renameClass("pkg/Foo", "q/Foo");
        RenameReport report = agree.apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        // the renames follow the order of the nodes of the space: pkg/Bar, pkg/Foo, pkg/Other
        Assert.assertEquals(report.renames(), List.of(
                new RenameChange(RenameChange.CLASS, "pkg/Bar", "q/Bar"),
                new RenameChange(RenameChange.CLASS, "pkg/Foo", "q/Foo"),
                new RenameChange(RenameChange.CLASS, "pkg/Other", "q/Other")));
        Assert.assertNull(space.node("pkg/Foo"));
        Assert.assertNotNull(space.node("q/Foo"));
        Assert.assertNotNull(space.node("q/Bar"));
        Assert.assertNotNull(space.node("q/Other"));

        // another final path: a conflict
        ClassSpace other = RenameFixtures.space(SOURCES);
        Renamer disagree = new Renamer(other, RenameOptions.defaults());
        disagree.renamePackage("pkg", "q").renameClass("pkg/Foo", "r/Foo");
        RenameReport conflict = disagree.check();
        Assert.assertEquals(RenameFixtures.codes(conflict), List.of(RenameProblem.REQUEST_CONFLICT));
        Assert.assertTrue(conflict.problems().get(0).message().contains("q/Foo")
                && conflict.problems().get(0).message().contains("r/Foo"), conflict.problems().get(0).message());
    }

    @Test
    public void testTwoPackageRequestsThatDisagreeAboutOneClassAreAConflict() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/A.java", "package a; public class A { }",
                "a/sub/B.java", "package a.sub; public class B { }"));
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renamePackage("a", "p").renamePackage("a/sub", "q");
        Assert.assertEquals(RenameFixtures.codes(renamer.check()), List.of(RenameProblem.REQUEST_CONFLICT));
    }

    @Test
    public void testARequestDoesNotCascadeIntoTheResultOfAnother() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        // pkg/Foo becomes pkg/Taken: the name is free in the original space; the request for pkg/Other is
        // about the class called so in the original space, whatever the first request makes of pkg/Foo
        renamer.renameClass("pkg/Foo", "pkg/Taken").renameClass("pkg/Other", "pkg/New");
        RenameReport report = renamer.apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertNull(space.node("pkg/Foo"));
        Assert.assertNull(space.node("pkg/Other"));
        Assert.assertNotNull(space.node("pkg/Taken"), "the first request renamed pkg/Foo");
        Assert.assertNotNull(space.node("pkg/New"), "the second request renamed the original pkg/Other");
        // in the order of the nodes of the space
        Assert.assertEquals(report.renames(), List.of(
                new RenameChange(RenameChange.CLASS, "pkg/Foo", "pkg/Taken"),
                new RenameChange(RenameChange.CLASS, "pkg/Other", "pkg/New")));
    }

    @Test
    public void testAPackageRequestThatMatchesNoClassIsAnUnknownTarget() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renamePackage("no/such", "q");
        RenameReport report = renamer.check();
        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.UNKNOWN_TARGET));
        Assert.assertTrue(report.problems().get(0).message().contains("no/such"), report.problems().get(0).message());
    }

    // ---- (d) the version stamp ----

    @Test
    public void testAChangeOfTheSpaceBetweenTheRequestAndTheApplyIsRefused() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New");
        RenameReport checked = renamer.check();
        Assert.assertFalse(checked.hasErrors(), checked.problems().toString());

        // the space changes by another hand: a model is marked as changed
        space.markChanged(RenameFixtures.entry(space, "pkg/Other"));

        IllegalStateException refused = Assert.expectThrows(IllegalStateException.class, renamer::apply);
        Assert.assertTrue(refused.getMessage().contains("changed"), refused.getMessage());
        Assert.assertNotNull(space.node("pkg/Foo"), "nothing was renamed");
        Assert.assertNull(space.node("pkg/New"));
        Assert.assertThrows(IllegalStateException.class, renamer::check);
    }

    @Test
    public void testAChangeOfTheSpaceBetweenTwoRequestsIsRefused() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New");
        space.markChanged(RenameFixtures.entry(space, "pkg/Other"));
        // the request made against a state that is no more is refused as it is made, and so is apply()
        Assert.assertThrows(IllegalStateException.class, () -> renamer.renameClass("pkg/Bar", "pkg/NewBar"));
        Assert.assertThrows(IllegalStateException.class, renamer::apply);
        Assert.assertNotNull(space.node("pkg/Foo"));
        Assert.assertNotNull(space.node("pkg/Bar"));
    }

    @Test
    public void testASourceAddedBetweenTheRequestAndTheApplyIsRefused() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New");
        space.addClass("Later", ClassFileFixtures.load(ClassFileFixtures.compile("Later",
                "public class Later { }", "--release", "8")));
        Assert.assertThrows(IllegalStateException.class, renamer::apply);
        Assert.assertNotNull(space.node("pkg/Foo"));
    }

    @Test
    public void testThePlanBuiltByCheckIsUsedAgainByApplyAtTheSameStamp() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New");
        Assert.assertEquals(renamer.plansBuilt(), 0, "no plan before it is asked for");
        EditPlan first = renamer.plan();
        Assert.assertNotNull(first);
        Assert.assertFalse(first.hasErrors(), first.problems().toString());
        Assert.assertSame(renamer.plan(), first, "the plan is built once for the stamp");
        Assert.assertEquals(renamer.plansBuilt(), 1, "one plan for the stamp");
        RenameReport checked = renamer.check();
        Assert.assertSame(renamer.plan(), first, "check() keeps the plan that was built");
        Assert.assertEquals(renamer.plansBuilt(), 1, "check() built no second plan");
        RenameReport applied = renamer.apply();
        Assert.assertEquals(renamer.plansBuilt(), 1, "apply() used the plan of check()");
        Assert.assertEquals(applied.renames(), checked.renames());
        Assert.assertNull(space.node("pkg/Foo"));

        // a new request against the new state builds a new plan
        renamer.renameClass("pkg/New", "pkg/Newer");
        EditPlan second = renamer.plan();
        Assert.assertNotSame(second, first);
        Assert.assertEquals(renamer.plansBuilt(), 2);
        Assert.assertFalse(second.hasErrors(), second.problems().toString());
    }

    // ---- the helpers ----

    /** Every class file of the space is written as it was, and none is marked as changed. */
    private static void assertNothingChanged(ClassSpace space, Map<String, byte[]> bytes) {
        Map<String, byte[]> now = RenameFixtures.bytesOfEveryClass(space);
        Assert.assertEquals(now.keySet(), bytes.keySet(), "the classes are named as they were");
        for (Map.Entry<String, byte[]> entry : bytes.entrySet()) {
            Assert.assertTrue(Arrays.equals(now.get(entry.getKey()), entry.getValue()),
                    entry.getKey() + " is written as it was");
        }
        for (var stored : space.entries()) {
            if (stored instanceof ClassFileEntry file) {
                Assert.assertFalse(file.isChanged(), file.binaryName() + " is not marked as changed");
            }
        }
    }
}
