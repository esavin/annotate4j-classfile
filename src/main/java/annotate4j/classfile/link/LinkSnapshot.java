package annotate4j.classfile.link;

import java.util.List;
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
     * the files and the places the same.
     *
     * @param classNames what every binary name becomes
     * @param members    what the key of every member becomes — owner, name and descriptor
     * @return the expected state after the renaming
     */
    public LinkSnapshot renamed(UnaryOperator<String> classNames, UnaryOperator<MemberKey> members) {
        throw new UnsupportedOperationException("LinkSnapshot comes with plan task 3.5");
    }
}
