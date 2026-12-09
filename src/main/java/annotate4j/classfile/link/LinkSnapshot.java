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
     * the files and the places the same. The mapping is asked of the key of every member
     * of the snapshot — a declaration by its key, the reference of a resolution by its
     * place and its view — and answers with the key that keeps the file.
     *
     * @param classNames what every binary name becomes
     * @param members    what the key of every member becomes — owner, name and descriptor
     * @return the expected state after the renaming
     */
    public LinkSnapshot renamed(UnaryOperator<String> classNames, UnaryOperator<MemberKey> members) {
        return renamed(classNames, (key, site, runtime) -> members.apply(key));
    }

    /**
     * The snapshot as the renaming intends it to be, with a mapping that may answer
     * differently for the resolutions of the views of a multi-release jar.
     *
     * @param classNames what every binary name becomes
     * @param members    what the key of every member becomes, with the place and the view
     * @return the expected state after the renaming
     */
    public LinkSnapshot renamed(UnaryOperator<String> classNames, MemberMapping members) {
        List<ResolutionState> renamedResolutions = new ArrayList<ResolutionState>();
        for (ResolutionState state : resolutions) {
            // the reference is a member too: its owner, its name and its descriptor are what the member becomes
            SiteRef site = renamed(state.site(), classNames);
            MemberKey reference = members.mapReference(MemberKey.of(state.owner(), state.name(), state.descriptor()),
                    state.site(), state.runtime());
            renamedResolutions.add(new ResolutionState(site, state.runtime(), state.kind(),
                    reference.owner(), reference.name(), reference.descriptor(), state.status(),
                    renamed(state.targets(), classNames, members, state.site(), state.runtime())));
        }
        List<SelectionState> renamedSelections = new ArrayList<SelectionState>();
        for (SelectionState state : selections) {
            TreeMap<String, List<MemberKey>> selected = new TreeMap<String, List<MemberKey>>();
            for (Map.Entry<String, List<MemberKey>> each : state.selected().entrySet()) {
                selected.put(classNames.apply(each.getKey()),
                        renamed(each.getValue(), classNames, members, state.site(), state.runtime()));
            }
            renamedSelections.add(new SelectionState(renamed(state.site(), classNames), state.runtime(), state.mnemonic(),
                    state.resolved() == null ? null
                            : renamed(List.of(state.resolved()), classNames, members, state.site(), state.runtime()).get(0),
                    Collections.unmodifiableSortedMap(selected)));
        }
        List<UsageState> renamedUsages = new ArrayList<UsageState>();
        for (UsageState state : usages) {
            renamedUsages.add(new UsageState(state.kind(),
                    renamed(List.of(state.member()), classNames, members, state.site(), state.runtime()).get(0),
                    renamed(state.site(), classNames), state.runtime(),
                    state.runtimeClass() == null ? null : classNames.apply(state.runtimeClass())));
        }
        return new LinkSnapshot(versionStamp, List.copyOf(renamedResolutions), List.copyOf(renamedSelections),
                List.copyOf(renamedUsages));
    }

    /** What the key of every member of a snapshot becomes, with the place and the view the state was taken at. */
    public interface MemberMapping {

        /**
         * The key a member becomes: a declaration by its key, a member of a use by its key.
         *
         * @param key     the key the snapshot holds
         * @param site    the place the state was taken at
         * @param runtime the runtime of the view the state was taken in, or -1 for a fact of a file
         * @return the key after the renaming
         */
        MemberKey map(MemberKey key, SiteRef site, int runtime);

        /**
         * The key the symbolic member a reference names becomes: a reference the views of
         * a multi-release jar resolve differently may take another name in another view.
         *
         * @param symbolic the key the reference spells: {@code owner#name:descriptor}
         * @param site     the place of the reference
         * @param runtime  the runtime of the view the resolution was made in
         * @return the key after the renaming
         */
        default MemberKey mapReference(MemberKey symbolic, SiteRef site, int runtime) {
            return map(symbolic, site, runtime);
        }
    }

    /** The file of the place under the class it becomes; the position of the place is what it was. */
    private static SiteRef renamed(SiteRef site, UnaryOperator<String> classNames) {
        int at = site.entry().lastIndexOf('@');
        return new SiteRef(site.file(), classNames.apply(site.entry().substring(0, at)) + site.entry().substring(at), site.site());
    }

    /** The declarations under the member they become; the file that declares them is what the mapping keeps. */
    private static List<MemberKey> renamed(List<MemberKey> keys, UnaryOperator<String> classNames,
                                           MemberMapping members, SiteRef site, int runtime) {
        List<MemberKey> renamedKeys = new ArrayList<MemberKey>();
        for (MemberKey key : keys) {
            renamedKeys.add(members.map(key, site, runtime));
        }
        return List.copyOf(renamedKeys);
    }
}
