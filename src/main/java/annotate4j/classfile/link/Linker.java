package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The reference linker of the renaming mechanism: built once over a class space, it
 * changes no model and answers what the renaming asks — where every index into the
 * constant pool is stored, in which roles every text is read, and what every reference
 * means. The linker is built for one state of the space, the one with the
 * {@link #versionStamp()} it was created at: a change of the space invalidates it, and
 * {@link ClassSpace#linker()} gives the linker of the current stamp.
 * <p>
 * The linker is created only when the site table covers the whole type graph of the model
 * ({@link SiteTable#check()}).
 *
 * @author Eugene Savin
 */
public final class Linker {

    private final ClassSpace space;
    private final ExternalDeclarationProvider externals;
    private final long versionStamp;
    private final List<ClassFileEntry> files;
    private final Set<ClassFileEntry> known = Collections.newSetFromMap(new IdentityHashMap<ClassFileEntry, Boolean>());
    /** The sites and the roles of a class file, built the first time they are asked for. */
    private final ConcurrentMap<ClassFileEntry, FileSites> walked = new ConcurrentHashMap<ClassFileEntry, FileSites>();

    /**
     * The linker of a space; the classes the space does not hold are read from the
     * platform of the running virtual machine.
     *
     * @param space the class space
     * @throws IllegalStateException when the site table does not cover the type graph of the model
     */
    public Linker(ClassSpace space) {
        this(space, ExternalDeclarationProvider.platform());
    }

    /**
     * The linker of a space with the classes outside the space read from the given
     * provider; the tests give a deterministic provider.
     *
     * @param space     the class space
     * @param externals where the classes the space does not hold are read
     * @throws IllegalStateException when the site table does not cover the type graph of the model
     */
    public Linker(ClassSpace space, ExternalDeclarationProvider externals) {
        Objects.requireNonNull(space, "space");
        Objects.requireNonNull(externals, "externals");
        SiteTable.check();
        this.space = space;
        this.externals = externals;
        this.versionStamp = space.versionStamp();
        List<ClassFileEntry> files = new ArrayList<ClassFileEntry>();
        for (StoredEntry entry : space.entries()) {
            if (entry instanceof ClassFileEntry file) {
                files.add(file);
            }
        }
        this.files = List.copyOf(files);
        known.addAll(files);
    }

    /**
     * Where the linker reads the classes the space does not hold.
     *
     * @return the provider
     */
    public ExternalDeclarationProvider externals() {
        return externals;
    }

    /**
     * The space the linker was built over.
     *
     * @return the space
     */
    public ClassSpace space() {
        return space;
    }

    /**
     * The version stamp of the space when the linker was created: the number the
     * renaming compares with {@link ClassSpace#versionStamp()} to know whether the
     * linker is still current.
     *
     * @return the stamp
     */
    public long versionStamp() {
        return versionStamp;
    }

    /**
     * Every class file of the space — the files of the nodes, base files and versioned
     * files alike — in the order of the entries of the space.
     *
     * @return the class file entries, an immutable list
     */
    public List<ClassFileEntry> files() {
        return files;
    }

    /**
     * The runtime views of the space: the base view, then one view per multi-release
     * threshold of the space by ascending version.
     *
     * @return the views, an immutable list
     */
    public List<RuntimeView> views() {
        throw new UnsupportedOperationException("Linker.views comes with plan task 3.4");
    }

    /**
     * What a file of the space says about the class it declares.
     *
     * @param entry a class file of the space
     * @return the supertypes of the class as this file declares them
     */
    public Supertypes supertypes(ClassFileEntry entry) {
        throw new UnsupportedOperationException("Linker.supertypes comes with plan task 3.4");
    }

    /**
     * The resolution of one member reference of a file in one view.
     *
     * @param view      a view of the space
     * @param entry     a class file of the space
     * @param poolIndex the index of a member reference of its constant pool
     * @return the resolution
     */
    public Resolution resolve(RuntimeView view, ClassFileEntry entry, int poolIndex) {
        throw new UnsupportedOperationException("Linker.resolve comes with plan task 3.4");
    }

    /**
     * The resolutions of every member reference of a file, in every view that selects the
     * file: by ascending view, then by the index in the pool.
     *
     * @param entry a class file of the space
     * @return the resolutions, an immutable list
     */
    public List<Resolution> resolutions(ClassFileEntry entry) {
        throw new UnsupportedOperationException("Linker.resolutions comes with plan task 3.4");
    }

    /**
     * A member of a class of the space by its owner, its name and its descriptor, with the
     * answer whether its declarations agree across the multi-release versions of the class.
     *
     * @param owner      the binary name of the class
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the member
     */
    public LogicalMember member(String owner, String name, String descriptor) {
        throw new UnsupportedOperationException("Linker.member comes with plan task 3.4");
    }

    /**
     * The declaration of a member in one file of the space.
     *
     * @param entry      a class file of the space
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the declaration, or empty when the file does not declare it
     */
    public java.util.Optional<Declaration> declaration(ClassFileEntry entry, String name, String descriptor) {
        throw new UnsupportedOperationException("Linker.declaration comes with plan task 3.4");
    }

    /**
     * The sites and the roles of one class file of the space.
     *
     * @param entry a class file of the space
     * @return what the linker found in the file
     * @throws IllegalArgumentException when the entry is not a class file of the space
     */
    public FileSites file(ClassFileEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (!known.contains(entry)) {
            throw new IllegalArgumentException(entry.location() + " is not a class file of the space");
        }
        return walked.computeIfAbsent(entry, FileSites::of);
    }
}
