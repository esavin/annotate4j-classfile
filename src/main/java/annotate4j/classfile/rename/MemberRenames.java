package annotate4j.classfile.rename;

import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.ResolutionState;
import annotate4j.classfile.link.SiteRef;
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
    /** The new name of the components of the records the set renames, by the key of the component. */
    private final Map<MemberKey, String> components;
    /**
     * The name every resolution of one reference takes, by the place of the reference and
     * the runtime of the view that resolved it: the reference at one place may resolve to
     * the member of another file of its class in another view, and the views of
     * a physically renamed member take different names.
     */
    private final Map<Place, String> references;

    private MemberRenames(Map<MemberKey, String> logical, Map<MemberKey, String> physical,
                          Map<MemberKey, String> components, Map<Place, String> references) {
        this.logical = Map.copyOf(logical);
        this.physical = Map.copyOf(physical);
        this.components = Map.copyOf(components);
        this.references = Map.copyOf(references);
    }

    /** Nothing is renamed: the map the plan of a set without member requests works with. */
    static MemberRenames none() {
        return new MemberRenames(Map.of(), Map.of(), Map.of(), Map.of());
    }

    /**
     * The map of the renames the requests make: the names of the families, the names of
     * the physical declarations, and the name every resolution of every reference of the
     * space takes — the name of the member the view resolves the reference to, when that
     * member is renamed.
     *
     * @param logical  the new name of every renamed member, by its logical key
     * @param physical the new name of every member one file renames, by its physical key
     * @param linker   the linker of the space the requests were made against
     * @return the map
     */
    static MemberRenames of(Map<MemberKey, String> logical, Map<MemberKey, String> physical,
                            Map<MemberKey, String> components, Linker linker) {
        Map<Place, String> references = new LinkedHashMap<Place, String>();
        if (!logical.isEmpty() || !physical.isEmpty()) {
            for (ResolutionState state : linker.snapshot().resolutions()) {
                String name = finalName(state.targets(), logical, physical);
                if (name != null) {
                    references.put(new Place(state.site(), state.runtime()), name);
                }
            }
        }
        return new MemberRenames(logical, physical, components, references);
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
     * The new name of the component of a record, or {@code null} when the component keeps
     * its name.
     *
     * @param key the key of the component: {@code owner#name:type}
     * @return the new name, or {@code null}
     */
    String afterComponent(MemberKey key) {
        return components.get(key);
    }

    /**
     * The new name of the renamed family that a member of the name with the descriptor
     * belongs to — the SAM of a call site of {@code LambdaMetafactory} is the pair of the
     * name the call site spells and the method type of its first argument —, or
     * {@code null} when no family matches, or more than one with different names.
     *
     * @param name       the name the call site spells
     * @param descriptor the descriptor the method type of the call site spells
     * @return the new name of the SAM, or {@code null}
     */
    String samName(String name, String descriptor) {
        String found = null;
        for (Map.Entry<MemberKey, String> key : logical.entrySet()) {
            if (key.getKey().name().equals(name) && key.getKey().descriptor().equals(descriptor)) {
                if (found == null) {
                    found = key.getValue();
                } else if (!found.equals(key.getValue())) {
                    return null;        // two families: the call site keeps its name, and the rehearsal decides
                }
            }
        }
        return found;
    }

    /**
     * Whether the family of a member of that name is renamed, whatever descriptor: what
     * a bootstrap of the class library that the mechanism can not read would be touching.
     *
     * @param name the name of the member
     * @return {@code true} when a renamed member of the space carries the name
     */
    boolean renamesName(String name) {
        for (MemberKey key : logical.keySet()) {
            if (key.name().equals(name)) {
                return true;
            }
        }
        return false;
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
     * The name the member reference takes: the one name the targets of its resolutions
     * take in every view that selects its file, or {@code null} when the reference keeps
     * its name — a view that resolves it to nothing, or to members that disagree.
     *
     * @param targetsPerView the targets of the resolution of the reference, one list per view
     * @return the new name, or {@code null}
     */
    String afterReference(List<List<MemberKey>> targetsPerView) {
        String name = null;
        for (List<MemberKey> targets : targetsPerView) {
            String one = finalName(targets, logical, physical);
            if (one == null) {
                return null;
            }
            if (name == null) {
                name = one;
            } else if (!name.equals(one)) {
                return null;
            }
        }
        return targetsPerView.isEmpty() ? null : name;
    }

    /**
     * The state of every reference the renaming expects: the snapshot before the renaming
     * with the classes, the descriptors and the names of the members mapped. The mapping
     * is asked of every key of the snapshot: a declaration by its key, a reference by the
     * place it stands at and the view that resolved it.
     *
     * @param classes the final names of the classes
     * @return the mapping of every member
     */
    LinkSnapshot.MemberMapping mapper(ClassRenames classes) {
        return new Mapping(classes);
    }

    /**
     * The mapping of the members: a declaration by its key, a reference by its place and
     * its view, every name under the classes it becomes and the descriptors they become.
     */
    private final class Mapping implements LinkSnapshot.MemberMapping {

        private final ClassRenames classes;

        Mapping(ClassRenames classes) {
            this.classes = classes;
        }

        @Override
        public MemberKey map(MemberKey key, SiteRef site, int runtime) {
            String name = MemberRenames.this.after(key);
            if (name == null) {
                name = key.name();
            }
            return shaped(key, name);
        }

        @Override
        public MemberKey mapReference(MemberKey symbolic, SiteRef site, int runtime) {
            String name = references.get(new Place(site, runtime));
            if (name == null) {
                // a reference the views resolve alike follows the rename of the member it names —
                // a declaration whose logical member is renamed, whatever file of its class
                name = logical.get(symbolic);
            }
            if (name == null) {
                name = symbolic.name();
            }
            return shaped(symbolic, name);
        }

        /** The key under the owner and the descriptor the classes become, with the file the key keeps. */
        private MemberKey shaped(MemberKey key, String name) {
            String owner = ownerAfter(key.owner());
            String descriptor = Descriptors.rewrite(key.descriptor(), classes.function()).orElse(key.descriptor());
            MemberKey renamed = MemberKey.of(owner, name, descriptor);
            return key.isPhysical() ? renamed.in(key.entryVersion()) : renamed;
        }

        private String ownerAfter(String owner) {
            if (owner.startsWith("[")) {
                return Descriptors.rewrite(owner, classes.function()).orElse(owner);
            }
            return classes.after(owner);
        }
    }

    /** The place of a resolution: the site of the reference, and the runtime of the view that resolved it. */
    private record Place(SiteRef site, int runtime) {
    }
}
