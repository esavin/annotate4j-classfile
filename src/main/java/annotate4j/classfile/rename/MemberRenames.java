package annotate4j.classfile.rename;

import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.ResolutionState;
import annotate4j.classfile.utils.Descriptors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * The final names of the members a set of requests renames (plan task 6.1): the new name
 * of every member the requests name, and of every member the override and the selection
 * of the specification tie to one of them — the family. A member is named by its logical
 * key {@code owner#name:descriptor} when every file of its class is renamed, and by its
 * physical key {@code owner@base#name:descriptor} when one file of a multi-release class
 * is. The map is the one every part of the plan works with: the wishes of the sites, the
 * copies of the {@code NameAndType} entries, and the expected state of the references.
 *
 * @author Eugene Savin
 */
final class MemberRenames {

    /** The new name of every renamed member of the space, by its logical key. */
    private final Map<MemberKey, String> logical;
    /** The new name of the members one file of a multi-release class renames, by their physical key. */
    private final Map<MemberKey, String> physical;
    /**
     * The final name of every member reference of the space that follows a renamed member,
     * by the symbolic key of the reference: {@code owner#name:descriptor}. A reference
     * follows the rename when every resolution it has in every view resolves to members
     * of one family; a reference the views resolve differently, or to members the
     * renaming does not rename, keeps its name.
     */
    private final Map<MemberKey, String> references;

    private MemberRenames(Map<MemberKey, String> logical, Map<MemberKey, String> physical, Map<MemberKey, String> references) {
        this.logical = Map.copyOf(logical);
        this.physical = Map.copyOf(physical);
        this.references = Map.copyOf(references);
    }

    /** Nothing is renamed: the map the plan of a set without member requests works with. */
    static MemberRenames none() {
        return new MemberRenames(Map.of(), Map.of(), Map.of());
    }

    /**
     * The map of the renames the requests make: the names of the families, the names of
     * the physical declarations, and the names the references follow. A reference follows
     * the rename when every view that resolves it resolves it to members of one family —
     * a reference the views resolve differently, or that a view does not resolve at all,
     * keeps its name.
     *
     * @param logical  the new name of every renamed member, by its logical key
     * @param physical the new name of every member one file renames, by its physical key
     * @param linker   the linker of the space the requests were made against
     * @return the map
     */
    static MemberRenames of(Map<MemberKey, String> logical, Map<MemberKey, String> physical, Linker linker) {
        Map<MemberKey, String> references = new LinkedHashMap<MemberKey, String>();
        if (!logical.isEmpty() || !physical.isEmpty()) {
            Map<MemberKey, List<String>> perReference = new LinkedHashMap<MemberKey, List<String>>();
            for (ResolutionState state : linker.snapshot().resolutions()) {
                MemberKey symbolic = MemberKey.of(state.owner(), state.name(), state.descriptor());
                String name = finalName(state.targets(), logical, physical);
                perReference.computeIfAbsent(symbolic, key -> new ArrayList<String>()).add(name);
            }
            for (Map.Entry<MemberKey, List<String>> reference : perReference.entrySet()) {
                java.util.Set<String> names = new java.util.LinkedHashSet<String>(reference.getValue());
                if (names.size() == 1 && names.iterator().next() != null) {
                    references.put(reference.getKey(), names.iterator().next());
                }
            }
        }
        return new MemberRenames(logical, physical, references);
    }

    /**
     * The one name every target of a resolution takes, or {@code null} when the
     * resolution names nothing renamed: a target the renaming renames gives its new name,
     * a target it does not rename keeps its name.
     */
    private static String finalName(List<MemberKey> targets, Map<MemberKey, String> logical,
                                    Map<MemberKey, String> physical) {
        String name = null;
        for (MemberKey target : targets) {
            String renamed = physical.get(target);
            if (renamed == null) {
                renamed = logical.get(target.logical());
            }
            if (renamed == null) {
                renamed = target.name();
            }
            if (name == null) {
                name = renamed;
            } else if (!name.equals(renamed)) {
                return null;        // the candidates disagree: the reference keeps its name
            }
        }
        return targets.isEmpty() ? null : name;
    }

    /**
     * Whether the member of the logical key is renamed.
     *
     * @param key the logical key of a member
     * @return {@code true} when it gets another name
     */
    boolean renames(MemberKey key) {
        return logical.containsKey(key.logical());
    }

    /**
     * The new name of the member a declaration declares: by the physical key first —
     * a member one file of a multi-release class renames —, then by the logical key.
     *
     * @param key the key of the declaration, physical inside the space
     * @return the new name, or {@code null} when the member keeps its name
     */
    String after(MemberKey key) {
        String name = physical.get(key);
        if (name != null) {
            return name;
        }
        return logical.get(key.logical());
    }

    /**
     * The name a member reference follows: the new name of the member every view resolves
     * it to, or {@code null} when the reference keeps its name.
     *
     * @param owner      the binary name of the class the reference names
     * @param name       the name the reference spells
     * @param descriptor the descriptor the reference spells
     * @return the new name, or {@code null}
     */
    String afterReference(String owner, String name, String descriptor) {
        return references.get(MemberKey.of(owner, name, descriptor));
    }

    /**
     * The members of the map, by their logical key, in the order the requests and the
     * families gave.
     *
     * @return the keys
     */
    Set<MemberKey> keys() {
        Set<MemberKey> keys = new LinkedHashSet<MemberKey>();
        keys.addAll(logical.keySet());
        keys.addAll(physical.keySet());
        return keys;
    }

    /**
     * The state of every reference the renaming expects: the snapshot before the renaming
     * with the classes, the descriptors and the names of the members mapped.
     *
     * @param classes the final names of the classes
     * @return the mapping of every member
     */
    UnaryOperator<MemberKey> mapper(ClassRenames classes) {
        return key -> {
            String owner = ownerAfter(key.owner(), classes);
            String descriptor = Descriptors.rewrite(key.descriptor(), classes.function()).orElse(key.descriptor());
            String name = nameAfter(key);
            MemberKey renamed = MemberKey.of(owner, name, descriptor);
            return key.isPhysical() ? renamed.in(key.entryVersion()) : renamed;
        };
    }

    /** The name a member key takes in the expected state: a declaration by its family, a reference by the resolutions it had. */
    private String nameAfter(MemberKey key) {
        if (key.isPhysical()) {
            String name = physical.get(key);
            if (name != null) {
                return name;
            }
        }
        String name = logical.get(key.logical());
        if (name != null) {
            return name;
        }
        // a reference: the name every resolution of the space before the renaming took the reference to
        String reference = references.get(key.logical());
        return reference == null ? key.name() : reference;
    }

    private static String ownerAfter(String owner, ClassRenames classes) {
        if (owner.startsWith("[")) {
            return Descriptors.rewrite(owner, classes.function()).orElse(owner);
        }
        return classes.after(owner);
    }

    /**
     * The old keys of the renames, in the order of the requests and of the families: the
     * key of every member the set renames, logical or physical as the request addressed it.
     *
     * @return the keys
     */
    List<MemberKey> olds() {
        List<MemberKey> olds = new ArrayList<MemberKey>();
        olds.addAll(logical.keySet());
        olds.addAll(physical.keySet());
        return olds;
    }
}
