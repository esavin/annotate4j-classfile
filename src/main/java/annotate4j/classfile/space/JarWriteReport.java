package annotate4j.classfile.space;

import java.util.ArrayList;
import java.util.List;

/**
 * What writing a {@link ClassSpace} to a jar found worth reporting. A problem is a warning
 * — the jar was written; it is something the writer did not carry over or something the
 * output jar does not say about itself. Each has a code that starts with {@code W-}, a
 * message and a location: the path of the entry it is about.
 *
 * @author Eugene Savin
 */
public final class JarWriteReport {

    /** The entries of a signature that were not carried over because a class file changed or was added. */
    public static final String SIGNATURES_REMOVED = "W-SIGNATURES-REMOVED";

    /** The output holds versioned entries of a multi-release layout, but its manifest does not say {@code Multi-Release: true}. */
    public static final String MULTI_RELEASE_MANIFEST = "W-MR-MANIFEST";

    /** The code of a problem: {@code W-SIGNATURES-REMOVED}, ... */
    private final List<Problem> problems;

    JarWriteReport(List<Problem> problems) {
        this.problems = List.copyOf(new ArrayList<Problem>(problems));
    }

    /**
     * Every problem of the write, in the order of the entries it is about.
     *
     * @return the problems; empty when there are none
     */
    public List<Problem> problems() {
        return problems;
    }

    /**
     * The paths of the entries of a signature the writer did not carry over.
     *
     * @return the paths of the removed signature files
     */
    public List<String> removedSignatures() {
        List<String> removed = new ArrayList<String>();
        for (Problem problem : problems) {
            if (problem.code().equals(SIGNATURES_REMOVED)) {
                removed.add(problem.location());
            }
        }
        return removed;
    }

    @Override
    public String toString() {
        return problems.isEmpty() ? "no problems" : String.join("\n", problems.stream().map(Problem::toString).toList());
    }

    /**
     * One finding of the writer.
     *
     * @param code     the code of the finding, {@code "W-SIGNATURES-REMOVED"}
     * @param message  what the writer did or did not do
     * @param location the path of the entry the finding is about
     */
    public record Problem(String code, String message, String location) {
    }
}
