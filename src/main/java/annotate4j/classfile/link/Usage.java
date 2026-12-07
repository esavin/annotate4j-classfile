package annotate4j.classfile.link;

/**
 * One use of a member of the class space (plan task 3.5): how it is used, where, and —
 * for a use the rules of the specification decide — in which runtime view, and for a
 * selection on which run-time class.
 *
 * @param kind         how the place uses the member
 * @param member       the physical key of the member: the declaration in the file
 * @param site         the place: the field that holds the reference, or the operand of the instruction
 * @param view         the view the use was decided in, or {@code null} for a fact of the file
 * @param runtimeClass for a selection, the binary name of the run-time class that selects the member; {@code null} otherwise
 * @author Eugene Savin
 */
public record Usage(UsageKind kind, MemberKey member, ReferenceSite site, RuntimeView view, String runtimeClass) {

    /**
     * Where the use is: the address of the place in the file.
     *
     * @return the location of the site
     */
    public String location() {
        return site.location();
    }

    @Override
    public String toString() {
        return kind + " of " + member + (view == null ? "" : " in " + view.name())
                + (runtimeClass == null ? "" : " on " + runtimeClass) + " at " + location();
    }
}
