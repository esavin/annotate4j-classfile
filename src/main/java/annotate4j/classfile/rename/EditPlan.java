package annotate4j.classfile.rename;

import java.util.List;

/**
 * The plan of a set of requests (section 4.6 of the plan): the final names, the change
 * of every site, the new entries of every pool with their final texts, the expected state
 * of the references after the renaming, and the report. Built before the first mutation
 * and applied as it is.
 *
 * @author Eugene Savin
 */
final class EditPlan {

    EditPlan() {
    }

    boolean hasErrors() {
        throw new UnsupportedOperationException("EditPlan comes with plan task 5.1");
    }

    List<RenameProblem> problems() {
        throw new UnsupportedOperationException("EditPlan comes with plan task 5.1");
    }
}
