package annotate4j.classfile.rename;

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

    RenameReport() {
    }

    /**
     * The problems of the set of requests, in the order of the space and of the sites of
     * a file; the problems of the requests themselves come first.
     *
     * @return the problems; empty when there are none
     */
    public List<RenameProblem> problems() {
        throw new UnsupportedOperationException("RenameReport comes with plan task 5.1");
    }

    /**
     * What the set renames.
     *
     * @return the renames; empty when nothing is renamed
     */
    public List<RenameChange> renames() {
        throw new UnsupportedOperationException("RenameReport comes with plan task 5.1");
    }

    /**
     * Whether an error blocks the set: {@code apply()} changes nothing then.
     *
     * @return {@code true} when there is at least one error
     */
    public boolean hasErrors() {
        throw new UnsupportedOperationException("RenameReport comes with plan task 5.1");
    }

    /**
     * Whether the set has a warning.
     *
     * @return {@code true} when there is at least one warning
     */
    public boolean hasWarnings() {
        throw new UnsupportedOperationException("RenameReport comes with plan task 5.1");
    }
}
