package annotate4j.classfile.rename;

import java.util.ArrayList;
import java.util.List;

/**
 * What a renaming reports: the problems found for a set of requests, and what the set
 * renames. An {@code ERROR} blocks the application of the whole set — nothing is
 * changed —; a {@code WARNING} does not. The renames list every renaming the set makes,
 * including those no request named, in a fixed order: the classes in the order of the
 * nodes of the space, then the members and the strings in the order of the files.
 *
 * @author Eugene Savin
 */
public final class RenameReport {

    private final List<RenameProblem> problems;
    private final List<RenameChange> renames;

    RenameReport(List<RenameProblem> problems, List<RenameChange> renames) {
        this.problems = List.copyOf(problems);
        this.renames = List.copyOf(renames);
    }

    /** The empty report of a set without requests. */
    static RenameReport empty() {
        return new RenameReport(List.of(), List.of());
    }

    /**
     * The problems of the set of requests, in the order of the space and of the sites of
     * a file; the problems of the requests themselves come first.
     *
     * @return the problems; empty when there are none
     */
    public List<RenameProblem> problems() {
        return problems;
    }

    /**
     * What the set renames.
     *
     * @return the renames; empty when nothing is renamed
     */
    public List<RenameChange> renames() {
        return renames;
    }

    /**
     * Whether an error blocks the set: {@code apply()} changes nothing then.
     *
     * @return {@code true} when there is at least one error
     */
    public boolean hasErrors() {
        for (RenameProblem problem : problems) {
            if (problem.isError()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the set has a warning.
     *
     * @return {@code true} when there is at least one warning
     */
    public boolean hasWarnings() {
        for (RenameProblem problem : problems) {
            if (!problem.isError()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The problems of the report with a code.
     *
     * @param code the code of the problems
     * @return the problems with the code, in the order of the report
     */
    public List<RenameProblem> problems(String code) {
        List<RenameProblem> found = new ArrayList<RenameProblem>();
        for (RenameProblem problem : problems) {
            if (problem.code().equals(code)) {
                found.add(problem);
            }
        }
        return found;
    }

    @Override
    public String toString() {
        return (problems.isEmpty() ? "no problems" : String.join("\n", problems.stream().map(RenameProblem::toString).toList()))
                + "; " + renames.size() + " rename" + (renames.size() == 1 ? "" : "s");
    }
}
