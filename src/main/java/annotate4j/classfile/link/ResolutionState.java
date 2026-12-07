package annotate4j.classfile.link;

import java.util.List;

/**
 * The state of one member reference in one runtime view, in a form that can be compared
 * with the state of another linker (plan task 3.5): what the reference names, where it
 * stands, and what the rules of the specification made of it.
 *
 * @param site       the place of the reference: its {@code name_and_type_index} site
 * @param runtime    the runtime of the view, 0 for the base view
 * @param kind       the kind of the reference
 * @param owner      the binary name of the class the reference names
 * @param name       the name of the member
 * @param descriptor the descriptor of the member
 * @param status     the outcome of the lookup
 * @param targets    the declarations the rules found, physical keys inside the space
 * @author Eugene Savin
 */
public record ResolutionState(SiteRef site, int runtime, RefKind kind, String owner, String name, String descriptor,
                              Resolution.Status status, List<MemberKey> targets) implements Comparable<ResolutionState> {

    /** The order of the snapshot: the file in the space, the view, the site of the file. */
    @Override
    public int compareTo(ResolutionState other) {
        int compared = Integer.compare(site.file(), other.site.file());
        if (compared == 0) {
            compared = Integer.compare(runtime, other.runtime);
        }
        return compared != 0 ? compared : Integer.compare(site.site(), other.site.site());
    }
}
