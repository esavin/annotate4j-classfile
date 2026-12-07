package annotate4j.classfile.link;

import java.util.List;
import java.util.SortedMap;

/**
 * The state of one virtual invocation in one runtime view, in a form that can be compared
 * with the state of another linker (plan task 3.5): the method the reference resolved to
 * and the method every run-time class of the space selects.
 *
 * @param site      the place of the invocation: the operand of the instruction
 * @param runtime   the runtime of the view, 0 for the base view
 * @param mnemonic  {@code invokevirtual} or {@code invokeinterface}
 * @param resolved  the method the reference resolved to, or {@code null} when it did not
 * @param selected  the method each run-time class selects, by binary name: one, none or several
 * @author Eugene Savin
 */
public record SelectionState(SiteRef site, int runtime, String mnemonic, MemberKey resolved,
                             SortedMap<String, List<MemberKey>> selected) implements Comparable<SelectionState> {

    /** The order of the snapshot: the file in the space, the view, the site of the file. */
    @Override
    public int compareTo(SelectionState other) {
        int compared = Integer.compare(site.file(), other.site.file());
        if (compared == 0) {
            compared = Integer.compare(runtime, other.runtime);
        }
        return compared != 0 ? compared : Integer.compare(site.site(), other.site.site());
    }
}
