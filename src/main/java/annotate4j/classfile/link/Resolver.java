package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The lookup of the JVM specification, section 5.4.3, in the hierarchy of one runtime view
 * (plan task 3.4): a member reference is looked up in the class it names and above it,
 * through the files the view selects for the classes of the space and through the classes
 * the provider knows, until a declaration is found, the hierarchy ends, or a class nobody
 * knows stops the lookup.
 * <p>
 * A lookup of the same (owner, name, descriptor) in a view is made once: the files of a
 * jar share most of their references.
 *
 * @author Eugene Savin
 */
final class Resolver {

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

        static Lookup notFound(String reason) {
            return new Lookup(Resolution.Status.UNRESOLVED, List.of(), reason);
        }
    }

    private final Linker linker;
    private final RuntimeView view;
    private final ExternalDeclarationProvider externals;
    private final Map<String, Lookup> lookups = new HashMap<String, Lookup>();

    Resolver(Linker linker, RuntimeView view) {
        this.linker = linker;
        this.view = view;
        this.externals = linker.externals();
    }

    /** Resolves a member reference of a file: the kind of the reference selects the rule. */
    Resolution resolve(ClassFileEntry entry, int poolIndex, RefKind kind, String owner, String name, String descriptor) {
        String key = kind + " " + owner + " " + name + " " + descriptor;
        Lookup lookup = lookups.computeIfAbsent(key, k -> lookup(kind, owner, name, descriptor));
        boolean ownerInternal = view.effective(owner) != null;
        Resolution.Origin origin;
        List<MemberKey> targets = lookup.targets;
        if (!ownerInternal) {
            origin = Resolution.Origin.EXTERNAL_OWNER;
        } else if (!targets.isEmpty() && owner.equals(targets.get(0).owner()) && targets.get(0).isPhysical()) {
            origin = Resolution.Origin.DECLARED_IN_OWNER;
        } else if (!targets.isEmpty() && targets.stream().anyMatch(MemberKey::isPhysical)) {
            origin = Resolution.Origin.DECLARED_IN_ANCESTOR;
        } else {
            origin = Resolution.Origin.EXTERNAL_ANCESTOR;
        }
        return new Resolution(view, entry, poolIndex, kind, owner, name, descriptor, origin, lookup.status, targets,
                lookup.reason);
    }

    private Lookup lookup(RefKind kind, String owner, String name, String descriptor) {
        if (kind == RefKind.FIELD) {
            return lookupField(owner, name, descriptor);
        }
        return lookupMethod(owner, name, descriptor);
    }

    // ---- fields: section 5.4.3.2 — the class itself, then its superinterfaces, then its superclass ----

    private Lookup lookupField(String owner, String name, String descriptor) {
        ClassFileEntry own = view.effective(owner);
        if (own != null) {
            Declaration declared = linker.info(own).field(name, descriptor);
            if (declared != null) {
                return Lookup.found(declared.key());
            }
        }
        return lookupFieldAbove(owner, name, descriptor, new ArrayList<String>());
    }

    /** Looks a field up above a class: its superclass chain, through the files of the view and the classes the provider knows. */
    private Lookup lookupFieldAbove(String owner, String name, String descriptor, List<String> met) {
        for (String above = superclassOf(owner); above != null && met.size() < 1024; above = superclassOf(above)) {
            if (met.contains(above)) {
                return Lookup.notFound("the superclass chain of " + owner + " is cyclic through " + above);
            }
            met.add(above);
            ClassFileEntry file = view.effective(above);
            if (file != null) {
                Declaration declared = linker.info(file).field(name, descriptor);
                if (declared != null) {
                    return Lookup.found(declared.key());
                }
                continue;
            }
            ExternalClass external = externals.externalClass(above).orElse(null);
            if (external == null) {
                return Lookup.notFound("the class " + above + " is not in the space and the provider does not know it");
            }
            if (external.member(name, descriptor).isPresent()) {
                return Lookup.found(MemberKey.of(above, name, descriptor));
            }
        }
        return Lookup.notFound("no class above " + owner + " declares the field " + name + ":" + descriptor);
    }

    // ---- methods: section 5.4.3.3 — the class itself and its superclasses, then its superinterfaces ----

    private Lookup lookupMethod(String owner, String name, String descriptor) {
        ClassFileEntry own = view.effective(owner);
        if (own != null) {
            Declaration declared = linker.info(own).method(name, descriptor);
            if (declared != null) {
                return Lookup.found(declared.key());
            }
        }
        return lookupMethodAbove(owner, name, descriptor, new ArrayList<String>());
    }

    /** Looks a method up above a class: its superclass chain, through the files of the view and the classes the provider knows. */
    private Lookup lookupMethodAbove(String owner, String name, String descriptor, List<String> met) {
        for (String above = superclassOf(owner); above != null && met.size() < 1024; above = superclassOf(above)) {
            if (met.contains(above)) {
                return Lookup.notFound("the superclass chain of " + owner + " is cyclic through " + above);
            }
            met.add(above);
            ClassFileEntry file = view.effective(above);
            if (file != null) {
                Declaration declared = linker.info(file).method(name, descriptor);
                if (declared != null) {
                    return Lookup.found(declared.key());
                }
                continue;
            }
            ExternalClass external = externals.externalClass(above).orElse(null);
            if (external == null) {
                return Lookup.notFound("the class " + above + " is not in the space and the provider does not know it");
            }
            if (external.member(name, descriptor).isPresent()) {
                return Lookup.found(MemberKey.of(above, name, descriptor));
            }
        }
        return Lookup.notFound("no class above " + owner + " declares the method " + name + ":" + descriptor);
    }

    /** The superclass of a class as the view sees it: {@code null} for {@code java.lang.Object}, for an interface and for a class nobody knows. */
    private String superclassOf(String name) {
        ClassFileEntry file = view.effective(name);
        if (file != null) {
            return linker.info(file).superclass();
        }
        return externals.externalClass(name).map(ExternalClass::superclass).orElse(null);
    }
}
