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
import annotate4j.classfile.structure.Field;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
        ClassFileEntry entry = a.entry();
        // the descriptor of the field b is shared with the references to the methods of q/B; the plan forgets to
        // change it in place: the references would name the new class with the old descriptor
        int descriptor = -1;
        for (Field field : entry.classFile().getFieldList()) {
            if ("b".equals(EditPlan.text(entry.classFile().getConstantPoolList(), field.getNameIndex() & 0xFFFF))) {
                descriptor = field.getDescriptorIndex() & 0xFFFF;
            }
        }
        Assert.assertTrue(descriptor > 0);
        Assert.assertNotNull(a.textsInPlace().remove(descriptor), "the plan changed the descriptor in place");

        List<RenameProblem> found = plan.rehearse();

        Assert.assertFalse(found.isEmpty(), "the final state is not the expected one");
        for (RenameProblem problem : found) {
            Assert.assertTrue(problem.code().equals(RenameProblem.RESOLUTION_CHANGED)
                    || problem.code().equals(RenameProblem.AMBIGUOUS_RESOLUTION), problem.toString());
            Assert.assertTrue(problem.location().startsWith("p/A@"), problem.location());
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
