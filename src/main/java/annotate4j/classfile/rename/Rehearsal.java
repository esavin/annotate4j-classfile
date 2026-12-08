package annotate4j.classfile.rename;

import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LinkSnapshot;

import java.util.List;

/**
 * The rehearsal of the final state (section 4.4.6 of the plan).
 *
 * @author Eugene Savin
 */
final class Rehearsal {

    private Rehearsal() {
    }

    /** The differences between two states of the references. */
    static List<RenameProblem> differences(Linker linker, LinkSnapshot expected, LinkSnapshot actual) {
        throw new UnsupportedOperationException("Rehearsal comes with plan task 5.4");
    }
}
