package annotate4j.classfile.link;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/**
 * The state of every reference of a class space at one version stamp (plan task 3.5), in
 * a form that survives the linker: plain data, in a fixed order, so that the state before
 * a renaming and the state a new linker finds after it can be compared. The edit plan of
 * the renaming takes a snapshot, maps it through the renames it intends
 * ({@link #renamed(UnaryOperator, UnaryOperator)}), and expects the linker built after the
 * change to give exactly that: an untouched reference resolves to the same declaration,
 * a changed one to the renamed declaration, and a virtual invocation still selects the
 * same method for every run-time class of the space.
 *
 * @param versionStamp the stamp of the space the snapshot was taken at
 * @param resolutions  every member reference of every file, in every view that selects the file
 * @param selections   every virtual invocation of every file, in every view that selects the file
 * @param usages       every use of every member of the space
 * @author Eugene Savin
 */
public record LinkSnapshot(long versionStamp, List<ResolutionState> resolutions, List<SelectionState> selections,
                           List<UsageState> usages) {

    /**
     * The snapshot as the renaming intends it to be: the classes and the members mapped,
     * the files and the places the same. The member operator is given the key as the
     * snapshot holds it — physical for a declaration in one file of a multi-release class,
     * logical for the rest — and answers with the key that keeps the file.
     *
     * @param classNames what every binary name becomes
     * @param members    what the key of every member becomes — owner, name and descriptor
     * @return the expected state after the renaming
     */
    public LinkSnapshot renamed(UnaryOperator<String> classNames, UnaryOperator<MemberKey> members) {
        List<ResolutionState> renamedResolutions = new ArrayList<ResolutionState>();
        for (ResolutionState state : resolutions) {
            // the reference is a member too: its owner, its name and its descriptor are what the member becomes
            MemberKey reference = members.apply(MemberKey.of(state.owner(), state.name(), state.descriptor()));
            renamedResolutions.add(new ResolutionState(renamed(state.site(), classNames), state.runtime(), state.kind(),
                    reference.owner(), reference.name(), reference.descriptor(), state.status(),
                    renamed(state.targets(), classNames, members)));
        }
        List<SelectionState> renamedSelections = new ArrayList<SelectionState>();
        for (SelectionState state : selections) {
            TreeMap<String, List<MemberKey>> selected = new TreeMap<String, List<MemberKey>>();
            for (Map.Entry<String, List<MemberKey>> each : state.selected().entrySet()) {
                selected.put(classNames.apply(each.getKey()), renamed(each.getValue(), classNames, members));
            }
            renamedSelections.add(new SelectionState(renamed(state.site(), classNames), state.runtime(), state.mnemonic(),
                    state.resolved() == null ? null : renamed(List.of(state.resolved()), classNames, members).get(0),
                    Collections.unmodifiableSortedMap(selected)));
        }
        List<UsageState> renamedUsages = new ArrayList<UsageState>();
        for (UsageState state : usages) {
            renamedUsages.add(new UsageState(state.kind(), renamed(List.of(state.member()), classNames, members).get(0),
                    renamed(state.site(), classNames), state.runtime(),
                    state.runtimeClass() == null ? null : classNames.apply(state.runtimeClass())));
        }
        return new LinkSnapshot(versionStamp, List.copyOf(renamedResolutions), List.copyOf(renamedSelections),
                List.copyOf(renamedUsages));
    }

    /** The file of the place under the class it becomes; the position of the place is what it was. */
    private static SiteRef renamed(SiteRef site, UnaryOperator<String> classNames) {
        int at = site.entry().lastIndexOf('@');
        return new SiteRef(site.file(), classNames.apply(site.entry().substring(0, at)) + site.entry().substring(at), site.site());
    }

    /** The declarations under the member they become; the file that declares them is what the operator keeps. */
    private static List<MemberKey> renamed(List<MemberKey> keys, UnaryOperator<String> classNames, UnaryOperator<MemberKey> members) {
        List<MemberKey> renamedKeys = new ArrayList<MemberKey>();
        for (MemberKey key : keys) {
            renamedKeys.add(members.apply(key));
        }
        return List.copyOf(renamedKeys);
    }
}
