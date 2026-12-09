package annotate4j.classfile.rename;

import annotate4j.classfile.link.ExternalDeclarationProvider;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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
 * is resolved against the state of the space at the version stamp of the first request of
 * the set: the transformations do not cascade — a request {@code A → B} is never applied
 * to the result of a request {@code B → C} —, and a name that is taken in that state
 * stays taken for every request, even when its owner is renamed too. When the space
 * changes by another hand between a request and {@code check()} or {@code apply()}, the
 * two refuse with an {@code IllegalStateException}: the requests were made against a
 * state that is no more, and belong to a new {@code Renamer}. A successful
 * {@code apply()} consumes the requests, and the renamer takes the next ones against the
 * new state; an unsuccessful one leaves the requests, the space and its stamp as they
 * were.
 * <p>
 * <b>All or nothing.</b> The plan of the set — every text, every site, every entry every
 * pool gains, the paths of the output — is built and checked before the first byte is
 * changed; the application only performs what was checked, through the pool editor of
 * every file, and a failure on the way takes every change of every file back, in the
 * inverse order of their making. The models are not copied and not swapped: the objects
 * of the models keep their identity. Only when every file is changed are the entries
 * marked as changed and the nodes renamed, so a failed application leaves the stamp of
 * the space and the flag of every entry as they were.
 *
 * @author Eugene Savin
 */
public final class Renamer {

    /**
     * The seam of the tests: what happens after the plan was applied to a class file.
     * The tests inject a failure with it to see the changes of the files before it taken
     * back.
     */
    interface Hook {

        /** Called after the plan was applied to a class file of the space. */
        default void afterFile(ClassFileEntry entry) {
        }
    }

    private final ClassSpace space;
    private final RenameOptions options;
    /** Where the classes outside the space are read; {@code null} for the platform of the running virtual machine. */
    private final ExternalDeclarationProvider externals;
    private final List<Request> requests = new ArrayList<Request>();
    /** The version stamp of the space the requests were made against; {@code null} while there is no request. */
    private Long stamp;
    /** The plan of the requests for the stamp; built once and used again at the same stamp. */
    private EditPlan plan;
    private int plansBuilt;
    /** The linker of the stamp when the provider of the external declarations is given. */
    private Linker own;
    private Hook hook = new Hook() {
    };

    /**
     * The renamer of a space: the classes the space does not hold are read from the
     * platform of the running virtual machine.
     *
     * @param space   the class space
     * @param options the options
     */
    public Renamer(ClassSpace space, RenameOptions options) {
        this(space, options, null);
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
        this.space = Objects.requireNonNull(space, "space");
        this.options = Objects.requireNonNull(options, "options");
        this.externals = externals;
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
        Objects.requireNonNull(oldName, "oldName");
        Objects.requireNonNull(newName, "newName");
        if (oldName.equals(newName)) {
            return this;            // a request that changes nothing is not a request
        }
        add(new ClassRequest(oldName, newName));
        return this;
    }

    /**
     * Requests that a package is renamed: every class of the package, and of every
     * package below it, gets the new package in the place of the old one.
     *
     * @param oldPackage the package, the prefix of the binary names of its classes
     * @param newPackage the new package
     * @return this renamer
     */
    public Renamer renamePackage(String oldPackage, String newPackage) {
        Objects.requireNonNull(oldPackage, "oldPackage");
        Objects.requireNonNull(newPackage, "newPackage");
        if (oldPackage.equals(newPackage)) {
            return this;
        }
        add(new PackageRequest(oldPackage, newPackage));
        return this;
    }

    /**
     * Requests that a method is renamed: the declaration of the method, and every place a
     * reference to it or a selection of it is written. A non-private instance method is
     * renamed with the whole family the override and the selection of the specification
     * tie it to; a static or a private method is renamed alone.
     *
     * @param owner      the binary name of the class or the interface
     * @param name       the name of the method
     * @param descriptor the descriptor of the method
     * @param newName    the new name of the method
     * @return this renamer
     */
    public Renamer renameMethod(String owner, String name, String descriptor, String newName) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(newName, "newName");
        if (name.equals(newName)) {
            return this;            // a request that changes nothing is not a request
        }
        add(new MethodRequest(owner, name, descriptor, newName, MemberKey.LOGICAL));
        return this;
    }

    /**
     * Requests that one declaration of a method of a multi-release class is renamed: the
     * one in the file given — the base file, or the file of a version. Only a static or a
     * private method is addressed this way: a member a virtual machine looks up in
     * a hierarchy is renamed by the logical request.
     *
     * @param entry      the file of the class that declares the method
     * @param name       the name of the method
     * @param descriptor the descriptor of the method
     * @param newName    the new name of the method
     * @return this renamer
     */
    public Renamer renameMethod(annotate4j.classfile.space.ClassFileEntry entry, String name, String descriptor,
                                String newName) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(newName, "newName");
        if (name.equals(newName)) {
            return this;
        }
        add(new MethodRequest(entry.binaryName(), name, descriptor, newName, entry.version()));
        return this;
    }

    /**
     * Requests that a field is renamed: its declaration, and every place a reference that
     * resolves to it is written. Fields are not overridden but shadowed, so the request is
     * for one version-aware declaration.
     *
     * @param owner      the binary name of the class
     * @param name       the name of the field
     * @param descriptor the descriptor of the field
     * @param newName    the new name of the field
     * @return this renamer
     */
    public Renamer renameField(String owner, String name, String descriptor, String newName) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(newName, "newName");
        if (name.equals(newName)) {
            return this;
        }
        add(new FieldRequest(owner, name, descriptor, newName, MemberKey.LOGICAL));
        return this;
    }

    /**
     * Requests that one declaration of a field of a multi-release class is renamed: the
     * one in the file given.
     *
     * @param entry      the file of the class that declares the field
     * @param name       the name of the field
     * @param descriptor the descriptor of the field
     * @param newName    the new name of the field
     * @return this renamer
     */
    public Renamer renameField(annotate4j.classfile.space.ClassFileEntry entry, String name, String descriptor,
                               String newName) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(newName, "newName");
        if (name.equals(newName)) {
            return this;
        }
        add(new FieldRequest(entry.binaryName(), name, descriptor, newName, entry.version()));
        return this;
    }

    /**
     * Requests that a component of a record is renamed: its backing field, its accessor,
     * the row of the {@code Record} attribute, the parameter of the canonical constructor,
     * the method handles of the {@code ObjectMethods} bootstrap and the list of the names
     * of the components it reads.
     *
     * @param owner      the binary name of the record
     * @param name       the name of the component
     * @param descriptor the type of the component, as a field descriptor
     * @param newName    the new name of the component
     * @return this renamer
     */
    public Renamer renameRecordComponent(String owner, String name, String descriptor, String newName) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(newName, "newName");
        if (name.equals(newName)) {
            return this;
        }
        add(new RecordComponentRequest(owner, name, descriptor, newName));
        return this;
    }

    /**
     * What the requests would do and what is wrong with them; nothing is changed. The
     * plan of the requests is built once for the version stamp of the space and used
     * again by {@link #apply()} and by the next {@code check()} at the same stamp.
     *
     * @return the report of the requests
     * @throws IllegalStateException when the space changed since the requests were made
     */
    public RenameReport check() {
        if (stamp == null) {
            return RenameReport.empty();
        }
        return plan().report();
    }

    /**
     * Makes the renaming — everything the requests ask, or nothing. Called without a
     * {@link #check()} before, it builds the plan itself; a set with an error changes
     * nothing and its report says why.
     *
     * @return the report of the set
     * @throws IllegalStateException when the space changed since the requests were made
     */
    public RenameReport apply() {
        if (stamp == null) {
            return RenameReport.empty();
        }
        EditPlan current = plan();
        if (current.hasErrors()) {
            return current.report();        // the requests stay for the analysis
        }
        Linker linker = linker();
        List<PoolEditor> editors = new ArrayList<PoolEditor>(current.files().size());
        try {
            for (FilePlan file : current.files()) {
                PoolEditor editor = new PoolEditor(file.entry().classFile(), linker.file(file.entry()));
                file.apply(editor, linker.file(file.entry()));
                editors.add(editor);
                hook.afterFile(file.entry());
            }
        } catch (RuntimeException failure) {
            // the undo log of decision D18: the changes of the files are taken back in the inverse order
            RuntimeException taken = takeBack(editors);
            if (taken != null) {
                failure.addSuppressed(taken);
            }
            throw failure;
        }
        // every file is changed: from now on the space sees it
        for (FilePlan file : current.files()) {
            space.markChanged(file.entry());
        }
        for (String old : current.names().olds()) {
            space.renameNode(old, current.names().of(old));
        }
        // the requests are consumed; the next ones are made against the new state
        requests.clear();
        plan = null;
        stamp = null;
        return current.report();
    }

    /** Takes the changes of every editor back, from the last file to the first; what could not be taken back. */
    private static RuntimeException takeBack(List<PoolEditor> editors) {
        RuntimeException failure = null;
        for (int i = editors.size() - 1; i >= 0; i--) {
            try {
                editors.get(i).undo();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        return failure;
    }

    /** Notes a request against the current state of the space. */
    private void add(Request request) {
        long current = space.versionStamp();
        if (stamp == null) {
            stamp = current;
        } else if (stamp != current) {
            throw stale();
        }
        requests.add(request);
        plan = null;
    }

    /**
     * The families of the space: for every non-private instance method that a file of the
     * space declares and that no listed family holds already, the closure of the override
     * of section 5.4.5 and of the selection of section 5.4.6 — the members one request
     * renames with one name. A field, a static and a private method are a family of their
     * own, and are what the requests for members name.
     *
     * @return the families, an immutable list of immutable lists
     * @throws IllegalStateException when the space changed since the requests were made
     */
    public List<List<annotate4j.classfile.link.MemberKey>> families() {
        return Members.families(linker());
    }

    /**
     * The state of every reference the renaming expects: the snapshot of the space before
     * the renaming with the classes, the descriptors and the names of the members mapped
     * through the final names. The state is taken from the plan of the requests, which
     * {@link #check()} builds; an oracle compares it with the state a new linker finds
     * after {@link #apply()}.
     *
     * @return the expected state
     * @throws IllegalStateException when the space changed since the requests were made
     */
    public annotate4j.classfile.link.LinkSnapshot expectedState() {
        EditPlan current = plan();
        if (current == null || current.hasErrors()) {
            throw new IllegalStateException("the requests have errors, and there is no final state to expect: "
                    + (current == null ? "no requests" : current.problems().stream()
                    .filter(RenameProblem::isError).limit(3).toList()));
        }
        return current.expectedState();
    }

    /** The plan of the requests: the one built for the stamp, or a new one. */
    EditPlan plan() {
        long current = space.versionStamp();
        if (stamp == null) {
            return null;
        }
        if (stamp != current) {
            throw stale();
        }
        if (plan == null) {
            plan = EditPlan.build(linker(), options, List.copyOf(requests));
            plansBuilt++;
        }
        return plan;
    }

    /** How many plans this renamer built. */
    int plansBuilt() {
        return plansBuilt;
    }

    private IllegalStateException stale() {
        return new IllegalStateException("the class space changed since the requests were made: they were made against its"
                + " version " + stamp + " and it is at version " + space.versionStamp() + " now; make the requests again"
                + " with a new Renamer");
    }

    /** The linker of the space at its current stamp: the one of the space, or the one with the given provider. */
    private Linker linker() {
        if (externals == null) {
            return space.linker();
        }
        Linker current = own;
        if (current == null || current.versionStamp() != space.versionStamp()) {
            current = new Linker(space, externals);
            own = current;
        }
        return current;
    }

    /** Gives the renamer its hook; the tests inject their failures with it. */
    Renamer hook(Hook hook) {
        this.hook = Objects.requireNonNull(hook, "hook");
        return this;
    }
}
