package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.annotation.Annotation;
import annotate4j.classfile.structure.annotation.AnnotationValue;
import annotate4j.classfile.structure.annotation.ArrayValue;
import annotate4j.classfile.structure.annotation.ClassInfoIndex;
import annotate4j.classfile.structure.annotation.ConstValueIndex;
import annotate4j.classfile.structure.annotation.ElementValue;
import annotate4j.classfile.structure.annotation.ElementValuePair;
import annotate4j.classfile.structure.annotation.EnumConstValue;
import annotate4j.classfile.structure.attribute.EnclosingMethodAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.utils.Descriptors;
import annotate4j.classfile.utils.Signatures;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The index of what the files of the space name and use (plan task 3.5), built once per
 * linker over every file, every view that selects it, and every site: where each class is
 * named ({@code mentions}), where each member is used ({@code uses}), and the state of it
 * all for the snapshot. The order of everything is the order of the entries of the space,
 * of the sites of a file, of the views and of the kinds, so that two indexes of the same
 * space are equal and a report is reproducible.
 *
 * @author Eugene Savin
 */
final class UsageIndex {

    /** One use while the index is built, with what orders it. */
    private record Use(UsageKind kind, MemberKey member, ReferenceSite site, RuntimeView view, String runtimeClass,
                       SiteRef place) implements Comparable<Use> {

        Usage usage() {
            return new Usage(kind, member, site, view, runtimeClass);
        }

        UsageState state() {
            return new UsageState(kind, member, place, view == null ? -1 : view.runtimeVersion(), runtimeClass);
        }

        @Override
        public int compareTo(Use other) {
            // the file in the space, the view, the site of the file, the kind of the use, the member, the run-time class
            int compared = Integer.compare(place.file(), other.place.file());
            if (compared == 0) {
                compared = Integer.compare(view == null ? -1 : view.runtimeVersion(), other.view == null ? -1 : other.view.runtimeVersion());
            }
            if (compared == 0) {
                compared = Integer.compare(place.site(), other.place.site());
            }
            if (compared == 0) {
                compared = kind.compareTo(other.kind);
            }
            if (compared == 0) {
                compared = member.compareTo(other.member);
            }
            if (compared == 0 && runtimeClass != null && other.runtimeClass != null) {
                compared = runtimeClass.compareTo(other.runtimeClass);
            }
            return compared;
        }
    }

    private final Linker linker;
    /** The places a class is named, by binary name. */
    private final Map<String, List<ReferenceSite>> mentions = new LinkedHashMap<String, List<ReferenceSite>>();
    /** The uses of a member by the key the use names: physical for a use a view decides, logical for a fact of the file. */
    private final Map<MemberKey, List<Use>> uses = new LinkedHashMap<MemberKey, List<Use>>();
    /** The site of every place the snapshot names, to give its address. */
    private final Map<SiteRef, ReferenceSite> places = new LinkedHashMap<SiteRef, ReferenceSite>();
    private final List<ResolutionState> resolutionStates = new ArrayList<ResolutionState>();
    private final List<SelectionState> selectionStates = new ArrayList<SelectionState>();
    private List<UsageState> usageStates = List.of();

    private UsageIndex(Linker linker) {
        this.linker = linker;
    }

    /** Builds the index over every file of the space. */
    static UsageIndex of(Linker linker) {
        UsageIndex index = new UsageIndex(linker);
        List<Use> uses = new ArrayList<Use>();
        int file = 0;
        for (ClassFileEntry entry : linker.files()) {
            index.file(file++, entry, uses);
        }
        // a fact of the file — an annotation element, a constant of an enumeration, an enclosing method — belongs to the
        // member in every file of its class: it is indexed under the physical key of each declaration, and under the
        // logical key only when the class is not in the space
        List<Use> facts = new ArrayList<Use>();
        for (Use use : uses) {
            if (use.view() == null && use.kind() != UsageKind.METHOD_HANDLE) {
                facts.add(use);
            }
        }
        for (Use fact : facts) {
            List<Declaration> declarations = linker.member(fact.member().owner(), fact.member().name(),
                    fact.member().descriptor()).declarations();
            if (!declarations.isEmpty()) {
                uses.remove(fact);
                for (Declaration declaration : declarations) {
                    uses.add(new Use(fact.kind(), declaration.key(), fact.site(), null, null, fact.place()));
                }
            }
        }
        Collections.sort(uses);
        for (Use use : uses) {
            index.uses.computeIfAbsent(use.member(), key -> new ArrayList<Use>()).add(use);
        }
        List<UsageState> states = new ArrayList<UsageState>();
        for (Use use : uses) {
            states.add(use.state());
        }
        index.usageStates = List.copyOf(states);
        Collections.sort(index.resolutionStates);
        Collections.sort(index.selectionStates);
        return index;
    }

    List<ReferenceSite> mentions(String className) {
        List<ReferenceSite> sites = mentions.get(className);
        return sites == null ? List.of() : List.copyOf(sites);
    }

    /** The uses of the member: by its physical key, the uses a view decides in that file plus the facts of the file; by its logical key, those of every file of the class. */
    List<Usage> uses(MemberKey key) {
        List<Use> found = new ArrayList<Use>(uses.getOrDefault(key, List.of()));
        if (key.isPhysical()) {
            // the uses a view decides in that file, and the facts of the files: both are indexed under the physical key
        } else {
            for (Declaration declaration : linker.member(key.owner(), key.name(), key.descriptor()).declarations()) {
                found.addAll(uses.getOrDefault(declaration.key(), List.of()));
            }
        }
        Collections.sort(found);
        List<Usage> usages = new ArrayList<Usage>();
        for (Use use : found) {
            usages.add(use.usage());
        }
        return List.copyOf(usages);
    }

    LinkSnapshot snapshot() {
        return new LinkSnapshot(linker.versionStamp(), List.copyOf(resolutionStates), List.copyOf(selectionStates), usageStates);
    }

    /** The address of a place the snapshot names. */
    String address(SiteRef place) {
        ReferenceSite site = places.get(place);
        if (site == null) {
            throw new IllegalArgumentException("no such place in this space: " + place);
        }
        return site.location();
    }

    // ---- one file ----

    private void file(int file, ClassFileEntry entry, List<Use> uses) {
        FileSites sitesOf = linker.file(entry);
        List<ReferenceSite> sites = sitesOf.sites();
        String entryName = entryName(entry);
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        Map<ReferenceSite, Integer> positions = new IdentityHashMap<ReferenceSite, Integer>();
        Map<Object, ReferenceSite> references = new IdentityHashMap<Object, ReferenceSite>();
        boolean opaqueCode = sitesOf.problems().stream().anyMatch(problem -> problem.code().equals(RenameProblem.UNPARSABLE_CODE));
        // the sites of the entries of the pool are the first sites of a file; a site after them is numbered from the
        // end of the range of an int, so that entries added to the pool move no site of the file (plan task 5.6)
        int poolSites = 0;
        for (ReferenceSite site : sites) {
            if (site.owner() instanceof ConstantPoolItem) {
                poolSites++;
            }
        }
        for (int position = 0; position < sites.size(); position++) {
            ReferenceSite site = sites.get(position);
            int number = position < poolSites ? position : Integer.MAX_VALUE - (position - poolSites);
            SiteRef place = new SiteRef(file, entryName, number);
            positions.put(site, number);
            places.put(place, site);
            ConstantPoolItem item = item(pool, site.index());
            switch (site.kind()) {
                case CLASS_INDEX -> {
                    if (item instanceof ClassInfo classInfo) {
                        mention(pool, classInfo.getNameIndex(), site);
                    }
                }
                case CLASS_NAME -> mention(pool, site.index(), site);
                case DESCRIPTOR -> Descriptors.classNames(text(pool, site.index()))
                        .ifPresent(names -> names.forEach(name -> mention(name, site)));
                case SIGNATURE -> signatureNames(text(pool, site.index())).forEach(name -> mention(name, site));
                case NAT_INDEX -> {
                    if (site.owner() instanceof CommonRefInfo reference) {
                        references.putIfAbsent(reference, site);
                    } else if (site.owner() instanceof EnclosingMethodAttribute enclosing
                            && item instanceof NameAndTypeInfo member) {
                        // the method a class is declared in, named by its class and its name and descriptor
                        String owner = className(pool, enclosing.getClassIndex());
                        if (owner != null && text(pool, member.getNameIndex()) != null
                                && text(pool, member.getDescriptorIndex()) != null) {
                            uses.add(new Use(UsageKind.ENCLOSING_METHOD,
                                    MemberKey.of(owner, text(pool, member.getNameIndex()), text(pool, member.getDescriptorIndex())),
                                    site, null, null, place));
                        }
                    }
                }
                case ANNOTATION_ELEMENT -> annotationElement(pool, site).ifPresent(member ->
                        uses.add(new Use(UsageKind.ANNOTATION_ELEMENT, member, site, null, null, place)));
                case ENUM_CONSTANT -> {
                    if (site.owner() instanceof EnumConstValue constant) {
                        String owner = firstClass(text(pool, constant.getTypeNameIndex()));
                        if (owner != null && text(pool, site.index()) != null) {
                            uses.add(new Use(UsageKind.ENUM_CONSTANT,
                                    MemberKey.of(owner, text(pool, site.index()), "L" + owner + ";"), site, null, null, place));
                        }
                    }
                }
                case MEMBER_REF_INDEX -> methodHandle(entry, site, place, uses);
                default -> {
                }
            }
        }
        // the member references, in every view that selects the file
        for (Resolution resolution : linker.resolutions(entry)) {
            ReferenceSite site = references.get(item(pool, resolution.poolIndex()));
            if (site == null) {
                continue;
            }
            SiteRef place = new SiteRef(file, entryName, positions.get(site));
            resolutionStates.add(new ResolutionState(place, resolution.view().runtimeVersion(), resolution.kind(),
                    resolution.owner(), resolution.name(), resolution.descriptor(), resolution.status(), resolution.targets()));
            for (MemberKey target : resolution.targets()) {
                if (resolution.status() == Resolution.Status.RESOLVED || resolution.status() == Resolution.Status.CANDIDATES) {
                    uses.add(new Use(resolution.status() == Resolution.Status.RESOLVED ? UsageKind.RESOLUTION
                            : UsageKind.CANDIDATE, target, site, resolution.view(), null, place));
                }
                if (opaqueCode) {
                    // the instructions of the file can not be read: whether they use the reference is not known
                    uses.add(new Use(UsageKind.UNKNOWN, target, site, resolution.view(), null, place));
                }
            }
        }
        // the invocations, in every view that selects the file
        for (Invocation invocation : linker.invocations(entry)) {
            SiteRef place = new SiteRef(file, entryName, positions.get(invocation.site()));
            for (RuntimeView view : linker.views()) {
                if (!view.selects(entry)) {
                    continue;
                }
                Resolution resolution = linker.resolve(view, entry, invocation.site().index());
                if (invocation.isVirtual()) {
                    Selection selection = linker.selection(view, invocation.site());
                    TreeMap<String, List<MemberKey>> selected = new TreeMap<String, List<MemberKey>>();
                    for (Map.Entry<String, List<MemberKey>> each : selection.selected().entrySet()) {
                        selected.put(each.getKey(), each.getValue());
                        for (MemberKey method : each.getValue()) {
                            uses.add(new Use(UsageKind.SELECTION, method, invocation.site(), view, each.getKey(), place));
                        }
                    }
                    selectionStates.add(new SelectionState(place, view.runtimeVersion(), invocation.mnemonic(),
                            resolution.status() == Resolution.Status.RESOLVED ? resolution.targets().get(0) : null,
                            Collections.unmodifiableSortedMap(selected)));
                } else if (resolution.status() == Resolution.Status.RESOLVED) {
                    for (MemberKey target : resolution.targets()) {
                        uses.add(new Use(UsageKind.INVOCATION, target, invocation.site(), view, null, place));
                    }
                }
            }
        }
    }

    /** The use of a method by the method handle that refers to it — a bootstrap method, or an argument of one. */
    private void methodHandle(ClassFileEntry entry, ReferenceSite site, SiteRef place, List<Use> uses) {
        if (!(site.owner() instanceof MethodHandleInfo)) {
            return;
        }
        for (RuntimeView view : linker.views()) {
            if (view.selects(entry)) {
                Resolution resolution = linker.resolve(view, entry, site.index());
                if (resolution.status() == Resolution.Status.RESOLVED) {
                    for (MemberKey target : resolution.targets()) {
                        uses.add(new Use(UsageKind.METHOD_HANDLE, target, site, view, null, place));
                    }
                }
            }
        }
    }

    /**
     * The method of an annotation type an element of an annotation names: the owner is the
     * type of the annotation the element belongs to, and the descriptor is the type of the
     * element's value as the return type — the same from which the compiler declared the
     * method of the annotation type.
     */
    private static Optional<MemberKey> annotationElement(List<ConstantPoolItem> pool, ReferenceSite site) {
        Annotation annotation = site.enclosing(Annotation.class);
        if (!(site.owner() instanceof ElementValuePair pair) || annotation == null) {
            return Optional.empty();
        }
        String owner = firstClass(text(pool, annotation.getTypeIndex()));
        String element = text(pool, site.index());
        String type = valueType(pool, pair.getElementValue());
        if (owner == null || element == null || type == null) {
            return Optional.empty();
        }
        return Optional.of(MemberKey.of(owner, element, "()" + type));
    }

    /** The type of the value of an element of an annotation: the return descriptor of the method of the annotation type. */
    private static String valueType(List<ConstantPoolItem> pool, ElementValue value) {
        if (value == null) {
            return null;
        }
        if (value instanceof ConstValueIndex constant) {
            return constant.getTag() == 's' ? "Ljava/lang/String;" : String.valueOf((char) constant.getTag());
        }
        if (value instanceof EnumConstValue enumeration) {
            return text(pool, enumeration.getTypeNameIndex());
        }
        if (value instanceof ClassInfoIndex) {
            return "Ljava/lang/Class;";       // the method of the element returns a Class, whatever literal it is given
        }
        if (value instanceof AnnotationValue nested) {
            return nested.getAnnotationValue() == null ? null : text(pool, nested.getAnnotationValue().getTypeIndex());
        }
        if (value instanceof ArrayValue array && array.getValues() != null && !array.getValues().isEmpty()) {
            String component = valueType(pool, array.getValues().get(0));
            return component == null ? null : "[" + component;
        }
        return null;
    }

    // ---- where a class is named ----

    /** The names a {@code CONSTANT_Utf8_info} entry at the index spells as the name of a class: a binary name, or the descriptor of an array of classes. */
    private void mention(List<ConstantPoolItem> pool, int index, ReferenceSite site) {
        String name = text(pool, index);
        if (name == null) {
            return;
        }
        if (name.startsWith("[")) {
            Descriptors.classNames(name).ifPresent(names -> names.forEach(each -> mention(each, site)));
        } else {
            mention(name, site);
        }
    }

    private void mention(String className, ReferenceSite site) {
        mentions.computeIfAbsent(className, key -> new ArrayList<ReferenceSite>()).add(site);
    }

    /**
     * The classes a signature names: by its full binary names, and — when a class type is
     * written in the suffix form {@code Lpkg/Outer<TT;>.Inner;} — by the outer classes the
     * suffixes name, which the operator of {@code Signatures.rewrite} receives after the
     * full name. A signature the grammar does not read names nothing.
     */
    private static List<String> signatureNames(String signature) {
        Optional<List<String>> full = Signatures.classNames(signature);
        if (full.isEmpty()) {
            return List.of();
        }
        List<String> names = new ArrayList<String>(full.get());
        Signatures.rewrite(signature, name -> {
            if (!names.contains(name)) {
                names.add(name);
            }
            return name;
        });
        return names;
    }

    /** The first class a descriptor or a return descriptor names, or {@code null} when it names none or is not read. */
    private static String firstClass(String descriptor) {
        if (descriptor == null) {
            return null;
        }
        return Descriptors.classNames(descriptor).map(names -> names.isEmpty() ? null : names.get(0)).orElse(null);
    }

    // ---- the file and its pool ----

    /** The identity of a file: its class with the version of the file, {@code pkg/Cls@base} or {@code pkg/Cls@17}. */
    static String entryName(ClassFileEntry entry) {
        return entry.binaryName() + "@" + (entry.version() == 0 ? "base" : Integer.toString(entry.version()));
    }

    private static ConstantPoolItem item(List<ConstantPoolItem> pool, int index) {
        return index >= 1 && pool != null && index <= pool.size() ? pool.get(index - 1) : null;
    }

    private static String text(List<ConstantPoolItem> pool, short index) {
        return item(pool, index & 0xFFFF) instanceof Utf8Info utf8 ? utf8.getBytesStr() : null;
    }

    private static String text(List<ConstantPoolItem> pool, int index) {
        return item(pool, index) instanceof Utf8Info utf8 ? utf8.getBytesStr() : null;
    }

    /** The binary name of the class a {@code CONSTANT_Class_info} entry at the index spells, or {@code null}. */
    private static String className(List<ConstantPoolItem> pool, short index) {
        return item(pool, index & 0xFFFF) instanceof ClassInfo classInfo ? text(pool, classInfo.getNameIndex()) : null;
    }
}
