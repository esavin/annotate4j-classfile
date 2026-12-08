package annotate4j.classfile.rename;

import annotate4j.classfile.link.ExternalDeclarationProvider;
import annotate4j.classfile.space.ClassSpace;

/**
 * The renaming mechanism (section 4.6 of the plan): one object holds a set of requests
 * made against one state of a {@link ClassSpace}; {@link #check()} says what the set
 * would do and what it finds wrong, and changes nothing; {@link #apply()} makes the
 * renaming, all of it or nothing.
 * <pre>
 * Renamer renamer = new Renamer(space, RenameOptions.defaults());
 * renamer.renameClass("com/x/Foo", "a");                           // binary names (§4.2.1)
 * renamer.renamePackage("com/x", "p");
 * RenameReport report = renamer.check();                           // nothing changes
 * if (!report.hasErrors()) {
 *     report = renamer.apply();                                    // all or nothing
 * }
 * </pre>
 * <p>
 * <b>The requests are made against the space as it was.</b> Every name a request spells
 * is resolved against the state of the space at the version stamp of the first request:
 * the transformations do not cascade — a request {@code A → B} is never applied to the
 * result of a request {@code B → C} —, and a name that is taken in that state stays
 * taken for every request, even when its owner is renamed too. When the space changes
 * by another hand between a request and {@code check()} or {@code apply()}, the two
 * refuse with an {@code IllegalStateException}: the requests were made against a state
 * that is no more. A successful {@code apply()} consumes the requests; an unsuccessful
 * one leaves them, the space and its stamp as they were.
 * <p>
 * <b>All or nothing.</b> The plan of the set — every text, every index, every new entry
 * of every constant pool, the paths of the output — is built and checked before the
 * first byte is changed; the application only performs what was checked, and a failure
 * on the way takes every change back. The models are not copied and not swapped: the
 * objects of the models keep their identity.
 *
 * @author Eugene Savin
 */
public final class Renamer {

    /**
     * The renamer of a space: the classes the space does not hold are read from the
     * platform of the running virtual machine.
     *
     * @param space   the class space
     * @param options the options
     */
    public Renamer(ClassSpace space, RenameOptions options) {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /**
     * The renamer of a space with the classes outside the space read from the given
     * provider; the tests give a deterministic provider.
     *
     * @param space     the class space
     * @param options   the options
     * @param externals where the classes the space does not hold are read
     */
    public Renamer(ClassSpace space, RenameOptions options, ExternalDeclarationProvider externals) {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /**
     * Requests that a class is renamed: every file of the class — the base file and the
     * files of the multi-release versions — and every place its name is written.
     *
     * @param oldName the binary name of a class of the space
     * @param newName the new binary name
     * @return this renamer
     */
    public Renamer renameClass(String oldName, String newName) {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /**
     * Requests that a package is renamed: every class of the package, and of its
     * subpackages, is renamed into the new package.
     *
     * @param oldPackage the package, the prefix of the binary names of its classes
     * @param newPackage the new package
     * @return this renamer
     */
    public Renamer renamePackage(String oldPackage, String newPackage) {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /**
     * What the requests would do and what is wrong with them; nothing is changed. The
     * plan of the requests is built once for the version stamp of the space and used
     * again by {@link #apply()} and by the next {@code check()} at the same stamp.
     *
     * @return the report of the requests
     */
    public RenameReport check() {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /**
     * Makes the renaming — everything the requests ask, or nothing. Called without a
     * {@link #check()} before, it builds the plan itself; a set with an error changes
     * nothing and its report says why.
     *
     * @return the report of the applied set
     */
    public RenameReport apply() {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /** The plan of the requests for the current stamp, built when it is asked for the first time; the tests look at it. */
    EditPlan plan() {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }

    /** How many plans this renamer built; the tests check that a plan is built once per stamp. */
    int plansBuilt() {
        throw new UnsupportedOperationException("Renamer comes with plan task 5.1");
    }
}
