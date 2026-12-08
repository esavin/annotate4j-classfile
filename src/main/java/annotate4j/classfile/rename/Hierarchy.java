package annotate4j.classfile.rename;

import annotate4j.classfile.link.ExternalClass;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.OverrideContext;
import annotate4j.classfile.link.OverrideRules;
import annotate4j.classfile.link.RuntimeView;
import annotate4j.classfile.link.Supertypes;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The classes of one runtime view under one naming of them (section 4.4.4 of the plan):
 * the space as it is, or as a set of renames would name it — every class of the view by
 * the name it has in that world, with its flags, its superclass and its interfaces, its
 * nest, the classes it permits and the methods it declares, and every class outside the
 * space as the provider of external declarations knows it. A check compares a relation
 * computed in the world before the renaming with the same relation in the world after
 * it; only the names and the packages differ between the two.
 * <p>
 * A class of a multi-release jar is read from the file the view selects for it; a class
 * the view has no file for — one that exists only as versioned files above the runtime
 * of the view — is read from its lowest file, so that every class of the space is a type
 * of every world.
 *
 * @author Eugene Savin
 */
final class Hierarchy implements OverrideContext {

    /**
     * A class or an interface as a world sees it.
     *
     * @param name          the name in the spelling of the world
     * @param known         whether the space or the provider knows the class
     * @param flags         the {@code access_flags}
     * @param interfaceType whether it is an interface
     * @param superclass    the superclass in the spelling of the world, or {@code null}
     * @param interfaces    the direct interfaces in the spelling of the world
     * @param nestHost      the nest host the class names, or {@code null}
     * @param nestMembers   the classes the class lists as the members of its nest
     * @param permitted     the classes the class permits as its direct subclasses or subinterfaces
     */
    record Type(String name, boolean known, int flags, boolean interfaceType, String superclass, List<String> interfaces,
                String nestHost, List<String> nestMembers, List<String> permitted) {

        boolean has(int flag) {
            return known && (flags & flag) == flag;
        }
    }

    /** The interfaces every array type implements (the JVM specification, sections 2.4.7 and 4.4.1). */
    private static final List<String> ARRAY_INTERFACES = List.of("java/lang/Cloneable", "java/io/Serializable");

    private final Linker linker;
    private final RuntimeView view;
    private final ClassRenames names;
    private final boolean after;
    private final Map<String, Type> types = new HashMap<String, Type>();
    private final Map<String, Set<String>> ancestors = new HashMap<String, Set<String>>();

    private Hierarchy(Linker linker, RuntimeView view, ClassRenames names, boolean after) {
        this.linker = linker;
        this.view = view;
        this.names = names;
        this.after = after;
    }

    /** The world before the renaming: the classes under the names they have. */
    static Hierarchy before(Linker linker, RuntimeView view, ClassRenames names) {
        return new Hierarchy(linker, view, names, false);
    }

    /** The world after the renaming: the classes of the space under the names the set gives them. */
    static Hierarchy after(Linker linker, RuntimeView view, ClassRenames names) {
        return new Hierarchy(linker, view, names, true);
    }

    /** The runtime view the world reads its files from. */
    RuntimeView view() {
        return view;
    }

    /**
     * The class or interface of that name in this world.
     *
     * @param name the name in the spelling of the world
     * @return the type; one that is not known when neither the space nor the provider knows the name
     */
    Type type(String name) {
        Type type = types.get(name);
        if (type == null) {
            type = read(name);
            types.put(name, type);
        }
        return type;
    }

    private Type read(String name) {
        if (name.startsWith("[")) {
            return new Type(name, true, 0x0001 | 0x0010 | 0x0400, false, "java/lang/Object", ARRAY_INTERFACES, null,
                    List.of(), List.of());
        }
        String old = after ? names.before(name) : name;
        ClassFileEntry file = view.effective(old);
        if (file == null) {
            ClassNode node = linker.space().node(old);
            file = node == null ? null : node.files().get(0);
        }
        if (file != null) {
            Supertypes declared = linker.supertypes(file);
            return new Type(spelling(old), true, declared.accessFlags(), declared.interfaceType(),
                    declared.superclass() == null ? null : spelling(declared.superclass()), spell(declared.interfaces()),
                    declared.nestHost() == null ? null : spelling(declared.nestHost()), spell(declared.nestMembers()),
                    spell(declared.permittedSubclasses()));
        }
        Optional<ExternalClass> external = linker.externals().externalClass(old);
        if (external.isPresent()) {
            ExternalClass known = external.get();
            return new Type(old, true, known.accessFlags(), known.interfaceType(), known.superclass(), known.interfaces(),
                    null, List.of(), List.of());
        }
        return new Type(name, false, 0, false, null, List.of(), null, List.of(), List.of());
    }

    /** How the world spells a binary name of the original space. */
    private String spelling(String oldName) {
        return after ? names.after(oldName) : oldName;
    }

    private List<String> spell(List<String> oldNames) {
        if (!after || oldNames.isEmpty()) {
            return oldNames;
        }
        List<String> spelled = new ArrayList<String>(oldNames.size());
        for (String oldName : oldNames) {
            spelled.add(names.after(oldName));
        }
        return spelled;
    }

    /**
     * Whether a class or interface is another one or a subtype of it, through its
     * superclass and its interfaces as far as the world knows them.
     *
     * @param sub a name in the spelling of the world
     * @param sup a name in the spelling of the world
     * @return {@code true} when {@code sub} is {@code sup} or below it
     */
    boolean subtype(String sub, String sup) {
        return sub.equals(sup) || ancestors(sub).contains(sup);
    }

    /**
     * Every superclass and every interface of a class or interface, transitively, as far
     * as the world knows them; the class itself is not among them.
     *
     * @param name a name in the spelling of the world
     * @return the ancestors, an immutable set
     */
    Set<String> ancestors(String name) {
        Set<String> known = ancestors.get(name);
        if (known == null) {
            Set<String> met = new HashSet<String>();
            Deque<String> queue = new ArrayDeque<String>();
            queue.add(name);
            while (!queue.isEmpty()) {
                Type type = type(queue.poll());
                if (type.superclass() != null && met.add(type.superclass())) {
                    queue.add(type.superclass());
                }
                for (String implemented : type.interfaces()) {
                    if (met.add(implemented)) {
                        queue.add(implemented);
                    }
                }
            }
            known = Collections.unmodifiableSet(met);
            ancestors.put(name, known);
        }
        return known;
    }

    /**
     * The direct superclass and the direct interfaces of a class.
     *
     * @param name a name in the spelling of the world
     * @return the parents; empty for a class nobody knows and for an array
     */
    List<String> parents(String name) {
        Type type = type(name);
        List<String> parents = new ArrayList<String>(type.interfaces());
        if (type.superclass() != null) {
            parents.add(type.superclass());
        }
        return parents;
    }

    /**
     * The access flags of a field or a method a class or interface declares.
     *
     * @param owner      a name in the spelling of the world
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return the flags, or a negative number when the class is not known or declares no such member
     */
    int memberFlags(String owner, String name, String descriptor) {
        String old = after ? names.before(owner) : owner;
        ClassNode node = linker.space().node(old);
        if (node != null && !node.isModule()) {
            ClassFileEntry file = view.effective(old);
            if (file == null) {
                file = node.files().get(0);
            }
            return linker.declaration(file, name, descriptor).map(declaration -> declaration.accessFlags()).orElse(-1);
        }
        return linker.externals().externalClass(old).flatMap(type -> type.member(name, descriptor))
                .map(member -> member.accessFlags()).orElse(-1);
    }

    /**
     * Whether two classes are of one run-time package in this world: their packages are
     * the same, the classes of one loader being assumed.
     *
     * @param one a name in the spelling of the world
     * @param two a name in the spelling of the world
     * @return {@code true} when the two are of one package
     */
    boolean samePackage(String one, String two) {
        return OverrideRules.runtimePackage(one).equals(OverrideRules.runtimePackage(two));
    }

    @Override
    public String superclass(String className) {
        return type(className).superclass();
    }

    @Override
    public String runtimePackage(String className) {
        return OverrideRules.runtimePackage(className);
    }

    @Override
    public int declared(String className, String name, String descriptor) {
        return memberFlags(className, name, descriptor);
    }
}
