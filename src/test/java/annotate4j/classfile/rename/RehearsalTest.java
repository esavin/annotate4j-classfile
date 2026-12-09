package annotate4j.classfile.rename;

import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.ResolutionState;
import annotate4j.classfile.link.SelectionState;
import annotate4j.classfile.link.SiteRef;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The rehearsal of the final state (plan task 5.4; section 4.4.6 of the plan): before
 * the first model of the space is changed, the plan is applied to copies of the files it
 * changes, the copies are linked with the other files, and the state of every reference
 * in that final state is compared with the state the renaming expects — an untouched
 * reference resolves to the same declaration, a changed one to the renamed one, and a
 * virtual invocation selects the same method for every run-time class. A difference is
 * {@code E-RESOLUTION-CHANGED}, {@code E-AMBIGUOUS-RESOLUTION} or
 * {@code E-SELECTION-CHANGED} at the place.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RehearsalTest {

    @Test
    public void testTheFinalStateOfARenamingIsWhatTheRenamingExpects() throws Exception {
        ClassSpace space = RenameFixtures.space(EditPlanTest.TYPED, "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("q/B", "r/New");
        EditPlan plan = renamer.plan();

        Assert.assertFalse(plan.hasErrors(), plan.problems().toString());
        Assert.assertTrue(plan.rehearse().isEmpty(), "the final state is the expected one: " + plan.rehearse());
        Assert.assertFalse(RenameFixtures.entry(space, "q/B").isChanged(), "the rehearsal changes no model of the space");
        Assert.assertNotNull(space.node("q/B"));
        Assert.assertEquals(space.versionStamp(), 1, "and not the stamp of the space");

        // what the plan expects is what a new linker finds after the application
        Linker before = space.linker();
        LinkSnapshot expected = plan.expectedState();
        renamer.apply();
        LinkSnapshot found = space.linker().snapshot();
        Assert.assertEquals(sorted(found.resolutions()), sorted(expected.resolutions()));
        Assert.assertEquals(sorted(found.selections()), sorted(expected.selections()));
        Assert.assertEquals(sorted(found.usages()), sorted(expected.usages()));
    }

    @Test
    public void testAChangeThePlanDoesNotMakeTurnsThePostLinkOracleRed() throws Exception {
        ClassSpace space = RenameFixtures.space(EditPlanTest.TYPED, "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("q/B", "r/New");
        EditPlan plan = renamer.plan();
        FilePlan a = planOf(plan, "p/A");
        // the entry that names q/B in the pool of p/A is read by the class entry the references to the methods of q/B
        // name: the plan forgets to change it in place, and the references would name a class that is not there
        Integer name = null;
        for (Map.Entry<Integer, String> text : a.textsInPlace().entrySet()) {
            if (text.getValue().equals("r/New")) {
                name = text.getKey();
            }
        }
        Assert.assertNotNull(name, "the plan changes the name of the class in place: " + a.textsInPlace());
        a.textsInPlace().remove(name);

        List<RenameProblem> found = plan.rehearse();

        Assert.assertFalse(found.isEmpty(), "the final state is not the expected one");
        for (RenameProblem problem : found) {
            Assert.assertTrue(problem.code().equals(RenameProblem.RESOLUTION_CHANGED)
                    || problem.code().equals(RenameProblem.AMBIGUOUS_RESOLUTION), problem.toString());
            Assert.assertTrue(problem.location().startsWith("p/A@"), problem.location());
        }
    }

    @Test
    public void testAReferenceThePlanForgetsToRenameTurnsThePostLinkOracleRed() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();
                        }
                        """,
                "p/One.java", """
                        package p;

                        public class One implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public void go(p.Task task) {
                                task.run();
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Task", "run", "()V", "execute");
        EditPlan plan = renamer.plan();
        // the plan forgets the change of one reference: the reference of Use keeps the old name, and the
        // interface method of the family is renamed — the reference would name a member that is not there.
        // The name of the reference is changed in place when its entry reads the name of the member and
        // nothing else, and the site is redirected when the entry is shared
        FilePlan use = planOf(plan, "p/Use");
        boolean dropped = false;
        Integer name = null;
        for (Map.Entry<Integer, String> text : use.textsInPlace().entrySet()) {
            if (text.getValue().equals("execute")) {
                name = text.getKey();
            }
        }
        if (name != null) {
            use.textsInPlace().remove(name);
            dropped = true;
        } else {
            for (int position = 0; position < 2000 && !dropped; position++) {
                dropped = use.dropRedirection(position);
            }
        }
        Assert.assertTrue(dropped, "the plan changes the name of the reference of the file that uses the member");

        List<RenameProblem> found = plan.rehearse();

        Assert.assertFalse(found.isEmpty(), "the final state is not the expected one");
        for (RenameProblem problem : found) {
            Assert.assertTrue(problem.code().equals(RenameProblem.RESOLUTION_CHANGED)
                    || problem.code().equals(RenameProblem.AMBIGUOUS_RESOLUTION)
                    || problem.code().equals(RenameProblem.SELECTION_CHANGED), problem.toString());
        }
    }

    @Test
    public void testADifferenceIsNamedByItsKind() throws Exception {
        ClassSpace space = RenameFixtures.space(EditPlanTest.TYPED, "--release", "8");
        Linker linker = space.linker();
        LinkSnapshot snapshot = linker.snapshot();
        Assert.assertFalse(snapshot.resolutions().isEmpty());
        ResolutionState first = snapshot.resolutions().get(0);
        MemberKey one = first.targets().isEmpty() ? MemberKey.of("x/Y", "m", "()V") : first.targets().get(0);
        MemberKey other = MemberKey.of("x/Z", "m", "()V");

        // a reference that resolved to one declaration resolves to another
        LinkSnapshot expected = new LinkSnapshot(0, List.of(new ResolutionState(first.site(), 0, first.kind(), first.owner(),
                first.name(), first.descriptor(), Resolution.Status.RESOLVED, List.of(one))), List.of(), List.of());
        LinkSnapshot actual = new LinkSnapshot(0, List.of(new ResolutionState(first.site(), 0, first.kind(), first.owner(),
                first.name(), first.descriptor(), Resolution.Status.RESOLVED, List.of(other))), List.of(), List.of());
        List<RenameProblem> resolution = Rehearsal.differences(linker, expected, actual);
        Assert.assertEquals(RenameFixtures.codes(resolution), List.of(RenameProblem.RESOLUTION_CHANGED), resolution.toString());
        Assert.assertEquals(resolution.get(0).location(), linker.address(first.site()));

        // a candidate set loses a candidate
        LinkSnapshot candidates = new LinkSnapshot(0, List.of(new ResolutionState(first.site(), 0, first.kind(), first.owner(),
                first.name(), first.descriptor(), Resolution.Status.CANDIDATES, List.of(one, other))), List.of(), List.of());
        List<RenameProblem> ambiguous = Rehearsal.differences(linker, candidates, actual);
        Assert.assertEquals(RenameFixtures.codes(ambiguous), List.of(RenameProblem.AMBIGUOUS_RESOLUTION), ambiguous.toString());

        // a virtual invocation selects another method on a run-time class
        TreeMap<String, List<MemberKey>> selected = new TreeMap<String, List<MemberKey>>();
        selected.put("p/A", List.of(one));
        TreeMap<String, List<MemberKey>> otherSelected = new TreeMap<String, List<MemberKey>>();
        otherSelected.put("p/A", List.of(other));
        LinkSnapshot selection = new LinkSnapshot(0, List.of(), List.of(new SelectionState(first.site(), 0, "invokevirtual", one,
                Collections.unmodifiableSortedMap(selected))), List.of());
        LinkSnapshot otherSelection = new LinkSnapshot(0, List.of(), List.of(new SelectionState(first.site(), 0, "invokevirtual", one,
                Collections.unmodifiableSortedMap(otherSelected))), List.of());
        List<RenameProblem> changed = Rehearsal.differences(linker, selection, otherSelection);
        Assert.assertEquals(RenameFixtures.codes(changed), List.of(RenameProblem.SELECTION_CHANGED), changed.toString());
        Assert.assertTrue(changed.get(0).message().contains("p/A"), changed.get(0).message());
    }

    private static FilePlan planOf(EditPlan plan, String className) {
        for (FilePlan file : plan.files()) {
            if (file.entry().binaryName().equals(className)) {
                return file;
            }
        }
        throw new AssertionError("the plan does not change " + className);
    }

    private static <T extends Comparable<T>> List<T> sorted(List<T> states) {
        List<T> sorted = new ArrayList<T>(states);
        Collections.sort(sorted);
        return sorted;
    }
}
