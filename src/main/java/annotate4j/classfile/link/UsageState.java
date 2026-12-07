package annotate4j.classfile.link;

/**
 * One use of a member in the post-link snapshot (plan task 3.5), in a form that can be
 * compared with the use another linker finds: the kind of the use, the physical key of
 * the member — with the identity of the multi-release file — and the coordinates of the
 * place, whose address the linker gives.
 *
 * @param kind         how the place uses the member
 * @param member       the physical key of the member
 * @param site         the coordinates of the place
 * @param runtime      the runtime of the view the use was decided in, or -1 for a fact of the file
 * @param runtimeClass for a selection, the binary name of the run-time class; {@code null} otherwise
 * @author Eugene Savin
 */
public record UsageState(UsageKind kind, MemberKey member, SiteRef site, int runtime, String runtimeClass)
        implements Comparable<UsageState> {

    @Override
    public int compareTo(UsageState other) {
        throw new UnsupportedOperationException("UsageState comes with plan task 3.5");
    }
}
