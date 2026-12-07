package annotate4j.classfile.link;

import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.Operation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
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
    /** What every class file declares, built the first time it is asked for. */
    private final ConcurrentMap<ClassFileEntry, EntryInfo> infos = new ConcurrentHashMap<ClassFileEntry, EntryInfo>();
    /** The runtime views of the space, by ascending runtime. */
    private final List<RuntimeView> views;
    /** The lookup of a view, with its cache of lookups. */
    private final ConcurrentMap<RuntimeView, Resolver> resolvers = new ConcurrentHashMap<RuntimeView, Resolver>();
    /** The resolutions of every member reference of a file, in every view that selects it. */
    private final ConcurrentMap<ClassFileEntry, List<Resolution>> resolutions = new ConcurrentHashMap<ClassFileEntry, List<Resolution>>();
    /** The members of the classes of the space by owner, name and descriptor. */
    private final ConcurrentMap<String, LogicalMember> members = new ConcurrentHashMap<String, LogicalMember>();
    /** The instructions of a file that invoke a method. */
    private final ConcurrentMap<ClassFileEntry, List<Invocation>> invocations = new ConcurrentHashMap<ClassFileEntry, List<Invocation>>();
    /** The index of what the space names and uses, built on demand. */
    private volatile UsageIndex index;
    /** The mnemonics of the four instructions that invoke a method (the JVM specification, section 6.5). */
    private static final Set<String> INVOKES = Set.of("invokevirtual", "invokespecial", "invokestatic", "invokeinterface");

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
        Set<Integer> thresholds = new TreeSet<Integer>();
        for (ClassFileEntry file : files) {
            if (file.version() > 0) {
                thresholds.add(file.version());
            }
        }
        List<RuntimeView> views = new ArrayList<RuntimeView>();
        views.add(new RuntimeView(space, 0));
        for (Integer threshold : thresholds) {
            views.add(new RuntimeView(space, threshold));
        }
        this.views = List.copyOf(views);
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
        return views;
    }

    /**
     * What a file of the space says about the class it declares.
     *
     * @param entry a class file of the space
     * @return the supertypes of the class as this file declares them
     */
    public Supertypes supertypes(ClassFileEntry entry) {
        return info(known(entry)).supertypes();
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
        Objects.requireNonNull(view, "view");
        known(entry);
        if (!views.contains(view)) {
            throw new IllegalArgumentException(view.name() + " is not a view of this space");
        }
        for (Resolution resolution : resolutions(entry)) {
            if (resolution.view() == view && resolution.poolIndex() == poolIndex) {
                return resolution;
            }
        }
        throw new IllegalArgumentException("#" + poolIndex + " is not a member reference of " + ReferenceSite.where(entry)
                + ", or " + view.name() + " does not select the file");
    }

    /**
     * The resolutions of every member reference of a file, in every view that selects the
     * file: by ascending view, then by the index in the pool.
     *
     * @param entry a class file of the space
     * @return the resolutions, an immutable list
     */
    public List<Resolution> resolutions(ClassFileEntry entry) {
        return resolutions.computeIfAbsent(known(entry), this::resolveReferences);
    }

    /** Resolves every member reference of the file in every view that selects it. */
    private List<Resolution> resolveReferences(ClassFileEntry entry) {
        List<Resolution> all = new ArrayList<Resolution>();
        for (RuntimeView view : views) {
            if (!view.selects(entry)) {
                continue;
            }
            Resolver resolver = resolvers.computeIfAbsent(view, v -> new Resolver(this, v));
            List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
            for (int i = 0; i < pool.size(); i++) {
                if (pool.get(i) instanceof CommonRefInfo reference) {
                    all.add(resolver.resolve(entry, i + 1, RefKind.values()[reference.getTag() == 9 ? 0
                            : reference.getTag() == 10 ? 1 : 2], owner(entry, reference), memberName(entry, reference),
                            descriptor(entry, reference)));
                }
            }
        }
        return List.copyOf(all);
    }

    /** The binary name of the class the reference names, or {@code null} when its class entry leads nowhere. */
    private static String owner(ClassFileEntry entry, CommonRefInfo reference) {
        ConstantPoolItem item = poolEntry(entry, reference.getClassIndex());
        if (item instanceof ClassInfo classInfo) {
            return utf8(entry, classInfo.getNameIndex());
        }
        return null;
    }

    private static String memberName(ClassFileEntry entry, CommonRefInfo reference) {
        ConstantPoolItem item = poolEntry(entry, reference.getNameAndTypeIndex());
        if (item instanceof NameAndTypeInfo nameAndType) {
            return utf8(entry, nameAndType.getNameIndex());
        }
        return null;
    }

    private static String descriptor(ClassFileEntry entry, CommonRefInfo reference) {
        ConstantPoolItem item = poolEntry(entry, reference.getNameAndTypeIndex());
        if (item instanceof NameAndTypeInfo nameAndType) {
            return utf8(entry, nameAndType.getDescriptorIndex());
        }
        return null;
    }

    private static ConstantPoolItem poolEntry(ClassFileEntry entry, short index) {
        int position = index & 0xFFFF;
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        if (position == 0 || pool == null || position > pool.size()) {
            return null;
        }
        return pool.get(position - 1);
    }

    private static String utf8(ClassFileEntry entry, short index) {
        return poolEntry(entry, index) instanceof Utf8Info utf8 && utf8.getBytesStr() != null ? utf8.getBytesStr() : null;
    }

    /**
     * Every instruction of a file that invokes a method, in the order of the code.
     *
     * @param entry a class file of the space
     * @return the invocations, an immutable list
     */
    public List<Invocation> invocations(ClassFileEntry entry) {
        return invocations.computeIfAbsent(known(entry), this::invocationsOf);
    }

    /** The invocations of the code of a file; an operand whose reference leads nowhere is no invocation. */
    private List<Invocation> invocationsOf(ClassFileEntry entry) {
        List<Invocation> found = new ArrayList<Invocation>();
        for (ReferenceSite site : file(entry).sites()) {
            if (!site.isInstruction() || !(site.owner() instanceof Operation operation)
                    || !INVOKES.contains(operation.getMnemonic())) {
                continue;
            }
            ConstantPoolItem item = poolEntry(entry, (short) site.index());
            if (item instanceof CommonRefInfo reference) {
                String owner = owner(entry, reference);
                String name = memberName(entry, reference);
                String descriptor = descriptor(entry, reference);
                if (owner != null && name != null && descriptor != null) {
                    found.add(new Invocation(site, operation.getMnemonic(), owner, name, descriptor));
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * What a virtual invocation selects in a view for every class of the space that the
     * invocation may run on; for {@code invokespecial} and {@code invokestatic} the
     * resolved method is the only one.
     *
     * @param view a view of the space that selects the file of the invocation
     * @param site the operand of the instruction, from {@link #invocations(ClassFileEntry)}
     * @return the selection
     */
    public Selection selection(RuntimeView view, ReferenceSite site) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(site, "site");
        ClassFileEntry entry = known(site.entry());
        if (!views.contains(view)) {
            throw new IllegalArgumentException(view.name() + " is not a view of this space");
        }
        if (!view.selects(entry)) {
            throw new IllegalArgumentException(view.name() + " does not select " + ReferenceSite.where(entry));
        }
        Invocation invocation = null;
        for (Invocation candidate : invocations(entry)) {
            if (candidate.site().equals(site)) {
                invocation = candidate;
            }
        }
        if (invocation == null) {
            throw new IllegalArgumentException("not the operand of an invocation: " + site.location());
        }
        return resolvers.computeIfAbsent(view, v -> new Resolver(this, v)).select(invocation, resolve(view, entry, site.index()));
    }

    /**
     * Every place a class is named in the files of the space (plan task 3.5): where its
     * name is the name of a {@code CONSTANT_Class_info} entry — a class or an array of it
     * — where it is inside a descriptor, and where a signature names it: by its full
     * binary name, or as the outer class of a suffix form {@code Lpkg/Outer<TT;>.Inner;}.
     * A string constant that spells the name is not a place where the class is named; it
     * is what the renaming reports on its own.
     *
     * @param className the binary name of the class
     * @return the places, an immutable list in the order of the entries of the space and of the sites of a file
     */
    public List<ReferenceSite> mentions(String className) {
        Objects.requireNonNull(className, "className");
        return index().mentions(className);
    }

    /**
     * Every use of a member of the space: the references that resolve to it in a view, the
     * candidates it is one of, the invocations that select or invoke it, and the places
     * that name it without a reference — an {@code EnclosingMethod} attribute, an element
     * of an annotation, a constant of an enumeration, a method handle. A logical key names
     * the member in every file of its multi-release class; a physical key one file.
     *
     * @param member the member, by its logical or its physical key
     * @return the uses, an immutable list in the order of the entries of the space and of the sites of a file
     */
    public List<Usage> uses(MemberKey member) {
        Objects.requireNonNull(member, "member");
        return index().uses(member);
    }

    /**
     * What the linker can not see in a file: one {@code W-OPAQUE-ATTRIBUTE} for every
     * attribute the specification does not define, and one {@code E-UNPARSABLE-CODE} for
     * every method whose {@code code[]} the model could not decode (decision D19 of the
     * plan). The renaming refuses a request that changes such a file, or that depends on
     * what the file's code does with a member.
     *
     * @param entry a class file of the space
     * @return the problems, an immutable list in the order of the file
     */
    public List<RenameProblem> problems(ClassFileEntry entry) {
        return file(entry).problems();
    }

    /**
     * The state of every reference of the space, to compare with the state another linker
     * finds.
     *
     * @return the snapshot
     */
    public LinkSnapshot snapshot() {
        return index().snapshot();
    }

    /**
     * The address of a place the snapshot names.
     *
     * @param site the coordinates of the place, from a state of a snapshot of this linker
     * @return the location of the site
     */
    public String address(SiteRef site) {
        Objects.requireNonNull(site, "site");
        return index().address(site);
    }

    /** The index of what the space names and uses, built the first time it is asked for. */
    private UsageIndex index() {
        UsageIndex current = index;
        if (current == null) {
            synchronized (this) {
                current = index;
                if (current == null) {
                    current = UsageIndex.of(this);
                    index = current;
                }
            }
        }
        return current;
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
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        return members.computeIfAbsent(owner + "#" + name + ":" + descriptor,
                key -> logicalMember(owner, name, descriptor));
    }

    /**
     * The member of a class of the space without the file: its declarations in the files of
     * the class, and whether they agree — same flags; and, for a member that is not
     * private, the same superclass and the same interfaces in the files that declare it,
     * since they decide what the member overrides and what resolves to it.
     */
    private LogicalMember logicalMember(String owner, String name, String descriptor) {
        ClassNode node = space.node(owner);
        if (node == null || node.isModule()) {
            return new LogicalMember(owner, name, descriptor, LogicalMember.Status.NOT_FOUND, List.of(), List.of());
        }
        boolean field = RefKind.ofDescriptor(descriptor) == RefKind.FIELD;
        List<Declaration> declarations = new ArrayList<Declaration>();
        for (ClassFileEntry file : node.files()) {
            EntryInfo info = info(file);
            Declaration declared = field ? info.field(name, descriptor) : info.method(name, descriptor);
            if (declared != null) {
                declarations.add(declared);
            }
        }
        if (declarations.isEmpty()) {
            return new LogicalMember(owner, name, descriptor, LogicalMember.Status.NOT_FOUND, List.of(), List.of());
        }
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        if (declarations.size() > 1) {
            problems.addAll(divergences(owner, name, descriptor, field, declarations));
        }
        return new LogicalMember(owner, name, descriptor, problems.isEmpty() ? LogicalMember.Status.FOUND : LogicalMember.Status.DIVERGES,
                List.copyOf(declarations), List.copyOf(problems));
    }

    /** What differs between the files of the class for one member: one problem per file, with the address of the file. */
    private List<RenameProblem> divergences(String owner, String name, String descriptor, boolean field,
                                            List<Declaration> declarations) {
        String kind = field ? "field" : "method";
        Declaration first = declarations.get(0);
        List<String> differences = new ArrayList<String>();
        for (Declaration declaration : declarations) {
            if (declaration.accessFlags() != first.accessFlags()) {
                differences.add("the access flags are " + AccessFlags.describe(declaration.accessFlags()) + " in "
                        + declaration.key() + " and " + AccessFlags.describe(first.accessFlags()) + " in " + first.key());
                break;
            }
        }
        boolean privateMember = first.has(AccessFlags.PRIVATE);
        if (!field && !privateMember) {
            Supertypes hierarchy = info(first.entry()).supertypes();
            for (Declaration declaration : declarations) {
                Supertypes other = info(declaration.entry()).supertypes();
                if (!java.util.Objects.equals(hierarchy.superclass(), other.superclass())
                        || !hierarchy.interfaces().equals(other.interfaces())) {
                    differences.add("the superclass and the interfaces of " + owner + " are " + described(hierarchy)
                            + " in " + first.key().owner() + "@" + version(first.entry()) + " and " + described(other)
                            + " in " + version(declaration.entry()));
                    break;
                }
            }
        }
        if (differences.isEmpty()) {
            return List.of();
        }
        String message = "the " + kind + " " + name + ":" + descriptor + " of " + owner + " differs between the files of its"
                + " class, so the multi-release versions of the class do not declare one member: " + String.join("; ", differences);
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        for (Declaration declaration : declarations) {
            problems.add(new RenameProblem(RenameProblem.MR_DIVERGES, RenameProblem.Severity.ERROR, message,
                    ReferenceSite.where(declaration.entry())));
        }
        return problems;
    }

    private static String version(ClassFileEntry entry) {
        return entry.version() == 0 ? "base" : Integer.toString(entry.version());
    }

    private static String described(Supertypes supertypes) {
        return "superclass " + supertypes.superclass() + " and interfaces " + supertypes.interfaces();
    }

    /**
     * The declaration of a member in one file of the space.
     *
     * @param entry      a class file of the space
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the declaration, or empty when the file does not declare it
     */
    public Optional<Declaration> declaration(ClassFileEntry entry, String name, String descriptor) {
        EntryInfo info = info(known(entry));
        Declaration declared = descriptor.startsWith("(") ? info.method(name, descriptor) : info.field(name, descriptor);
        return Optional.ofNullable(declared);
    }

    /** What the class file declares. */
    EntryInfo info(ClassFileEntry entry) {
        return infos.computeIfAbsent(entry, EntryInfo::of);
    }

    private ClassFileEntry known(ClassFileEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (!known.contains(entry)) {
            throw new IllegalArgumentException(entry.location() + " is not a class file of the space");
        }
        return entry;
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
