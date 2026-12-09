package annotate4j.classfile.rename;

import annotate4j.classfile.link.AccessFlags;
import annotate4j.classfile.link.Declaration;
import annotate4j.classfile.link.ExternalClass;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LogicalMember;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.ResolutionState;
import annotate4j.classfile.link.RuntimeView;
import annotate4j.classfile.link.SelectionState;
import annotate4j.classfile.link.Supertypes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The closure of a member over the relations of the JVM specification (plan task 6.1;
 * sections 5.4.5 and 5.4.6): the methods that override it or that it overrides — the
 * override family —, the methods the virtual invocations of the space select for the
 * methods of the family — the selection closure —, and the methods that share
 * a candidate set with one of them — the candidates a virtual machine chooses from
 * arbitrarily, which a renaming keeps whole or refuses. Every member of the closure takes
 * the name the request gives; a member of the closure that is not of the space, or that
 * the mechanism can not rename, is what the checks of the request refuse it for.
 *
 * @author Eugene Savin
 */
final class Families {

    private Families() {
    }

    /**
     * The family of a member: the member itself, every method that overrides it or that it
     * overrides, every method a virtual invocation selects for one of them, and every
     * candidate that shares a set with one of them. The order is the order the closure
     * grows in — the member first, then the members one relation at a time brings, each
     * group in the order of the keys — so that two families of the same space are equal.
     * How each member joined is named in the reasons, when the caller collects them: what
     * a member outside the space joined as decides the code the request is refused with.
     *
     * @param linker  the linker of the space
     * @param seed    the logical key of the member the request names
     * @param links   the selection and candidate links of the space, from {@link #links(Linker)}
     * @param reasons how each member joined, or {@code null}
     * @return the family, a set that keeps the order of its growth
     */
    static Set<MemberKey> family(Linker linker, MemberKey seed, Links links, Map<MemberKey, String> reasons) {
        Set<MemberKey> family = new LinkedHashSet<MemberKey>();
        Set<MemberKey> expanded = new HashSet<MemberKey>();
        Deque<MemberKey> work = new ArrayDeque<MemberKey>();
        Map<MemberKey, String> pendingReasons = new LinkedHashMap<MemberKey, String>();
        if (reasons != null) {
            pendingReasons.put(seed.logical(), "request");
        }
        work.add(seed.logical());
        while (!work.isEmpty()) {
            MemberKey key = work.poll();
            if (!expanded.add(key)) {
                continue;           // a member the closure grew to, and expanded already
            }
            family.add(key);
            if (reasons != null) {
                reasons.putIfAbsent(key, pendingReasons.getOrDefault(key, "override"));
            }
            if (key.isField()) {
                continue;               // fields are not overridden: their family is themselves
            }
            overrides(linker, key, family, work, pendingReasons);
            for (Map.Entry<MemberKey, String> linked : links.of(key).entrySet()) {
                if (!family.contains(linked.getKey())) {
                    if (pendingReasons.putIfAbsent(linked.getKey(), linked.getValue()) == null
                            || pendingReasons.get(linked.getKey()).equals(linked.getValue())) {
                        work.add(linked.getKey());
                    }
                }
            }
        }
        return family;
    }

    /** The family of the member, with the reasons collected nowhere. */
    static Set<MemberKey> family(Linker linker, MemberKey seed, Links links) {
        return family(linker, seed, links, null);
    }

    /**
     * The methods that override the method or that the method overrides: the declarations
     * of the same name and descriptor in the ancestors and in the descendants of its
     * class, which the rule of section 5.4.5 ties to it. A static or a private method has
     * none, and needs none: nothing overrides it and it overrides nothing.
     */
    private static void overrides(Linker linker, MemberKey key, Set<MemberKey> family, Deque<MemberKey> work,
                                  Map<MemberKey, String> pendingReasons) {
        LogicalMember member = linker.member(key.owner(), key.name(), key.descriptor());
        if (member.status() != LogicalMember.Status.FOUND || member.declarations().isEmpty()) {
            return;
        }
        Declaration declared = member.declarations().get(0);
        if (declared.has(AccessFlags.PRIVATE) || declared.has(AccessFlags.STATIC)) {
            return;             // a static or a private method is alone in its family
        }
        for (RuntimeView view : linker.views()) {
            // the ancestors: the class chain above the owner, and the superinterfaces of it and of them
            for (String ancestor : ancestors(linker, view, key.owner())) {
                add(linker, key, ancestor, family, work, pendingReasons);
            }
            // the descendants: every class of the space that is a subtype of the owner
            for (annotate4j.classfile.space.ClassFileEntry selected : view.selected()) {
                if (isSubtype(linker, view, selected.binaryName(), key.owner())) {
                    add(linker, key, selected.binaryName(), family, work, pendingReasons);
                }
            }
        }
    }

    /** The declaration of the member in the class named, when the rule of section 5.4.5 ties it to the member. */
    private static void add(Linker linker, MemberKey key, String otherClass, Set<MemberKey> family, Deque<MemberKey> work,
                            Map<MemberKey, String> pendingReasons) {
        LogicalMember other = linker.member(otherClass, key.name(), key.descriptor());
        if (other.status() != LogicalMember.Status.FOUND || other.declarations().isEmpty()) {
            return;
        }
        Declaration mine = linker.member(key.owner(), key.name(), key.descriptor()).declarations().get(0);
        Declaration theirs = other.declarations().get(0);
        // either direction: the one overrides the other, or the other the one
        boolean overrides = OverrideRulesWrapper.overrides(linker, theirs, mine) || OverrideRulesWrapper.overrides(linker, mine, theirs);
        if (overrides && family.add(theirs.key().logical())) {
            pendingReasons.putIfAbsent(theirs.key().logical(), "override");
            work.add(theirs.key().logical());
        }
    }

    /**
     * The classes of one runtime view that are the owner or its subtypes: the classes the
     * view has a file for. A subtype behind a superclass the provider does not know is
     * found where the walk meets it: the classes of the space are all known.
     */

    /**
     * Every class the owner extends or implements, directly or indirectly, in one runtime
     * view: the class chain above it, and the superinterfaces of it and of them. The
     * classes the space holds are read from the file the view selects; the classes outside
     * it from the provider of external declarations. A class nobody knows ends its branch,
     * and is named in the collector when one is given.
     */
    static List<String> ancestors(Linker linker, RuntimeView view, String owner, Set<String> unknown) {
        List<String> found = new ArrayList<String>();
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.add(owner);
        while (!queue.isEmpty() && met.size() < 1024) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            Supertypes supertypes = supertypes(linker, view, name);
            if (supertypes == null) {
                if (unknown != null && !name.equals(owner)) {
                    unknown.add(name);      // outside the space and unknown to the provider
                }
                continue;           // outside the space and unknown to the provider
            }
            if (supertypes.superclass() != null) {
                queue.add(supertypes.superclass());
            }
            for (String implemented : supertypes.interfaces()) {
                queue.add(implemented);
            }
            if (!name.equals(owner)) {
                found.add(name);
            }
        }
        return found;
    }

    /** The ancestors of the class, with what the walk can not tell collected nowhere. */
    static List<String> ancestors(Linker linker, RuntimeView view, String owner) {
        return ancestors(linker, view, owner, null);
    }

    /** What the class declares above it, in the view: its file, or the class the provider knows. */
    private static Supertypes supertypes(Linker linker, RuntimeView view, String name) {
        annotate4j.classfile.space.ClassFileEntry file = view.effective(name);
        if (file != null) {
            return linker.supertypes(file);
        }
        if (name.startsWith("[")) {
            return null;            // an array type declares no member and has no supertype the walk follows
        }
        ExternalClass external = linker.externals().externalClass(name).orElse(null);
        return external == null ? null : new Supertypes(external.name(), external.accessFlags(), false,
                external.interfaceType(), external.superclass(), external.interfaces(), null, List.of(), List.of());
    }

    /** Whether the class named is the other class or a subtype of it, in the view. */
    static boolean isSubtype(Linker linker, RuntimeView view, String sub, String sup) {
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> met = new HashSet<String>();
        queue.add(sub);
        while (!queue.isEmpty() && met.size() < 1024) {
            String name = queue.poll();
            if (!met.add(name)) {
                continue;
            }
            if (name.equals(sup)) {
                return true;
            }
            Supertypes supertypes = supertypes(linker, view, name);
            if (supertypes == null) {
                continue;
            }
            if (supertypes.superclass() != null) {
                queue.add(supertypes.superclass());
            }
            queue.addAll(supertypes.interfaces());
        }
        return false;
    }

    /**
     * The selection and candidate links of the space: the method a virtual invocation
     * resolves to and the methods it selects for the run-time classes of the space are one
     * family; the candidates of one resolution are one family. Built once per plan, from
     * the snapshot of the linker, with the reason each link stands: a selection link is
     * the relation of section 5.4.6, a candidate link the set a virtual machine chooses
     * from arbitrarily.
     */
    static Links links(Linker linker) {
        Map<MemberKey, Map<MemberKey, String>> links = new LinkedHashMap<MemberKey, Map<MemberKey, String>>();
        for (ResolutionState state : linker.snapshot().resolutions()) {
            if (state.status() == Resolution.Status.CANDIDATES && state.targets().size() > 1) {
                for (MemberKey one : state.targets()) {
                    for (MemberKey other : state.targets()) {
                        if (!one.logical().equals(other.logical())) {
                            link(links, one.logical(), other.logical(), "candidate");
                        }
                    }
                }
            }
        }
        for (SelectionState state : linker.snapshot().selections()) {
            if (state.resolved() == null) {
                continue;
            }
            for (List<MemberKey> selected : state.selected().values()) {
                for (MemberKey method : selected) {
                    link(links, state.resolved().logical(), method.logical(), "selection");
                    link(links, method.logical(), state.resolved().logical(), "selection");
                }
            }
        }
        return new Links(links);
    }

    private static void link(Map<MemberKey, Map<MemberKey, String>> links, MemberKey from, MemberKey to, String reason) {
        links.computeIfAbsent(from, key -> new LinkedHashMap<MemberKey, String>()).putIfAbsent(to, reason);
    }

    /** The selection and candidate links of the space, by the member they tie, with the reason each stands for. */
    record Links(Map<MemberKey, Map<MemberKey, String>> links) {

        /** The members one relation ties the member to, by the reason of the relation. */
        Map<MemberKey, String> of(MemberKey key) {
            Map<MemberKey, String> linked = links.get(key);
            return linked == null ? Map.<MemberKey, String>of() : linked;
        }
    }

    /** The rule of section 5.4.5, asked of the linker for two declarations. */
    private static final class OverrideRulesWrapper {

        private OverrideRulesWrapper() {
        }

        static boolean overrides(Linker linker, Declaration overriding, Declaration overridden) {
            if (overriding.key().name().equals(overridden.key().name())
                    && overriding.key().descriptor().equals(overridden.key().descriptor())) {
                return annotate4j.classfile.link.OverrideRules.canOverride(overriding.entry().binaryName(),
                        overriding.accessFlags(), overridden.entry().binaryName(), overridden.accessFlags(),
                        overriding.key().name(), overriding.key().descriptor(), new Context(linker));
            }
            return false;
        }

        /** What the rule reads from the linker: the superclass of a class, its run-time package, and what it declares. */
        private record Context(Linker linker) implements annotate4j.classfile.link.OverrideContext {

            @Override
            public String superclass(String className) {
                for (RuntimeView view : linker.views()) {
                    annotate4j.classfile.space.ClassFileEntry file = view.effective(className);
                    if (file != null) {
                        return linker.supertypes(file).superclass();
                    }
                }
                ExternalClass external = linker.externals().externalClass(className).orElse(null);
                return external == null ? null : external.superclass();
            }

            @Override
            public String runtimePackage(String className) {
                return annotate4j.classfile.link.OverrideRules.runtimePackage(className);
            }

            @Override
            public int declared(String className, String name, String descriptor) {
                LogicalMember member = linker.member(className, name, descriptor);
                if (member.status() == LogicalMember.Status.FOUND && !member.declarations().isEmpty()) {
                    return member.declarations().get(0).accessFlags();
                }
                ExternalClass external = linker.externals().externalClass(className).orElse(null);
                if (external != null) {
                    annotate4j.classfile.link.ExternalMember found = external.member(name, descriptor).orElse(null);
                    if (found != null) {
                        return found.accessFlags();
                    }
                }
                return -1;
            }
        }
    }
}