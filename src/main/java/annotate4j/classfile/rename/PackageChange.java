package annotate4j.classfile.rename;

import annotate4j.classfile.link.AccessFlags;
import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.OverrideRules;
import annotate4j.classfile.link.RefKind;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.RuntimeView;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.link.Supertypes;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.ExceptionTable;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.NestHostAttribute;
import annotate4j.classfile.structure.attribute.NestMembersAttribute;
import annotate4j.classfile.structure.attribute.PermittedSubclassesAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.operation.GetfieldOperation;
import annotate4j.classfile.structure.operation.InvokevirtualOperation;
import annotate4j.classfile.structure.operation.PutfieldOperation;
import annotate4j.classfile.validation.ValidationContext;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The checks of a change of package (plan task 5.4; section 4.4.4 of the plan). A
 * renaming that gives a class another package can take an access away, end a nest, make
 * or end an override relation of methods with default access, or move a class with
 * default access out of the run-time package of the sealed class it extends. Every
 * relation is computed in the world before the renaming and in the world after it
 * ({@link Hierarchy}), and what held before and does not hold after is
 * {@code E-ACCESS-BROKEN} or {@code E-OVERRIDE-CHANGED} at the place that loses it.
 * <p>
 * The rules, as the specification writes them:
 * <ul>
 * <li><b>Access</b> (5.4.4): a class is accessible to a class of the same run-time
 * package, or to everyone when it is public. A member is accessible when it is public;
 * when it is protected and the referring class is the declaring class or a subclass of
 * it — and, for a member that is not static, the class the reference names is the
 * referring class, a subclass or a superclass of it —; when it has default access and
 * is declared in the same run-time package; when it is private and both are of one
 * nest.</li>
 * <li><b>The protected check of the verifier</b> (4.10.1.8): a {@code getfield}, a
 * {@code putfield} or an {@code invokevirtual} of a protected member of a superclass in
 * another run-time package requires the object on the stack to be of the referring
 * class or a subclass of it. The mechanism does not follow the stack; it can prove the
 * rule only when the class the reference names is the referring class or a subclass of
 * it, and refuses every other case that the renaming makes cross-package.</li>
 * <li><b>Method handles</b> (5.4.3.5): {@code REF_invokeSpecial} names the current
 * class, a superclass, a direct superinterface or {@code Object}; {@code REF_newInvokeSpecial}
 * resolves to a constructor of the class it names, in the run-time package of the
 * current class when the constructor is protected; a protected member of the kinds
 * {@code REF_getField}, {@code REF_putField} and {@code REF_invokeVirtual} names, from
 * another run-time package, a class that is the current class or a subclass of it.</li>
 * <li><b>Nests</b> (5.4.4, 4.7.28, 4.7.29): a member of a nest is in the run-time package
 * of its host, or it is the host of its own nest.</li>
 * <li><b>Sealed classes</b> (5.3.5, 4.7.31): a direct subclass or subinterface of a
 * sealed class that does not have {@code ACC_PUBLIC} is in the same run-time package as
 * the sealed class.</li>
 * <li><b>Overriding</b> (5.4.5): a method with default access is overridden from the
 * same run-time package only; the one rule is {@link OverrideRules}, asked of both
 * worlds.</li>
 * </ul>
 * A class outside the space that the provider does not know makes what it declares
 * unknowable: a relation that could run through such a class is {@code W-EXTERNAL-UNKNOWN},
 * or an error with {@code strictExternal(true)}.
 * <p>
 * When the renaming gives every package another name and no two packages merge — a
 * prefix in front of every package, for one —, two classes of the space are of one
 * run-time package after the renaming exactly when they were before, and the relations
 * among the classes of the space are what they were: only what runs through a class
 * outside the space is checked then.
 *
 * @author Eugene Savin
 */
final class PackageChange {

    /** The two worlds of one runtime view. */
    private record Worlds(Hierarchy before, Hierarchy after) {
    }

    private final Linker linker;
    private final ClassSpace space;
    private final ClassRenames names;
    private final RenameOptions options;
    private final List<RenameProblem> problems;
    private final Map<RuntimeView, Worlds> worlds = new HashMap<RuntimeView, Worlds>();
    /** The member references of a file that a getfield, a putfield or an invokevirtual names. */
    private final Map<ClassFileEntry, Set<Integer>> sensitive = new HashMap<ClassFileEntry, Set<Integer>>();
    /** The problems already reported, by code, place and message: a class is met in every view that selects one of its files. */
    private final Set<String> reported = new HashSet<String>();

    private PackageChange(Linker linker, ClassRenames names, RenameOptions options, List<RenameProblem> problems) {
        this.linker = linker;
        this.space = linker.space();
        this.names = names;
        this.options = options;
        this.problems = problems;
    }

    /**
     * Checks what the renaming of the classes does to the relations that depend on
     * packages.
     *
     * @param linker   the linker of the space the requests were made against
     * @param names    the final names of the classes
     * @param options  the options: whether the unknown outside is an error
     * @param problems where the problems are collected
     */
    static void check(Linker linker, ClassRenames names, RenameOptions options, List<RenameProblem> problems) {
        if (names.isEmpty()) {
            return;
        }
        PackageChange change = new PackageChange(linker, names, options, problems);
        if (!change.packagesPreserved()) {
            change.classAccess();
            change.memberAccess();
            change.methodHandles();
            change.nests();
            change.sealedClasses();
            change.overriding();
        }
        change.outside();
        change.outsideReferences();
    }

    /** Whether two classes of the space share a run-time package after the renaming exactly when they did before. */
    private boolean packagesPreserved() {
        Map<String, Set<String>> oldToNew = new HashMap<String, Set<String>>();
        Map<String, Set<String>> newToOld = new HashMap<String, Set<String>>();
        for (ClassNode node : space.classes()) {
            if (node.isModule()) {
                continue;
            }
            String oldPackage = OverrideRules.runtimePackage(node.name());
            String newPackage = OverrideRules.runtimePackage(names.after(node.name()));
            oldToNew.computeIfAbsent(oldPackage, key -> new HashSet<String>()).add(newPackage);
            newToOld.computeIfAbsent(newPackage, key -> new HashSet<String>()).add(oldPackage);
        }
        for (Set<String> packages : oldToNew.values()) {
            if (packages.size() != 1) {
                return false;            // a package is split
            }
        }
        for (Set<String> packages : newToOld.values()) {
            if (packages.size() != 1) {
                return false;            // two packages are merged
            }
        }
        return true;
    }

    private Worlds worlds(RuntimeView view) {
        return worlds.computeIfAbsent(view, key -> new Worlds(Hierarchy.before(linker, view, names), Hierarchy.after(linker, view, names)));
    }

    private FileSites sites(ClassFileEntry entry) {
        return linker.file(entry);
    }

    private boolean movesPackage(String className) {
        return !OverrideRules.runtimePackage(className).equals(OverrideRules.runtimePackage(names.after(className)));
    }

    /** How a class changes its package, for the messages. */
    private String moved(String className) {
        return (names.renames(className) ? className + " is renamed to " + names.of(className) : className + " keeps its name")
                + " and moves from the package " + OverrideRules.runtimePackage(className) + " to the package "
                + OverrideRules.runtimePackage(names.after(className));
    }

    // ---- access to classes: section 5.4.4 ----

    /**
     * Every class entry of every file that a field, a member reference or an instruction
     * of the file names — the entries the specification resolves for the file —: the
     * class must stay accessible to the file. An entry that only an attribute names
     * (the classes a sealed class permits, the members of a nest) is not resolved for
     * the file, and is not an access.
     */
    private void classAccess() {
        Worlds base = worlds(linker.views().get(0));
        for (ClassFileEntry entry : linker.files()) {
            String referring = entry.binaryName();
            String after = names.after(referring);
            for (ReferenceSite site : sites(entry).sites()) {
                if (site.isInstruction() || site.kind() != SiteKind.CLASS_INDEX || !(site.owner() instanceof ClassFile
                        || site.owner() instanceof ExceptionTable || site.owner() instanceof CommonRefInfo)) {
                    continue;
                }
                String name = classNameAt(entry.classFile().getConstantPoolList(), site.index());
                if (name == null || name.startsWith("[")) {
                    continue;
                }
                if (!base.before().type(name).known()) {
                    continue;           // the unknown outside is asked of every file on its own
                }
                boolean was = base.before().type(name).has(AccessFlags.PUBLIC) || base.before().samePackage(referring, name);
                boolean is = base.after().type(names.after(name)).has(AccessFlags.PUBLIC) || base.after().samePackage(after, names.after(name));
                if (was && !is) {
                    error(RenameProblem.ACCESS_BROKEN, site.location(), "the class " + name + " has default access, and "
                            + packagesChange(referring, name) + ": the class is no longer accessible from " + referring
                            + " (the JVM specification, section 5.4.4)");
                }
            }
        }
    }

    /** How the packages of two classes change, for the messages. */
    private String packagesChange(String referring, String named) {
        return "the package of " + referring + " changes from " + OverrideRules.runtimePackage(referring) + " to "
                + OverrideRules.runtimePackage(names.after(referring)) + " while " + named + " is of the package "
                + OverrideRules.runtimePackage(names.after(named)) + " after the renaming";
    }

    /**
     * Every reference of every file to a class outside the space that the provider does
     * not know, in a package the referring class leaves or enters.
     */
    private void outsideReferences() {
        for (ClassFileEntry entry : linker.files()) {
            String referring = entry.binaryName();
            for (ReferenceSite site : sites(entry).sites()) {
                if (site.isInstruction() || site.kind() != SiteKind.CLASS_INDEX || !(site.owner() instanceof ClassFile
                        || site.owner() instanceof ExceptionTable || site.owner() instanceof CommonRefInfo)) {
                    continue;
                }
                String name = classNameAt(entry.classFile().getConstantPoolList(), site.index());
                if (name != null && !name.startsWith("[") && !worlds(linker.views().get(0)).before().type(name).known()) {
                    outsideClass(referring, name, site.location());
                }
            }
            for (Resolution resolution : linker.resolutions(entry)) {
                if (resolution.status() == Resolution.Status.UNRESOLVED) {
                    outsideClass(referring, resolution.owner(), referenceLocation(entry, resolution.poolIndex()));
                }
            }
        }
    }

    // ---- access to members: sections 5.4.4 and 4.10.1.8 ----

    /** Every member reference of every file in every view that selects the file. */
    private void memberAccess() {
        for (ClassFileEntry entry : linker.files()) {
            String referring = entry.binaryName();
            String after = names.after(referring);
            for (Resolution resolution : linker.resolutions(entry)) {
                Worlds world = worlds(resolution.view());
                String named = resolution.owner();
                if (resolution.status() == Resolution.Status.UNRESOLVED) {
                    continue;           // a class nobody knows resolves nothing; the outside is asked on its own
                }
                for (MemberKey target : resolution.targets()) {
                    String declaring = target.owner();
                    int flags = world.before().memberFlags(declaring, resolution.name(), resolution.descriptor());
                    if (flags < 0) {
                        continue;
                    }
                    int level = AccessFlags.level(flags);
                    if (level == AccessFlags.PUBLIC || level == AccessFlags.PRIVATE) {
                        continue;       // public is accessible everywhere; private is a question of the nest
                    }
                    boolean was = accessible(world.before(), referring, named, declaring, flags);
                    boolean is = accessible(world.after(), after, names.after(named), names.after(declaring), flags);
                    String what = "the " + (resolution.kind() == RefKind.FIELD ? "field" : "method") + " " + declaring + "."
                            + resolution.name() + ":" + resolution.descriptor() + " has " + (level == AccessFlags.PROTECTED ? "protected" : "default")
                            + " access";
                    if (was && !is) {
                        error(RenameProblem.ACCESS_BROKEN, referenceLocation(entry, resolution.poolIndex()), what + ", and " + moved(referring)
                                + ": the reference from " + referring + " is no longer accessible (the JVM specification, section 5.4.4)");
                    }
                    if (level == AccessFlags.PROTECTED && !AccessFlags.has(flags, AccessFlags.STATIC) && named.equals(declaring)
                            && protectedSensitive(entry).contains(resolution.poolIndex())
                            && world.before().samePackage(referring, declaring) && !world.after().samePackage(after, names.after(declaring))) {
                        // the object on the stack must be of the referring class once the classes are of different run-time
                        // packages, and the reference names the declaring class: the bytes do not prove it
                        error(RenameProblem.ACCESS_BROKEN, instructionLocation(entry, resolution.poolIndex()), what + " and is reached through " + declaring
                                + " itself, and " + moved(referring) + ": once the two classes are of different run-time packages, the"
                                + " object on the stack must be of the referring class or of a subclass of it (the JVM specification,"
                                + " section 4.10.1.8), which the renaming can not prove; a reference through the referring class itself"
                                + " or through a subclass of it is kept");
                    }
                }
            }
        }
    }

    /** Whether a member that is neither public nor private is accessible to a class in a world. */
    private static boolean accessible(Hierarchy world, String referring, String named, String declaring, int flags) {
        if (AccessFlags.level(flags) == AccessFlags.PROTECTED) {
            boolean subclass = referring.equals(declaring) || world.subtype(referring, declaring);
            boolean through = AccessFlags.has(flags, AccessFlags.STATIC) || named.equals(referring) || world.subtype(named, referring)
                    || world.subtype(referring, named);
            return subclass && through;
        }
        return world.samePackage(referring, declaring);
    }

    /** The member references of a file that a {@code getfield}, a {@code putfield} or an {@code invokevirtual} names. */
    private Set<Integer> protectedSensitive(ClassFileEntry entry) {
        return sensitive.computeIfAbsent(entry, key -> {
            Set<Integer> indexes = new HashSet<Integer>();
            for (ReferenceSite site : sites(key).sites()) {
                if (site.isInstruction() && site.kind() == SiteKind.MEMBER_REF_INDEX && (site.owner() instanceof GetfieldOperation
                        || site.owner() instanceof PutfieldOperation || site.owner() instanceof InvokevirtualOperation)) {
                    indexes.add(site.index());
                }
            }
            return indexes;
        });
    }

    // ---- method handles: section 5.4.3.5 ----

    /** Every method handle of every file, in every view that selects the file. */
    private void methodHandles() {
        for (ClassFileEntry entry : linker.files()) {
            String referring = entry.binaryName();
            String after = names.after(referring);
            List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
            for (int i = 0; i < pool.size(); i++) {
                if (!(pool.get(i) instanceof MethodHandleInfo handle)) {
                    continue;
                }
                int kind = handle.getReferenceKind() & 0xFF;
                for (RuntimeView view : linker.views()) {
                    if (!view.selects(entry)) {
                        continue;
                    }
                    Resolution resolution = linker.resolve(view, entry, handle.getReferenceIndex() & 0xFFFF);
                    if (resolution.status() == Resolution.Status.UNRESOLVED || resolution.targets().isEmpty()) {
                        continue;
                    }
                    Worlds world = worlds(view);
                    String declaring = resolution.targets().get(0).owner();
                    int flags = world.before().memberFlags(declaring, resolution.name(), resolution.descriptor());
                    if (flags < 0) {
                        continue;
                    }
                    String named = resolution.owner();
                    boolean was = holds(world.before(), referring, named, declaring, flags, kind);
                    boolean is = holds(world.after(), after, names.after(named), names.after(declaring), flags, kind);
                    if (was && !is) {
                        error(RenameProblem.ACCESS_BROKEN, constantPool(entry, i + 1), "the method handle " + described(kind) + " of "
                                + declaring + "." + resolution.name() + ":" + resolution.descriptor() + ", named through " + named
                                + ", and " + moved(referring)
                                + ": the constraint of the JVM specification, section 5.4.3.5, on a method handle of that kind no"
                                + " longer holds" + constraint(kind, flags));
                    }
                }
            }
        }
    }

    /** Whether the constraints of section 5.4.3.5 on a method handle hold for a class in a world. */
    private static boolean holds(Hierarchy world, String referring, String named, String declaring, int flags, int kind) {
        boolean aProtected = AccessFlags.level(flags) == AccessFlags.PROTECTED;
        return switch (kind) {
            // REF_invokeSpecial: the current class, a superclass, a direct superinterface, or Object
            case 7 -> named.equals(referring) || world.subtype(referring, named) || world.type(referring).interfaces().contains(named)
                    || named.equals("java/lang/Object");
            // REF_newInvokeSpecial: a constructor of the class it names, in the package of the current class when protected
            case 8 -> named.equals(declaring) && (!aProtected || world.samePackage(referring, named));
            // REF_getField, REF_putField, REF_invokeVirtual: from another package, the current class or a subclass of it
            case 1, 3, 5 -> !aProtected || world.samePackage(referring, named) || named.equals(referring) || world.subtype(named, referring);
            default -> true;
        };
    }

    private static String described(int kind) {
        return switch (kind) {
            case 1 -> "REF_getField";
            case 2 -> "REF_getStatic";
            case 3 -> "REF_putField";
            case 4 -> "REF_putStatic";
            case 5 -> "REF_invokeVirtual";
            case 6 -> "REF_invokeStatic";
            case 7 -> "REF_invokeSpecial";
            case 8 -> "REF_newInvokeSpecial";
            case 9 -> "REF_invokeInterface";
            default -> "of kind " + kind;
        };
    }

    private static String constraint(int kind, int flags) {
        boolean aProtected = AccessFlags.level(flags) == AccessFlags.PROTECTED;
        return switch (kind) {
            case 7 -> ": REF_invokeSpecial must name the current class, a superclass of it, a direct superinterface of it or Object";
            case 8 -> aProtected ? ": the constructor is protected, and the class it is declared in must be of the same run-time"
                    + " package as the current class" : ": REF_newInvokeSpecial must name a constructor of the class it names";
            case 1, 3, 5 -> aProtected ? ": the member is protected, and from another run-time package the class it names must be the"
                    + " current class or a subclass of it" : "";
            default -> "";
        };
    }

    // ---- nests: sections 5.4.4, 4.7.28 and 4.7.29 ----

    /** Every file that says it has a nest host or lists the members of its nest, for the members of the space. */
    private void nests() {
        Worlds base = worlds(linker.views().get(0));
        for (ClassFileEntry entry : linker.files()) {
            String of = entry.binaryName();
            String after = names.after(of);
            Supertypes declared = linker.supertypes(entry);
            String host = declared.nestHost();
            if (host != null && space.node(host) != null) {
                if (base.before().samePackage(of, host) && !base.after().samePackage(after, names.after(host))) {
                    error(RenameProblem.ACCESS_BROKEN, attributeLocation(entry, NestHostAttribute.class, "hostClassIndex",
                            ReferenceSite.NO_ELEMENT), "the class " + of + " is a member of the nest of " + host + " and " + moved(of)
                            + ": a member of a nest must be of the run-time package of its host, or it becomes the host of its own"
                            + " nest and loses the private access to the other members (the JVM specification, section 5.4.4)");
                }
            }
            int i = 0;
            for (String member : declared.nestMembers()) {
                int at = i++;
                if (space.node(member) == null) {
                    continue;           // a member outside the space: the outside is asked on its own
                }
                // the pair is reported at the member's own NestHost when the member names the class as its host
                String membersHost = hostOf(member);
                if (membersHost != null && membersHost.equals(of)) {
                    continue;
                }
                if (base.before().samePackage(of, member) && !base.after().samePackage(after, names.after(member))) {
                    error(RenameProblem.ACCESS_BROKEN, attributeLocation(entry, NestMembersAttribute.class, "classes", at), "the class "
                            + of + " lists " + member + " as a member of its nest and " + moved(of) + ": a member of a nest must be"
                            + " of the run-time package of its host (the JVM specification, section 5.4.4)");
                }
            }
        }
    }

    /** The nest host a class of the space names in its lowest file, or {@code null}. */
    private String hostOf(String className) {
        ClassNode node = space.node(className);
        return node == null ? null : linker.supertypes(node.files().get(0)).nestHost();
    }

    // ---- sealed classes: section 5.3.5 ----

    /** Every direct inheritance edge of a class with default access to a sealed class of the space, in every view. */
    private void sealedClasses() {
        for (RuntimeView view : linker.views()) {
            Worlds world = worlds(view);
            for (ClassFileEntry entry : view.selected()) {
                String of = entry.binaryName();
                if (world.before().type(of).has(AccessFlags.PUBLIC)) {
                    continue;           // a public subclass is checked by module and package, which the renaming keeps
                }
                String after = names.after(of);
                for (String parent : world.before().parents(of)) {
                    if (space.node(parent) == null || world.before().type(parent).permitted().isEmpty()) {
                        continue;       // not of the space, or not sealed
                    }
                    if (world.before().samePackage(of, parent) && !world.after().samePackage(after, names.after(parent))) {
                        error(RenameProblem.ACCESS_BROKEN, edgeLocation(entry, parent), "the class " + of + " has default access and extends the sealed class "
                                + parent + ", and " + moved(of) + ": a direct subclass without ACC_PUBLIC must be of the same run-time"
                                + " package as the sealed class it extends, or the class can not be derived (the JVM specification,"
                                + " section 5.3.5)");
                    }
                }
            }
        }
    }

    // ---- overriding: section 5.4.5 ----

    /** Every instance method of every class of every view against every ancestor that declares it with default access. */
    private void overriding() {
        for (RuntimeView view : linker.views()) {
            Worlds world = worlds(view);
            for (ClassFileEntry entry : view.selected()) {
                String of = entry.binaryName();
                String after = names.after(of);
                Set<String> ancestors = world.before().ancestors(of);
                if (ancestors.isEmpty()) {
                    continue;
                }
                ClassFile model = entry.classFile();
                ValidationContext context = ValidationContext.of(model);
                int position = 0;
                for (Method method : model.getMethodList()) {
                    int at = ++position;
                    if (method == null) {
                        continue;
                    }
                    int flags = method.getAccessFlags() & 0xFFFF;
                    if (AccessFlags.has(flags, AccessFlags.STATIC) || AccessFlags.has(flags, AccessFlags.PRIVATE)) {
                        continue;
                    }
                    String name = context.methodName(method);
                    String descriptor = context.methodDescriptor(method);
                    if (name == null || descriptor == null) {
                        continue;
                    }
                    for (String ancestor : ancestors) {
                        int declared = world.before().memberFlags(ancestor, name, descriptor);
                        if (declared < 0 || AccessFlags.level(declared) != 0) {
                            continue;   // only a method with default access can begin or end being overridden by a move
                        }
                        boolean was = OverrideRules.canOverride(of, flags, ancestor, declared, name, descriptor, world.before());
                        boolean is = OverrideRules.canOverride(after, flags, names.after(ancestor), declared, name, descriptor, world.after());
                        if (was != is) {
                            error(RenameProblem.OVERRIDE_CHANGED, ReferenceSite.where(entry) + " / " + context.methodLocation(at, method),
                                    "the method " + name + ":" + descriptor + " of the class " + of
                                    + (was ? " no longer overrides" : " comes to override") + " the method of the class " + ancestor
                                    + " that has default access, when " + of + " moves from the package " + OverrideRules.runtimePackage(of)
                                    + " to the package " + OverrideRules.runtimePackage(after) + " (the JVM specification, section 5.4.5):"
                                    + " a method with default access is overridden from the same run-time package only, and a virtual"
                                    + " invocation would run another method after the renaming");
                            break;
                        }
                    }
                }
            }
        }
    }

    // ---- what runs through a class outside the space ----

    /** A class that changes its package and depends on a class the provider does not know. */
    private void outside() {
        for (RuntimeView view : linker.views()) {
            Worlds world = worlds(view);
            for (ClassFileEntry entry : view.selected()) {
                String of = entry.binaryName();
                if (!movesPackage(of)) {
                    continue;
                }
                if (!world.before().type(of).has(AccessFlags.PUBLIC)) {
                    for (String parent : world.before().parents(of)) {
                        if (!world.before().type(parent).known()) {
                            outside(edgeLocation(entry, parent), of, parent, "whether " + parent + " is sealed and permits " + of
                                    + " in another run-time package, " + of + " having default access");
                        }
                    }
                }
                List<String> permitted = world.before().type(of).permitted();
                for (int i = 0; i < permitted.size(); i++) {
                    if (space.node(permitted.get(i)) == null) {
                        outside(attributeLocation(entry, PermittedSubclassesAttribute.class, "classes", i), of, permitted.get(i),
                                "whether the class the class permits as its direct subclass has access to the new package");
                    }
                }
                Supertypes declared = linker.supertypes(entry);
                if (declared.nestHost() != null && space.node(declared.nestHost()) == null) {
                    outside(attributeLocation(entry, NestHostAttribute.class, "hostClassIndex", ReferenceSite.NO_ELEMENT), of,
                            declared.nestHost(), "whether the nest of the class stays whole");
                }
                int i = 0;
                for (String member : declared.nestMembers()) {
                    int at = i++;
                    if (space.node(member) == null) {
                        outside(attributeLocation(entry, NestMembersAttribute.class, "classes", at), of, member,
                                "whether the member of the nest stays in the run-time package of its host");
                    }
                }
            }
        }
    }

    /** A reference of a class that changes its package names a class outside the space in a package the class leaves or enters. */
    private void outsideClass(String referring, String named, String where) {
        if (!movesPackage(referring)) {
            return;
        }
        String namedPackage = OverrideRules.runtimePackage(named);
        if (!namedPackage.equals(OverrideRules.runtimePackage(referring)) && !namedPackage.equals(OverrideRules.runtimePackage(names.after(referring)))) {
            return;
        }
        outside(where, referring, named, "the access to the class of the package " + namedPackage + " and to its members from there");
    }

    private void outside(String where, String of, String unknown, String what) {
        add(new RenameProblem(RenameProblem.EXTERNAL_UNKNOWN, options.strictExternal() ? RenameProblem.Severity.ERROR
                : RenameProblem.Severity.WARNING, "the class " + of + " moves from the package " + OverrideRules.runtimePackage(of)
                + " to the package " + OverrideRules.runtimePackage(names.after(of)) + ", and " + unknown + " is outside the space and"
                + " the provider of external declarations does not know it: " + what + " can not be told", where));
    }

    // ---- the places ----

    private static String constantPool(ClassFileEntry entry, int index) {
        return ReferenceSite.where(entry) + " / constant_pool #" + index;
    }

    /** The address of the site that holds the index of the name and the descriptor of a member reference. */
    private String referenceLocation(ClassFileEntry entry, int poolIndex) {
        for (ReferenceSite site : sites(entry).sites()) {
            if (!site.isInstruction() && site.kind() == SiteKind.NAT_INDEX && site.owner() instanceof CommonRefInfo reference
                    && (entry.classFile().getConstantPoolList().indexOf(reference) + 1) == poolIndex) {
                return site.location();
            }
        }
        return constantPool(entry, poolIndex);
    }

    /** The address of the first {@code getfield}, {@code putfield} or {@code invokevirtual} that names the reference. */
    private String instructionLocation(ClassFileEntry entry, int poolIndex) {
        for (ReferenceSite site : sites(entry).sites()) {
            if (site.isInstruction() && site.index() == poolIndex && site.kind() == SiteKind.MEMBER_REF_INDEX
                    && (site.owner() instanceof GetfieldOperation || site.owner() instanceof PutfieldOperation
                    || site.owner() instanceof InvokevirtualOperation)) {
                return site.location();
            }
        }
        return constantPool(entry, poolIndex);
    }

    /** The address of the site of the class file that names the class it extends or implements. */
    private String edgeLocation(ClassFileEntry entry, String parent) {
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        for (ReferenceSite site : sites(entry).sites()) {
            if (!site.isInstruction() && site.kind() == SiteKind.CLASS_INDEX && site.owner() == entry.classFile()
                    && parent.equals(classNameAt(pool, site.index()))) {
                return site.location();
            }
        }
        return ReferenceSite.where(entry) + " / class";
    }

    /** The address of the site of an attribute of the class file that holds an index, or the element of its list. */
    private String attributeLocation(ClassFileEntry entry, Class<?> attribute, String field, int element) {
        for (ReferenceSite site : sites(entry).sites()) {
            if (!site.isInstruction() && attribute.isInstance(site.owner()) && site.field().equals(field)
                    && (element == ReferenceSite.NO_ELEMENT || site.element() == element)) {
                return site.location();
            }
        }
        return ReferenceSite.where(entry) + " / attribute «" + attribute.getSimpleName() + "»";
    }

    /** The binary name of the class a {@code CONSTANT_Class_info} entry at the index names, or {@code null}. */
    private static String classNameAt(List<ConstantPoolItem> pool, int index) {
        return index >= 1 && index <= pool.size() && pool.get(index - 1) instanceof ClassInfo named
                ? EditPlan.text(pool, named.getNameIndex() & 0xFFFF) : null;
    }

    private void error(String code, String location, String message) {
        add(new RenameProblem(code, RenameProblem.Severity.ERROR, message, location));
    }

    private void add(RenameProblem problem) {
        if (reported.add(problem.code() + "|" + problem.location() + "|" + problem.message())) {
            problems.add(problem);
        }
    }
}
