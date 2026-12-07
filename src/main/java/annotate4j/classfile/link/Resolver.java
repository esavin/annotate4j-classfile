package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The lookup of the JVM specification, section 5.4.3, and the selection of section 5.4.6,
 * in the hierarchy of one runtime view (plan task 3.4). The hierarchy is walked through
 * the files the view selects for the classes of the space and through the classes the
 * provider knows, as if they were one: every class or interface is a {@link Type} that
 * answers the same questions whatever it comes from.
 * <p>
 * A lookup of the same (owner, kind, name, descriptor) in a view is made once: the files
 * of a jar share most of their references.
 * <p>
 * The rules, as the specification writes them:
 * <ul>
 * <li><b>Field</b> (5.4.3.2): the class itself, then its direct superinterfaces,
 * recursively, then its superclass, recursively.</li>
 * <li><b>Method</b> (5.4.3.3): an interface as the owner is refused; then the class and
 * its superclasses — a class that declares exactly one method of the name and it is
 * signature polymorphic resolves to it whatever the descriptor; then the superinterfaces:
 * the one maximally-specific non-abstract method, or — the specification lets a machine
 * choose arbitrarily — every method declared by a superinterface, kept as a set.</li>
 * <li><b>Interface method</b> (5.4.3.4): a class as the owner is refused; the interface
 * itself; a public non-static method of {@code Object}; then its superinterfaces as
 * above. A private or static method of a superinterface is never inherited.</li>
 * </ul>
 * A class nobody knows ends a chain: the lookup can not tell whether the member is there,
 * and says so.
 *
 * @author Eugene Savin
 */
final class Resolver {

    /** A guard against a cyclic hierarchy, which no virtual machine would load. */
    private static final int MAX_CHAIN = 1024;

    /** Where {@code superinterfacesOf} notes the interface, and the class above the owner, that nobody knows. */
    private static final int UNKNOWN_INTERFACE = 0;
    private static final int UNKNOWN_CLASS = 1;

    /** What a lookup ended with. */
    static final class Lookup {
        final Resolution.Status status;
        final List<MemberKey> targets;
        final String reason;

        Lookup(Resolution.Status status, List<MemberKey> targets, String reason) {
            this.status = status;
            this.targets = List.copyOf(targets);
            this.reason = reason;
        }

        static Lookup found(MemberKey target) {
            return new Lookup(Resolution.Status.RESOLVED, List.of(target), null);
        }

        static Lookup candidates(List<MemberKey> targets) {
            return new Lookup(Resolution.Status.CANDIDATES, targets, null);
        }

        static Lookup notFound(String reason) {
            return new Lookup(Resolution.Status.UNRESOLVED, List.of(), reason);
        }
    }

    /** A declaration the lookup met: its key (physical inside the space), its flags and its declaring class or interface. */
    record Found(MemberKey key, int flags, String declaring) {

        boolean has(int flag) {
            return AccessFlags.has(flags, flag);
        }

        boolean isStatic() {
            return has(AccessFlags.STATIC);
        }

        boolean isPrivate() {
            return has(AccessFlags.PRIVATE);
        }

        boolean isAbstract() {
            return has(AccessFlags.ABSTRACT);
        }
    }

    /** A class or an interface as the view sees it, or one nobody knows. */
    private abstract static class Type {
        abstract String name();

        abstract boolean known();

        abstract boolean isInterface();

        abstract int flags();

        /** The superclass, or {@code null}: none, or not known. */
        abstract String superclass();

        abstract List<String> interfaces();

        /** The member declared with exactly that name and descriptor, or {@code null}. */
        abstract Found declared(String name, String descriptor);

        /** The one signature-polymorphic method declared under the name, when it is the only one of that name, or {@code null}. */
        abstract Found polymorphic(String name);

        boolean isFinal() {
            return AccessFlags.has(flags(), AccessFlags.FINAL);
        }
    }

    /** The unknown type: every question is answered with nothing. */
    private static final class Unknown extends Type {
        @Override
        String name() {
            return "?";
        }

        @Override
        boolean known() {
            return false;
        }

        @Override
        boolean isInterface() {
            return false;
        }

        @Override
        int flags() {
            return 0;
        }

        @Override
        String superclass() {
            return null;
        }

        @Override
        List<String> interfaces() {
            return List.of();
        }

        @Override
        Found declared(String name, String descriptor) {
            return null;
        }

        @Override
        Found polymorphic(String name) {
            return null;
        }
    }

    /** A file of the space as the view selects it for its class. */
    private final class EntryType extends Type {
        private final EntryInfo info;

        EntryType(EntryInfo info) {
            this.info = info;
        }

        @Override
        String name() {
            return info.name();
        }

        @Override
        boolean known() {
            return true;
        }

        @Override
        boolean isInterface() {
            return info.interfaceType();
        }

        @Override
        int flags() {
            return info.accessFlags();
        }

        @Override
        String superclass() {
            return info.superclass();
        }

        @Override
        List<String> interfaces() {
            return info.interfaces();
        }

        @Override
        Found declared(String memberName, String descriptor) {
            Declaration declaration = descriptor.startsWith("(") ? info.method(memberName, descriptor)
                    : info.field(memberName, descriptor);
            return declaration == null ? null : new Found(declaration.key(), declaration.accessFlags(), info.name());
        }

        @Override
        Found polymorphic(String memberName) {
            return null;       // no class of the space declares a signature-polymorphic method
        }
    }

    /** A class or an interface outside the space, as the provider read it. */
    private static final class ExternalType extends Type {
        private final ExternalClass type;

        ExternalType(ExternalClass type) {
            this.type = type;
        }

        @Override
        String name() {
            return type.name();
        }

        @Override
        boolean known() {
            return true;
        }

        @Override
        boolean isInterface() {
            return type.interfaceType();
        }

        @Override
        int flags() {
            return type.accessFlags();
        }

        @Override
        String superclass() {
            return type.superclass();
        }

        @Override
        List<String> interfaces() {
            return type.interfaces();
        }

        @Override
        Found declared(String memberName, String descriptor) {
            return type.member(memberName, descriptor)
                    .map(member -> new Found(MemberKey.of(type.name(), memberName, descriptor), member.accessFlags(), type.name()))
                    .orElse(null);
        }

        @Override
        Found polymorphic(String memberName) {
            // the rule asks for exactly one method of the name: the member is polymorphic only when it is the only one
            int ofTheName = 0;
            for (ExternalMember member : type.members()) {
                if (member.isMethod() && member.name().equals(memberName)) {
                    ofTheName++;
                }
            }
            if (ofTheName != 1) {
                return null;
            }
            return type.polymorphic(memberName)
                    .map(member -> new Found(MemberKey.of(type.name(), memberName, member.descriptor()), member.accessFlags(),
                            type.name()))
                    .orElse(null);
        }
    }

    private final Linker linker;
    private final RuntimeView view;
    private final ExternalDeclarationProvider externals;
    private final Map<String, Lookup> lookups = new HashMap<String, Lookup>();
    private final Map<String, Type> types = new HashMap<String, Type>();
    private final Type unknown = new Unknown();

    Resolver(Linker linker, RuntimeView view) {
        this.linker = linker;
        this.view = view;
        this.externals = linker.externals();
    }

    // ---- the resolution of a reference ----

    /**
     * Resolves a member reference of a file: the kind of the reference selects the rule,
     * and the result says what the rules found and where the member is declared in the space.
     */
    Resolution resolve(ClassFileEntry entry, int poolIndex, RefKind kind, String owner, String name, String descriptor) {
        Lookup lookup;
        if (owner == null || name == null || descriptor == null) {
            lookup = Lookup.notFound("the reference leads nowhere in the constant pool: its class, name or descriptor is not"
                    + " a readable entry");
        } else {
            lookup = lookups.computeIfAbsent(kind + " " + owner + " " + name + " " + descriptor,
                    key -> lookup(kind, owner, name, descriptor));
        }
        Resolution.Origin origin = Resolution.Origin.EXTERNAL_OWNER;
        ClassFileEntry own = owner == null ? null : view.effective(owner);
        if (own != null && name != null && descriptor != null) {
            // where the member the reference names is declared in the space: the four outcomes of the audit of the plan
            if (declares(linker.info(own), kind, name, descriptor)) {
                origin = Resolution.Origin.DECLARED_IN_OWNER;
            } else if (declaredAboveInSpace(own, kind, name, descriptor)) {
                origin = Resolution.Origin.DECLARED_IN_ANCESTOR;
            } else {
                origin = Resolution.Origin.EXTERNAL_ANCESTOR;
            }
        }
        return new Resolution(view, entry, poolIndex, kind, owner, name, descriptor, origin, lookup.status, lookup.targets,
                lookup.reason);
    }

    /** Whether the file declares the member the kind of the reference asks for: a field, or a method — constructors and the initializer included. */
    private static boolean declares(EntryInfo info, RefKind kind, String name, String descriptor) {
        return (kind == RefKind.FIELD ? info.field(name, descriptor) : info.method(name, descriptor)) != null;
    }

    /**
     * Whether a class or interface of the space above the owner declares the member: what
     * the audit of the plan counted as "declared in an inside ancestor". This is a
     * property of the reference, not of the lookup: a method that a superclass outside
     * the space declares is found by the rules of the specification before one that an
     * interface inside the space declares, and the reference still names a member that the
     * space declares.
     */
    private boolean declaredAboveInSpace(ClassFileEntry own, RefKind kind, String name, String descriptor) {
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.add(own.binaryName());
        while (!queue.isEmpty() && met.size() < MAX_CHAIN) {
            String typeName = queue.poll();
            ClassFileEntry file = view.effective(typeName);
            if (file == null || !met.add(typeName)) {
                continue;           // outside the space, or met already
            }
            EntryInfo info = linker.info(file);
            if (!file.equals(own) && declares(info, kind, name, descriptor)) {
                return true;
            }
            if (info.superclass() != null) {
                queue.add(info.superclass());
            }
            queue.addAll(info.interfaces());
        }
        return false;
    }

    private Lookup lookup(RefKind kind, String owner, String name, String descriptor) {
        return switch (kind) {
            case FIELD -> lookupField(owner, name, descriptor);
            case METHOD -> lookupMethod(owner, name, descriptor);
            case INTERFACE_METHOD -> lookupInterfaceMethod(owner, name, descriptor);
        };
    }

    // ---- fields, section 5.4.3.2 ----

    private Lookup lookupField(String owner, String name, String descriptor) {
        FieldSearch search = new FieldSearch(name, descriptor);
        Found found = fieldIn(owner, search, new HashSet<String>());
        if (found != null) {
            return Lookup.found(found.key());
        }
        if (search.unknown != null) {
            return Lookup.notFound("the class " + search.unknown + " is not in the space and the provider does not know it,"
                    + " so the field " + name + ":" + descriptor + " may be declared there");
        }
        return Lookup.notFound("no class or interface above " + owner + " declares the field " + name + ":" + descriptor);
    }

    /** A field lookup in progress: the member looked for, and the first class nobody knows that the lookup met. */
    private static final class FieldSearch {
        private final String name;
        private final String descriptor;
        private String unknown;

        FieldSearch(String name, String descriptor) {
            this.name = name;
            this.descriptor = descriptor;
        }
    }

    /**
     * The declaration of the field in the type or above it, or {@code null}: the type
     * itself, then its direct superinterfaces recursively, then its superclass. A class
     * nobody knows ends the search where it is met, and is remembered.
     */
    private Found fieldIn(String className, FieldSearch search, Set<String> met) {
        Type type = type(className);
        if (!type.known()) {
            if (search.unknown == null) {
                search.unknown = className;
            }
            return null;
        }
        if (!met.add(type.name()) || met.size() > MAX_CHAIN) {
            return null;
        }
        Found declared = type.declared(search.name, search.descriptor);
        if (declared != null) {
            return declared;
        }
        for (String implemented : type.interfaces()) {
            Found found = fieldIn(implemented, search, met);
            if (found != null) {
                return found;
            }
        }
        return type.superclass() == null ? null : fieldIn(type.superclass(), search, met);
    }

    // ---- methods, section 5.4.3.3 ----

    private Lookup lookupMethod(String owner, String name, String descriptor) {
        Type type = type(owner);
        if (!type.known()) {
            return Lookup.notFound("the class " + owner + " is not in the space and the provider does not know it");
        }
        if (type.isInterface()) {
            return Lookup.notFound("the method reference names " + owner + ", which is an interface (the JVM specification,"
                    + " section 5.4.3.3)");
        }
        // the class and its superclasses; the name of each is kept, because a class nobody knows has no type to name it
        String current = owner;
        for (int depth = 0; current != null; depth++) {
            Type clazz = type(current);
            if (!clazz.known()) {
                return Lookup.notFound("the superclass " + current + " of the chain of " + owner + " is not in the space"
                        + " and the provider does not know it, so the method " + name + ":" + descriptor
                        + " may be declared there");
            }
            Found polymorphic = clazz.polymorphic(name);
            if (polymorphic != null) {
                return Lookup.found(polymorphic.key());
            }
            Found declared = clazz.declared(name, descriptor);
            if (declared != null) {
                return Lookup.found(declared.key());
            }
            current = clazz.superclass() == null || depth > MAX_CHAIN ? null : clazz.superclass();
        }
        // the superinterfaces
        return inSuperinterfaces(type(owner), name, descriptor);
    }

    // ---- interface methods, section 5.4.3.4 ----

    private Lookup lookupInterfaceMethod(String owner, String name, String descriptor) {
        Type type = type(owner);
        if (!type.known()) {
            return Lookup.notFound("the interface " + owner + " is not in the space and the provider does not know it");
        }
        if (!type.isInterface()) {
            return Lookup.notFound("the interface method reference names " + owner + ", which is not an interface (the JVM"
                    + " specification, section 5.4.3.4)");
        }
        Found declared = type.declared(name, descriptor);
        if (declared != null) {
            return Lookup.found(declared.key());
        }
        Type object = type("java/lang/Object");
        Found fallback = object.known() ? object.declared(name, descriptor) : null;
        if (fallback != null && fallback.has(AccessFlags.PUBLIC) && !fallback.isStatic()) {
            return Lookup.found(fallback.key());
        }
        return inSuperinterfaces(type, name, descriptor);
    }

    /**
     * The methods a superinterface declares with the name and the descriptor, without the
     * private and the static ones, which are not inherited: one maximally-specific
     * non-abstract method resolves; several to choose from arbitrarily are a candidate set.
     */
    private Lookup inSuperinterfaces(Type owner, String name, String descriptor) {
        String[] unknown = new String[2];
        Map<String, Found> declaring = new LinkedHashMap<String, Found>();
        for (String superinterface : superinterfacesOf(owner, unknown)) {
            Type type = type(superinterface);
            Found method = type.known() ? type.declared(name, descriptor) : null;
            if (method != null && !method.isPrivate() && !method.isStatic()) {
                declaring.putIfAbsent(superinterface, method);
            }
        }
        if (declaring.isEmpty()) {
            String why = "no superinterface of " + owner.name() + " declares the method " + name + ":" + descriptor;
            if (unknown[UNKNOWN_INTERFACE] != null) {
                why = "the superinterface " + unknown[UNKNOWN_INTERFACE] + " of " + owner.name() + " is not in the space"
                        + " and the provider does not know it, so the method " + name + ":" + descriptor
                        + " may be declared there";
            } else if (unknown[UNKNOWN_CLASS] != null) {
                why = "the superclass " + unknown[UNKNOWN_CLASS] + " of " + owner.name() + " is not in the space and the"
                        + " provider does not know it, so the interfaces it implements, which may declare the method "
                        + name + ":" + descriptor + ", can not be searched";
            }
            return Lookup.notFound(why);
        }
        List<String> maximallySpecific = new ArrayList<String>();
        for (String declared : declaring.keySet()) {
            boolean overridden = false;
            for (String other : declaring.keySet()) {
                if (!other.equals(declared) && isSubinterface(other, declared)) {
                    overridden = true;
                }
            }
            if (!overridden) {
                maximallySpecific.add(declared);
            }
        }
        List<MemberKey> nonAbstract = new ArrayList<MemberKey>();
        for (String declared : maximallySpecific) {
            if (!declaring.get(declared).isAbstract()) {
                nonAbstract.add(declaring.get(declared).key());
            }
        }
        if (nonAbstract.size() == 1) {
            return Lookup.found(nonAbstract.get(0));
        }
        List<MemberKey> candidates = new ArrayList<MemberKey>();
        for (Found method : declaring.values()) {
            candidates.add(method.key());
        }
        return Lookup.candidates(candidates);
    }

    /**
     * Every interface the type implements directly or indirectly — for an interface, its
     * own superinterfaces — in the order they are met from the type; the type itself is
     * not in the list. An interface or a class above the type that nobody knows is noted
     * by name: an interface it would have added may be missed.
     */
    private List<String> superinterfacesOf(Type owner, String[] unknown) {
        List<String> all = new ArrayList<String>();
        Deque<String> queue = new ArrayDeque<String>();
        // the interfaces of the type and of every class above it
        Set<String> classes = new HashSet<String>();
        for (Type type = owner; type != null; ) {
            queue.addAll(type.interfaces());
            String above = type.superclass();
            if (above == null || classes.size() > MAX_CHAIN) {
                break;
            }
            type = type(above);
            if (!type.known()) {
                // a class nobody knows: the interfaces it implements can not be searched
                if (unknown[UNKNOWN_CLASS] == null) {
                    unknown[UNKNOWN_CLASS] = above;
                }
                break;
            }
            if (!classes.add(above)) {
                break;          // a cyclic chain of classes
            }
        }
        // and what they extend
        Set<String> met = new HashSet<String>();
        while (!queue.isEmpty() && met.size() < MAX_CHAIN) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            if (!name.equals(owner.name())) {
                all.add(name);
            }
            Type superinterface = type(name);
            if (!superinterface.known()) {
                if (unknown[UNKNOWN_INTERFACE] == null) {
                    unknown[UNKNOWN_INTERFACE] = name;
                }
            } else {
                queue.addAll(superinterface.interfaces());
            }
        }
        return all;
    }

    /** Whether {@code sub} is a subinterface of {@code sup}, strictly: whether it extends it directly or indirectly. */
    private boolean isSubinterface(String sub, String sup) {
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.addAll(type(sub).interfaces());
        while (!queue.isEmpty() && met.size() < MAX_CHAIN) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            if (name.equals(sup)) {
                return true;
            }
            Type type = type(name);
            if (type.known()) {
                queue.addAll(type.interfaces());
            }
        }
        return false;
    }

    /** Whether {@code sub} is the same class or interface as {@code sup}, or a subtype of it: through its superclass and its interfaces. */
    boolean isSubtype(String sub, String sup) {
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.add(sub);
        while (!queue.isEmpty() && met.size() < MAX_CHAIN) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            if (name.equals(sup)) {
                return true;
            }
            Type type = type(name);
            if (!type.known()) {
                continue;
            }
            if (type.superclass() != null) {
                queue.add(type.superclass());
            }
            queue.addAll(type.interfaces());
        }
        return false;
    }

    // ---- selection, section 5.4.6 ----

    /**
     * What a virtual invocation selects for every class of the space that the method may
     * run on: the classes of the view that are subtypes of the class the reference names.
     */
    Selection select(Invocation invocation, Resolution resolution) {
        Type owner = type(invocation.owner());
        boolean externalPossible = !owner.known() || owner.isInterface() || !owner.isFinal();
        Map<String, List<MemberKey>> selected = new TreeMap<String, List<MemberKey>>();
        if (invocation.isVirtual() && resolution.status() != Resolution.Status.UNRESOLVED) {
            // a resolved method, or every method of a candidate set the specification lets a machine choose from
            List<Found> resolved = new ArrayList<Found>();
            for (MemberKey target : resolution.targets()) {
                Found method = declarationOf(target);
                if (method != null) {
                    resolved.add(method);
                }
            }
            for (ClassFileEntry runtimeClass : view.selected()) {
                // the run-time class of an object is a class, never an interface
                if (!linker.info(runtimeClass).interfaceType() && isSubtype(runtimeClass.binaryName(), invocation.owner())) {
                    Set<MemberKey> methods = new TreeSet<MemberKey>();
                    for (Found method : resolved) {
                        methods.addAll(selectFor(type(runtimeClass.binaryName()), invocation, method));
                    }
                    selected.put(runtimeClass.binaryName(), List.copyOf(methods));
                }
            }
        }
        return new Selection(view, invocation.site(), resolution,
                Collections.unmodifiableSortedMap(new TreeMap<String, List<MemberKey>>(selected)), externalPossible);
    }

    /** The declaration a resolution names: in the space, or outside it through the provider. */
    private Found declarationOf(MemberKey key) {
        Type type = type(key.owner());
        return type.known() ? type.declared(key.name(), key.descriptor()) : null;
    }

    /**
     * The selected method of section 5.4.6 for one run-time class: a private resolved
     * method is the selected method; otherwise the class and its superclasses hold the
     * first declaration of an instance method that can override the resolved method, and
     * failing that exactly one maximally-specific non-abstract superinterface method is.
     * One key: the selection. None: the method is not implemented — an
     * {@code AbstractMethodError} at run time. Several: the specification refuses to
     * choose — an {@code IncompatibleClassChangeError} at run time.
     */
    private List<MemberKey> selectFor(Type runtimeClass, Invocation invocation, Found resolved) {
        if (resolved == null) {
            return List.of();
        }
        if (resolved.isPrivate()) {
            return List.of(resolved.key());     // the resolved method is the selected method
        }
        if (resolved.isStatic()) {
            return List.of();                   // a virtual invocation of a static method can not run
        }
        for (Type type = runtimeClass; type != null; type = type.superclass() == null ? null : type(type.superclass())) {
            if (!type.known()) {
                return List.of();               // beyond what the linker can see: it can not tell
            }
            Found candidate = type.declared(invocation.name(), invocation.descriptor());
            if (candidate != null && !candidate.isStatic() && !candidate.isPrivate() && canOverride(candidate, resolved)) {
                return List.of(candidate.key());
            }
        }
        String[] unknown = new String[2];
        List<Found> maximallySpecific = new ArrayList<Found>();
        for (String superinterface : superinterfacesOf(runtimeClass, unknown)) {
            Type type = type(superinterface);
            Found candidate = type.known() ? type.declared(invocation.name(), invocation.descriptor()) : null;
            if (candidate != null && !candidate.isPrivate() && !candidate.isStatic()
                    && maximallySpecific.stream().noneMatch(other -> isSubinterface(other.declaring(), candidate.declaring()))) {
                // a method declared by a subinterface of another declaring interface is the more specific one
                maximallySpecific.removeIf(other -> isSubinterface(candidate.declaring(), other.declaring()));
                maximallySpecific.add(candidate);
            }
        }
        List<MemberKey> selected = new ArrayList<MemberKey>();
        for (Found candidate : maximallySpecific) {
            if (!candidate.isAbstract()) {
                selected.add(candidate.key());
            }
        }
        return List.copyOf(selected);
    }

    /**
     * Whether an instance method can override another (section 5.4.5): the overriding
     * method is not private; the overridden one is public, or protected, or has the
     * default access and is declared in the same run-time package — or, transitively, a
     * public or protected method of a class between the two, in the package of the
     * overridden one, makes the two meet.
     */
    private boolean canOverride(Found overriding, Found overridden) {
        if (overriding.isPrivate() || overriding.isStatic() || overridden.isStatic() || overridden.isPrivate()) {
            return false;
        }
        int level = AccessFlags.level(overridden.flags());
        if (level == AccessFlags.PUBLIC || level == AccessFlags.PROTECTED) {
            return true;
        }
        if (level == AccessFlags.PRIVATE) {
            return false;
        }
        String overriddenPackage = runtimePackage(overridden.declaring());
        if (runtimePackage(overriding.declaring()).equals(overriddenPackage)) {
            return true;
        }
        // the transitive case: a public or protected method mB of a class B strictly between the declaring classes,
        // in the package of the overridden method — mB overrides it there, and the overriding method overrides mB
        Type between = type(overriding.declaring());
        for (int depth = 0; between.known() && between.superclass() != null && depth < MAX_CHAIN; depth++) {
            between = type(between.superclass());
            if (!between.known() || between.name().equals(overridden.declaring())) {
                break;
            }
            Found method = between.declared(overriding.key().name(), overriding.key().descriptor());
            if (method != null && !method.isPrivate() && !method.isStatic()
                    && AccessFlags.level(method.flags()) != 0 && AccessFlags.level(method.flags()) != AccessFlags.PRIVATE
                    && runtimePackage(method.declaring()).equals(overriddenPackage)) {
                return true;
            }
        }
        return false;
    }

    /** The run-time package of a class: its package, the classes of one loader being assumed. */
    private static String runtimePackage(String binaryName) {
        int slash = binaryName.lastIndexOf('/');
        return slash < 0 ? "" : binaryName.substring(0, slash);
    }

    // ---- the types of the view ----

    /** The interfaces every array type implements (the JVM specification, sections 2.4.7 and 4.4.1). */
    private static final List<String> ARRAY_INTERFACES = List.of("java/lang/Cloneable", "java/io/Serializable");

    /** An array type as a class outside the space. */
    private static ExternalClass arrayType(String name) {
        return ExternalClass.builder(name).flags(AccessFlags.PUBLIC | AccessFlags.FINAL | AccessFlags.ABSTRACT).array()
                .superclass("java/lang/Object").interfaces(ARRAY_INTERFACES.toArray(new String[0])).build();
    }

    /** The class or interface as the view sees it: the file it selects, the class the provider knows, or the unknown type. */
    private Type type(String name) {
        if (name == null) {
            return unknown;
        }
        return types.computeIfAbsent(name, n -> {
            ClassFileEntry file = view.effective(n);
            if (file != null) {
                return new EntryType(linker.info(file));
            }
            // an array type is a class whatever its component: Object is its superclass, it declares no member
            ExternalClass external = n.startsWith("[") ? arrayType(n) : externals.externalClass(n).orElse(null);
            return external == null ? unknown : new ExternalType(external);
        });
    }
}
