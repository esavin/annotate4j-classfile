package annotate4j.classfile.rename;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.ClassSpaceException;
import annotate4j.classfile.space.MultiReleasePaths;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.Descriptors;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The plan of a set of requests (section 4.6 of the plan): the final names of the
 * classes, the change of every site of every class file the requests touch, the entries
 * every pool gains, and the report. Built before the first mutation and applied as it
 * is: the application only performs what the plan checked.
 * <p>
 * <b>Not one index moves.</b> A text that is read as a type and as nothing else is
 * changed in place; every other text is left as it is and the sites that read it as a
 * type are pointed at the entry of the new text with {@code PoolEditor.setClassName} or
 * {@code PoolEditor.redirect}. The decision is made on the final state of the pool,
 * through the {@link VirtualPool} of the file: an entry changed in place is found under
 * its new text and under no other from then on, and a site wanting a text is pointed at
 * an entry whose <b>final</b> text is that text — never at an entry that is about to say
 * something else.
 * <p>
 * <b>The plan is not one pass.</b> First every type site says what text it wants; then
 * every entry is decided — in place when all its type sites want one text it can hold
 * and nothing else reads it, by copies otherwise; then the copies are interned into the
 * final state of the pool; and last the room of the pool and the paths of the output are
 * checked. The order of everything is the order of the entries of the space and of the
 * sites of a file, so that the plan, the indexes of the new entries and the report do
 * not depend on the order in which the requests were made.
 *
 * @author Eugene Savin
 */
final class EditPlan {

    private final Linker linker;
    private final long stamp;
    private final ClassRenames names;
    private final MemberRenames members;
    private final List<RenameProblem> problems;
    private final List<RenameChange> changes;
    /** The class files the plan changes, in the order of the space. */
    private final List<FilePlan> files;

    private EditPlan(Linker linker, ClassRenames names, MemberRenames members, List<RenameProblem> problems,
                     List<RenameChange> changes, List<FilePlan> files) {
        this.linker = linker;
        this.stamp = linker.versionStamp();
        this.names = names;
        this.members = members;
        this.problems = List.copyOf(problems);
        this.changes = List.copyOf(changes);
        this.files = List.copyOf(files);
    }

    /**
     * Builds the plan of the requests over the space of the linker. When the requests
     * themselves are at fault, the files are not planned: nothing of the set is applied.
     *
     * @param linker   the linker of the space at the stamp the requests were made against
     * @param requests the requests, in the order they were made
     * @return the plan
     */
    static EditPlan build(Linker linker, RenameOptions options, List<Request> requests) {
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        ClassRenames names = Requests.resolve(linker.space(), requests, problems);
        List<RenameChange> changes = new ArrayList<RenameChange>();
        for (String old : names.olds()) {
            changes.add(new RenameChange(RenameChange.CLASS, old, names.of(old)));
        }
        // the members of the set: their names, and what the checks of the plan refuse
        MemberRenames members = MemberRenames.none();
        if (problems.stream().noneMatch(RenameProblem::isError) && !requests.isEmpty()) {
            members = Members.resolve(linker, options, requests, problems);
            changes.addAll(memberChanges(linker, members));
        }
        List<FilePlan> files = new ArrayList<FilePlan>();
        if (problems.stream().noneMatch(RenameProblem::isError)) {
            // decision D21 of the plan: what is found by its name outside the class files
            for (String old : names.olds()) {
                LookedUpByName.of(linker, old).ifPresent(found -> problems.add(new RenameProblem(RenameProblem.LOOKED_UP_BY_NAME,
                        RenameProblem.Severity.WARNING, "the class " + old + " is renamed to " + names.of(old) + ": it implements "
                        + found.lookedUp() + " through " + found.declared() + ", and a serialized stream names the class by its"
                        + " name: a stream written before the renaming does not find the class after it",
                        ReferenceSite.where(linker.space().node(old).files().get(0)))));
            }
            PackageChange.check(linker, names, options, problems);
        }
        List<RenameChange> stringChanges = new ArrayList<RenameChange>();
        if (problems.stream().noneMatch(RenameProblem::isError)) {
            for (ClassFileEntry entry : linker.files()) {
                FilePlan file = planFile(linker, entry, names, members, options, problems, stringChanges);
                if (file.isChanged()) {
                    files.add(file);
                }
            }
            changes.addAll(stringChanges);
            checkPools(files, problems);
            checkOutputPaths(linker.space(), names, problems);
            ResourceWarnings.check(linker, names, files.stream().anyMatch(file -> file.entry().version() > 0), problems);
        }
        if (problems.stream().noneMatch(RenameProblem::isError)) {
            // the post-link invariant of section 4.4.6 of the plan, before the first model is changed
            problems.addAll(Rehearsal.of(linker, names, members, files));
        }
        return new EditPlan(linker, names, members, problems, changes, files);
    }

    /**
     * The member renames of the plan, by their keys: what the report lists after the
     * classes — the member the request named, and every member of its family.
     */
    private static List<RenameChange> memberChanges(Linker linker, MemberRenames members) {
        List<RenameChange> changes = new ArrayList<RenameChange>();
        List<MemberKey> keys = new ArrayList<MemberKey>(members.keys());
        java.util.Collections.sort(keys);
        for (MemberKey key : keys) {
            String newName = members.after(key);
            if (newName == null) {
                continue;
            }
            String kind = key.isField() ? RenameChange.FIELD : RenameChange.METHOD;
            MemberKey renamed = MemberKey.of(key.owner(), newName, key.descriptor());
            changes.add(new RenameChange(kind, key.toString(),
                    key.isPhysical() ? renamed.in(key.entryVersion()).toString() : renamed.toString()));
        }
        return changes;
    }

    /**
     * Plans one class file: every site that reads a text as a type says what it wants,
     * every member name says what it wants, every entry is decided, and the copies are
     * interned.
     */
    private static FilePlan planFile(Linker linker, ClassFileEntry entry, ClassRenames names, MemberRenames members,
                                     RenameOptions options, List<RenameProblem> problems,
                                     List<RenameChange> stringChanges) {
        FileSites sites = linker.file(entry);
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        FilePlan plan = new FilePlan(entry, names.after(entry.binaryName()));
        VirtualPool virtual = new VirtualPool(pool);
        // what every type site wants, by the entry it reads
        Map<Integer, List<Texts.Wish>> wishes = new TreeMap<Integer, List<Texts.Wish>>();
        Map<Object, Integer> classIndexes = new IdentityHashMap<Object, Integer>();
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof ClassInfo) {
                classIndexes.put(pool.get(i), i + 1);
            }
        }
        List<ReferenceSite> all = sites.sites();
        Map<ReferenceSite, Integer> positions = new IdentityHashMap<ReferenceSite, Integer>();
        for (int position = 0; position < all.size(); position++) {
            positions.put(all.get(position), position);
        }
        List<Texts.Wish> innerNames = new ArrayList<Texts.Wish>();
        List<Texts.Wish> unreadable = new ArrayList<Texts.Wish>();
        for (int position = 0; position < all.size(); position++) {
            ReferenceSite site = all.get(position);
            if (site.kind() == SiteKind.INNER_NAME) {
                // the inner_name_index of a row of the InnerClasses attribute: the simple name of a renamed class
                Texts.Wish wish = innerName(site, position, pool, names);
                if (wish != null) {
                    innerNames.add(wish);
                }
                continue;
            }
            if (!site.kind().isTypeRole()) {
                continue;
            }
            String text = text(pool, site.index());
            if (text == null) {
                continue;
            }
            Texts.Wish wish = Texts.wish(site, position, text, names, problems);
            if (wish == null) {
                continue;
            }
            if (wish.text() == null) {
                unreadable.add(wish);       // a grammar did not read the text: nothing may be assumed of the entry
            }
            wishes.computeIfAbsent(site.index(), key -> new ArrayList<Texts.Wish>()).add(wish);
        }
        // the names of the members: the declarations, the elements of the annotations, and the references —
        // what each wants, and the copies of the NameAndType entries the consumers of one entry disagree on
        List<NameAndTypeCopy> natCopies = new ArrayList<NameAndTypeCopy>();
        memberWishes(linker, entry, sites, all, positions, pool, names, members, wishes, natCopies, problems, plan, virtual);
        // the entries that can be changed in place are decided first, so that a copy is interned into the final
        // state of the pool: an entry that is about to say a text is the entry of that text, and an entry that is
        // about to say something else is not the entry of the text it still says
        List<Texts.Wish> copies = new ArrayList<Texts.Wish>();
        for (Map.Entry<Integer, List<Texts.Wish>> entryWishes : wishes.entrySet()) {
            int utf8Index = entryWishes.getKey();
            List<Texts.Wish> wants = entryWishes.getValue();
            Set<String> texts = new HashSet<String>();
            boolean notReadable = false;
            for (Texts.Wish want : wants) {
                if (want.text() == null) {
                    notReadable = true;        // a grammar did not read the text: nothing may be assumed of the entry
                } else {
                    texts.add(want.text());
                }
            }
            // every reader of the entry said what it wants: a reader without a wish keeps the text it reads, and
            // an entry a silent reader shares can not say another text
            boolean allReadersAgree = sites.roleSites(utf8Index).size() == wants.size();
            if (!notReadable && texts.size() == 1 && allReadersAgree && sites.editableInPlace(utf8Index)) {
                // the entry is read as a type or as the name of a member and as nothing else, and all its readers
                // want one text: it says it
                String text = texts.iterator().next();
                plan.textInPlace(utf8Index, text);
                virtual.retext(utf8Index, text(pool, utf8Index), text);
            } else {
                // a string, a member of another name or an unreadable text shares the entry, or the file has an
                // attribute the specification does not define: the sites are pointed at the entries of the texts
                for (Texts.Wish want : wants) {
                    if (want.text() != null) {
                        copies.add(want);
                    }
                }
            }
        }
        for (Texts.Wish copy : copies) {
            virtual.need(copy.text());
            if (copy.site().kind() == SiteKind.CLASS_NAME) {
                plan.className(copy.position(), classIndexes.get(copy.site().owner()), copy.text());
            } else {
                plan.redirect(copy.position(), copy.text());
            }
        }
        for (Texts.Wish innerName : innerNames) {
            // a row of the InnerClasses attribute is pointed at the entry of the new simple name; the entry of the
            // old one stays for the rows of other classes and for whatever else reads it
            virtual.need(innerName.text());
            plan.redirect(innerName.position(), innerName.text());
        }
        for (NameAndTypeCopy copy : natCopies) {
            // the consumers of one NameAndType entry that name another member than the rest: each is pointed at
            // a copy of the entry with the final name and the final descriptor
            virtual.needCopy(copy.name(), copy.descriptor());
            plan.nameAndTypeCopy(copy.position(), copy.natIndex(), copy.name(), copy.descriptor());
        }
        // the string constants that spell an old name: adapted or reported (plan task 5.6)
        StringConstants.plan(linker, entry, sites, plan, virtual, names, options, problems, stringChanges);
        plan.additions(virtual.additions());
        plan.positions(virtual.positions());
        if (plan.isChanged()) {
            // what the linker can not see in a file the plan changes: an attribute the specification does not define
            // may read any text of the pool, and a text of a type site a grammar does not read may name the class
            for (RenameProblem problem : sites.problems()) {
                if (problem.code().equals(RenameProblem.OPAQUE_ATTRIBUTE)) {
                    problems.add(problem);
                }
            }
            for (Texts.Wish wish : unreadable) {
                problems.add(new RenameProblem(RenameProblem.UNPARSABLE_TEXT, RenameProblem.Severity.ERROR,
                        "the text «" + text(pool, wish.site().index()) + "» is read as a " + kind(wish.site().kind())
                        + " of a file the renaming changes, and the grammar of the JVM specification, " + section(wish.site().kind())
                        + ", does not read it: whether it names a renamed class can not be told, and it can not be"
                        + " rewritten", wish.site().location()));
            }
        }
        return plan;
    }

    /**
     * What the names of the members of the file want: the declaration of a member the set
     * renames, the element of an annotation whose method is renamed, and the
     * {@code CONSTANT_NameAndType_info} entries — the name entry of one all its consumers
     * want alike is wished for, one the consumers disagree on is copied.
     */
    private static void memberWishes(annotate4j.classfile.link.Linker linker, ClassFileEntry entry, FileSites sites,
                                     List<ReferenceSite> all, Map<ReferenceSite, Integer> positions,
                                     List<ConstantPoolItem> pool, ClassRenames names, MemberRenames members,
                                     Map<Integer, List<Texts.Wish>> wishes, List<NameAndTypeCopy> natCopies,
                                     List<RenameProblem> problems, FilePlan plan, VirtualPool virtual) {
        // the declarations, and the elements of the annotations
        for (int position = 0; position < all.size(); position++) {
            ReferenceSite site = all.get(position);
            String wanted = null;
            if (site.kind() == SiteKind.MEMBER_NAME
                    && (site.owner() instanceof annotate4j.classfile.structure.Field
                        || site.owner() instanceof annotate4j.classfile.structure.Method)) {
                wanted = declarationName(entry, pool, site, members);
            } else if (site.kind() == SiteKind.ANNOTATION_ELEMENT) {
                wanted = annotationName(pool, site, members);
            }
            if (wanted != null && !wanted.equals(text(pool, site.index()))) {
                wishes.computeIfAbsent(site.index(), key -> new ArrayList<Texts.Wish>())
                        .add(new Texts.Wish(site, position, wanted));
            }
        }
        // the members the set renames, by the key they spell: what a place that names a member without a
        // reference — the EnclosingMethod attribute for one — follows
        Map<String, String> declarationNames = new HashMap<String, String>();
        for (MemberKey key : members.keys()) {
            String newName = members.after(key);
            if (newName != null) {
                declarationNames.merge(key.logical().toString(), newName,
                        (first, second) -> first.equals(second) ? first : null);
            }
        }
        // the NameAndType entries: the name each consumer wants
        Map<Integer, List<List<MemberKey>>> targetsByPoolIndex = new HashMap<Integer, List<List<MemberKey>>>();
        for (annotate4j.classfile.link.Resolution resolution : linker.resolutions(entry)) {
            targetsByPoolIndex.computeIfAbsent(resolution.poolIndex(), key -> new ArrayList<List<MemberKey>>())
                    .add(resolution.targets());
        }
        for (int i = 0; i < pool.size(); i++) {
            if (!(pool.get(i) instanceof annotate4j.classfile.structure.constantpool.NameAndTypeInfo pair)) {
                continue;
            }
            int natIndex = i + 1;
            String current = text(pool, pair.getNameIndex() & 0xFFFF);
            if (current == null) {
                continue;
            }
            Map<String, ReferenceSite> wanted = new LinkedHashMap<String, ReferenceSite>();
            for (ReferenceSite consumer : sites.nameAndTypeConsumers(natIndex)) {
                String name = consumerName(entry, pool, consumer, pair, members, targetsByPoolIndex, problems, declarationNames);
                if (name == null) {
                    name = current;         // the consumer keeps the member under its name
                }
                wanted.putIfAbsent(name, consumer);
                if (!wanted.get(name).equals(consumer)) {
                    wanted.put(name, null); // several consumers: the copy is planned once, at the first of them
                }
            }
            if (wanted.size() == 1) {
                String name = wanted.keySet().iterator().next();
                if (!name.equals(current)) {
                    ReferenceSite nameSite = nameSite(sites, pair);
                    if (nameSite != null) {
                        wishes.computeIfAbsent(pair.getNameIndex() & 0xFFFF, key -> new ArrayList<Texts.Wish>())
                                .add(new Texts.Wish(nameSite, positions.get(nameSite), name));
                    }
                }
                continue;
            }
            // the consumers disagree: each that wants another name is pointed at a copy of the entry
            String descriptor = text(pool, pair.getDescriptorIndex() & 0xFFFF);
            if (descriptor == null) {
                continue;
            }
            String finalDescriptor = Descriptors.rewrite(descriptor, names.function()).orElse(descriptor);
            for (ReferenceSite consumer : sites.nameAndTypeConsumers(natIndex)) {
                String name = consumerName(entry, pool, consumer, pair, members, targetsByPoolIndex, problems, declarationNames);
                if (name != null && !name.equals(current)) {
                    natCopies.add(new NameAndTypeCopy(positions.get(consumer), natIndex, name, finalDescriptor));
                }
            }
        }
        recordComponentWishes(entry, sites, all, positions, pool, wishes, plan, virtual, members, problems);
    }

    /**
     * The component of a record is renamed as a whole (decision D7 of the plan): the row
     * of the {@code Record} attribute, the parameter of the canonical constructor, and the
     * list of the names that the bootstrap method of the record reads — the string that
     * the {@code ObjectMethods} of the class library spells {@code x;y}, which is pointed
     * at a copy with the new names, whatever else loads the string the entry holds. A
     * bootstrap of the record whose list of the names the mechanism can not read is
     * {@code E-BOOTSTRAP-UNSUPPORTED}.
     */
    private static void recordComponentWishes(ClassFileEntry entry, FileSites sites, List<ReferenceSite> all,
                                              Map<ReferenceSite, Integer> positions, List<ConstantPoolItem> pool,
                                              Map<Integer, List<Texts.Wish>> wishes, FilePlan plan, VirtualPool virtual,
                                              MemberRenames members, List<RenameProblem> problems) {
        List<RecordComponentInfo> components = componentsOf(entry);
        if (components == null) {
            return;
        }
        List<String> names = new ArrayList<String>();
        Map<String, String> renamedNames = new HashMap<String, String>();
        boolean renamed = false;
        for (RecordComponentInfo component : components) {
            String name = text(pool, component.getNameIndex() & 0xFFFF);
            String type = text(pool, component.getDescriptorIndex() & 0xFFFF);
            String after = name == null || type == null ? null
                    : members.afterComponent(MemberKey.of(entry.binaryName(), name, type));
            names.add(after == null ? name : after);
            if (after != null && name != null) {
                renamedNames.put(name, after);
            }
            renamed |= after != null;
            if (after != null) {
                // the row of the Record attribute: the name_index of the component
                for (ReferenceSite site : all) {
                    if (site.owner() == component && site.kind() == SiteKind.MEMBER_NAME
                            && site.field().equals("nameIndex")) {
                        wishes.computeIfAbsent(site.index(), key -> new ArrayList<Texts.Wish>())
                                .add(new Texts.Wish(site, positions.get(site), after));
                    }
                }
            }
        }
        if (!renamed) {
            return;
        }
        // the parameter of the canonical constructor: the descriptor the components spell, in their order
        String canonical = descriptorOfComponents(components, pool);
        for (ReferenceSite site : all) {
            if (site.kind() != SiteKind.TEXT || !(site.owner() instanceof annotate4j.classfile.structure.attribute.Parameter)) {
                continue;
            }
            String parameter = text(pool, site.index());
            annotate4j.classfile.structure.Method method = site.enclosing(annotate4j.classfile.structure.Method.class);
            String after = parameter == null ? null : renamedNames.get(parameter);
            if (after == null || method == null) {
                continue;
            }
            String methodDescriptor = text(pool, method.getDescriptorIndex() & 0xFFFF);
            if (methodDescriptor == null || !methodDescriptor.equals(canonical)) {
                continue;           // the parameter of another constructor or of a method that shares the name
            }
            if (!after.equals(parameter)) {
                wishes.computeIfAbsent(site.index(), key -> new ArrayList<Texts.Wish>())
                        .add(new Texts.Wish(site, positions.get(site), after));
            }
        }
        // the list of the names the bootstrap of the record reads
        namesString(entry, all, pool, plan, virtual, names, components, problems);
    }

    /** The text the {@code CONSTANT_String_info} entry at the index spells, or {@code null}. */
    private static String stringText(List<ConstantPoolItem> pool, int index) {
        if (index < 1 || index > pool.size() || !(pool.get(index - 1) instanceof StringInfo string)) {
            return null;
        }
        return text(pool, string.getStringIndex() & 0xFFFF);
    }

    /** The components of the record the file declares, or {@code null} when the file declares no record. */
    private static List<RecordComponentInfo> componentsOf(ClassFileEntry entry) {
        if (entry.classFile().getAttributeList() == null) {
            return null;
        }
        for (Attribute attribute : entry.classFile().getAttributeList()) {
            if (attribute instanceof RecordAttribute record && record.getComponents() != null) {
                return record.getComponents();
            }
        }
        return null;
    }

    /** The descriptor of the canonical constructor: the types of the components, in their order. */
    private static String descriptorOfComponents(List<RecordComponentInfo> components, List<ConstantPoolItem> pool) {
        StringBuilder descriptor = new StringBuilder("(");
        for (RecordComponentInfo component : components) {
            String type = text(pool, component.getDescriptorIndex() & 0xFFFF);
            if (type == null) {
                return null;
            }
            descriptor.append(type);
        }
        return descriptor.append(")V").toString();
    }

    /**
     * The string that lists the names of the components of the record for the
     * {@code ObjectMethods} of the class library: every bootstrap method of the record
     * that reads it is pointed at a copy with the new names, and the string itself stays
     * as it is — an {@code ldc} that loads it goes on loading what it did.
     */
    private static void namesString(ClassFileEntry entry, List<ReferenceSite> all, List<ConstantPoolItem> pool,
                                    FilePlan plan, VirtualPool virtual, List<String> names,
                                    List<RecordComponentInfo> components, List<RenameProblem> problems) {
        boolean found = false;
        if (entry.classFile().getAttributeList() != null) {
            for (Attribute attribute : entry.classFile().getAttributeList()) {
                if (!(attribute instanceof BootstrapMethodsAttribute bootstraps)
                        || bootstraps.getBootstrapMethods() == null) {
                    continue;
                }
                for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                    NamesArg argumentSites = objectMethodsNamesArg(all, pool, bootstrap, components);
                    if (argumentSites == null) {
                        continue;
                    }
                    String text = stringText(pool, argumentSites.stringIndex());
                    if (text == null) {
                        continue;
                    }
                    List<String> spelled = new ArrayList<String>(List.of(text.split(";", -1)));
                    if (spelled.size() != names.size()) {
                        continue;
                    }
                    // the list spells the names of the components, in their order: the new list is what it becomes
                    found = true;
                    String after = String.join(";", names);
                    if (after.equals(text)) {
                        continue;
                    }
                    virtual.need(after);
                    for (int site : argumentSites.positions()) {
                        plan.stringCopy(site, argumentSites.stringIndex(), after);
                    }
                }
            }
        }
        if (!found) {
            problems.add(new RenameProblem(RenameProblem.BOOTSTRAP_UNSUPPORTED, RenameProblem.Severity.ERROR,
                    "the record " + entry.binaryName() + " has a component the renaming renames, and no bootstrap"
                    + " method of it spells the list of the names of the components in the form the compiler"
                    + " writes: how the methods of the record are derived can not be told, and the renaming of the"
                    + " component would not reach it", ReferenceSite.where(entry)));
        }
    }

    /**
     * The sites of the arguments of the bootstrap method of the record that hold the list
     * of the names of the components — the positions among the sites of the file —, and
     * the index of the string entry they hold, or nothing when the bootstrap is not one of
     * the record.
     */
    private static NamesArg objectMethodsNamesArg(List<ReferenceSite> all, List<ConstantPoolItem> pool,
                                                  BootstrapMethod bootstrap, List<RecordComponentInfo> components) {
        if (bootstrap.getBootstrapArguments() == null) {
            return null;
        }
        int reference = bootstrap.getBootstrapMethodRef() & 0xFFFF;
        if (reference < 1 || reference > pool.size()
                || !(pool.get(reference - 1) instanceof annotate4j.classfile.structure.constantpool.MethodHandleInfo handle)) {
            return null;
        }
        int handleReference = handle.getReferenceIndex() & 0xFFFF;
        if (handleReference < 1 || handleReference > pool.size()
                || !(pool.get(handleReference - 1) instanceof CommonRefInfo method)) {
            return null;
        }
        int classIndex = method.getClassIndex() & 0xFFFF;
        int natIndex = method.getNameAndTypeIndex() & 0xFFFF;
        if (classIndex < 1 || classIndex > pool.size() || natIndex < 1 || natIndex > pool.size()
                || !(pool.get(classIndex - 1) instanceof annotate4j.classfile.structure.constantpool.ClassInfo owner)
                || !(pool.get(natIndex - 1) instanceof annotate4j.classfile.structure.constantpool.NameAndTypeInfo named)
                || !OBJECT_METHODS.equals(text(pool, owner.getNameIndex() & 0xFFFF))
                || !"bootstrap".equals(text(pool, named.getNameIndex() & 0xFFFF))) {
            return null;
        }
        boolean afterClass = false;
        for (int i = 0; i < bootstrap.getBootstrapArguments().size(); i++) {
            int index = bootstrap.getBootstrapArguments().get(i) & 0xFFFF;
            if (index < 1 || index > pool.size()) {
                continue;
            }
            if (pool.get(index - 1) instanceof ClassInfo) {
                afterClass = true;
            } else if (afterClass && pool.get(index - 1) instanceof StringInfo && afterClass) {
                // the list of the names: the first string after the class of the record
                List<Integer> positions = new ArrayList<Integer>();
                for (ReferenceSite site : all) {
                    if (site.owner() == bootstrap && site.kind() == SiteKind.CONSTANT_INDEX
                            && site.field().equals("bootstrapArguments") && site.element() == i) {
                        positions.add(all.indexOf(site));
                    }
                }
                return positions.isEmpty() ? null : new NamesArg(positions, index);
            }
        }
        return null;
    }

    /** The string entry the argument of the bootstrap holds, and the sites that hold it. */
    private record NamesArg(List<Integer> positions, int stringIndex) {
    }

    /** The site that holds the {@code name_index} of the {@code NameAndType} entry, or {@code null}. */
    private static ReferenceSite nameSite(FileSites sites, annotate4j.classfile.structure.constantpool.NameAndTypeInfo pair) {
        for (ReferenceSite site : sites.sites()) {
            if (site.owner() == pair && site.kind() == SiteKind.MEMBER_NAME && site.field().equals("nameIndex")) {
                return site;
            }
        }
        return null;
    }

    /**
     * The name a consumer of a {@code NameAndType} entry wants: the member a member
     * reference resolves to, the method an {@code EnclosingMethod} attribute names, or the
     * name of a dynamic constant or of a call site — which follows its bootstrap, and
     * which the renaming of the members does not touch but the SAM of
     * {@code LambdaMetafactory} (plan task 6.2).
     */
    private static String consumerName(ClassFileEntry entry, List<ConstantPoolItem> pool, ReferenceSite consumer,
                                       annotate4j.classfile.structure.constantpool.NameAndTypeInfo pair,
                                       MemberRenames members, Map<Integer, List<List<MemberKey>>> targetsByPoolIndex,
                                       List<RenameProblem> problems, Map<String, String> declarationNames) {
        String name = text(pool, pair.getNameIndex() & 0xFFFF);
        String descriptor = text(pool, pair.getDescriptorIndex() & 0xFFFF);
        if (name == null || descriptor == null) {
            return null;
        }
        if (consumer.owner() instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo reference) {
            int position = positionOf(pool, reference);
            if (position == 0) {
                return null;
            }
            List<List<MemberKey>> targets = targetsByPoolIndex.get(position);
            return targets == null ? null : members.afterReference(targets);
        }
        if (consumer.owner() instanceof annotate4j.classfile.structure.attribute.EnclosingMethodAttribute enclosing) {
            String owner = className(pool, enclosing.getClassIndex());
            if (owner == null) {
                return null;
            }
            // the method a class is declared in, named by the key of the member: the declaration of the member
            // in whatever file of its class — the versions of a multi-release class may name it differently,
            // and then the place keeps the old name, and the rehearsal decides
            return declarationNames.get(owner + "#" + name + ":" + descriptor);
        }
        if (consumer.owner() instanceof annotate4j.classfile.structure.constantpool.CommonDynamicInfo dynamic) {
            // the name of a dynamic constant or of a call site is what the bootstrap makes of it: the SAM of
            // a call site of the metafactory of the class library follows the renaming of the interface method,
            // and the other names of the bootstraps stay as they are (decision D5 of the plan)
            return callSiteName(entry, pool, dynamic, name, members, problems);
        }
        return null;
    }

    /**
     * The name the call site of a dynamic constant or of an {@code invokedynamic} wants:
     * the SAM of the {@code metafactory} of the class library — the pair of the name the
     * call site spells and the method type of its first argument — under the name the
     * renaming gives the interface method, or {@code null} when the name stays. A
     * bootstrap of the class library whose structure the mechanism can not read, at a call
     * site that names a renamed member, is {@code E-BOOTSTRAP-UNSUPPORTED}: nothing of it
     * is assumed.
     */
    private static String callSiteName(ClassFileEntry entry, List<ConstantPoolItem> pool,
                                       annotate4j.classfile.structure.constantpool.CommonDynamicInfo dynamic,
                                       String current, MemberRenames members, List<RenameProblem> problems) {
        annotate4j.classfile.structure.attribute.BootstrapMethod bootstrap = Lambdas.bootstrapOf(entry, dynamic);
        Lambdas.Kind kind = Lambdas.kindOf(pool, bootstrap);
        if (kind == Lambdas.Kind.NONE) {
            return null;
        }
        if (kind == Lambdas.Kind.UNSUPPORTED) {
            if (members.renamesName(current)) {
                problems.add(new RenameProblem(RenameProblem.BOOTSTRAP_UNSUPPORTED, RenameProblem.Severity.ERROR,
                        "the bootstrap method of the call site that spells the name «" + current + "» is one of the"
                        + " metafactory of the class library, and its arguments are not of the form the compiler"
                        + " writes: what the SAM of the call site is can not be told, and the renaming of the"
                        + " member of that name would not reach it", ReferenceSite.where(entry) + " / constant_pool #"
                        + pool.indexOf(dynamic) + 1));
            }
            return null;
        }
        String sam = Lambdas.samMethodType(pool, bootstrap);
        return sam == null ? null : members.samName(current, sam);
    }

    /** The new name of the member a declaration declares, or {@code null} when it keeps its name. */
    private static String declarationName(ClassFileEntry entry, List<ConstantPoolItem> pool, ReferenceSite site,
                                          MemberRenames members) {
        String name = text(pool, site.index());
        if (name == null) {
            return null;
        }
        String descriptor = null;
        if (site.owner() instanceof annotate4j.classfile.structure.Field field) {
            descriptor = text(pool, field.getDescriptorIndex() & 0xFFFF);
        } else if (site.owner() instanceof annotate4j.classfile.structure.Method method) {
            descriptor = text(pool, method.getDescriptorIndex() & 0xFFFF);
        }
        if (descriptor == null) {
            return null;
        }
        return members.after(MemberKey.of(entry.binaryName(), name, descriptor).in(entry.version()));
    }

    /**
     * The new name of the method of an annotation type that the element of an annotation
     * names, or {@code null} when the method keeps its name: the owner is the type of the
     * annotation, and the descriptor is the type of the value of the element as the return
     * type — the same from which the compiler declared the method.
     */
    private static String annotationName(List<ConstantPoolItem> pool, ReferenceSite site, MemberRenames members) {
        annotate4j.classfile.structure.annotation.Annotation annotation =
                site.enclosing(annotate4j.classfile.structure.annotation.Annotation.class);
        if (!(site.owner() instanceof annotate4j.classfile.structure.annotation.ElementValuePair pair) || annotation == null) {
            return null;
        }
        String owner = firstClass(text(pool, annotation.getTypeIndex()));
        String element = text(pool, site.index());
        String type = valueType(pool, pair.getElementValue());
        if (owner == null || element == null || type == null) {
            return null;
        }
        return members.after(MemberKey.of(owner, element, "()" + type));
    }

    /** The type of the value of an element of an annotation: the return descriptor of the method of the annotation type. */
    private static String valueType(List<ConstantPoolItem> pool, annotate4j.classfile.structure.annotation.ElementValue value) {
        if (value == null) {
            return null;
        }
        if (value instanceof annotate4j.classfile.structure.annotation.ConstValueIndex constant) {
            return constant.getTag() == 's' ? "Ljava/lang/String;" : String.valueOf((char) constant.getTag());
        }
        if (value instanceof annotate4j.classfile.structure.annotation.EnumConstValue enumeration) {
            return text(pool, enumeration.getTypeNameIndex());
        }
        if (value instanceof annotate4j.classfile.structure.annotation.ClassInfoIndex) {
            return "Ljava/lang/Class;";       // the method of the element returns a Class, whatever literal it is given
        }
        if (value instanceof annotate4j.classfile.structure.annotation.AnnotationValue nested) {
            return nested.getAnnotationValue() == null ? null
                    : text(pool, nested.getAnnotationValue().getTypeIndex());
        }
        if (value instanceof annotate4j.classfile.structure.annotation.ArrayValue array && array.getValues() != null
                && !array.getValues().isEmpty()) {
            String component = valueType(pool, array.getValues().get(0));
            return component == null ? null : "[" + component;
        }
        return null;
    }

    /** The first class a descriptor or a return descriptor names, or {@code null} when it names none or is not read. */
    private static String firstClass(String descriptor) {
        if (descriptor == null) {
            return null;
        }
        return Descriptors.classNames(descriptor).map(names -> names.isEmpty() ? null : names.get(0)).orElse(null);
    }

    /** The binary name the {@code CONSTANT_Class_info} entry at the index spells, or {@code null}. */
    private static String className(List<ConstantPoolItem> pool, short index) {
        int position = index & 0xFFFF;
        if (position < 1 || position > pool.size()
                || !(pool.get(position - 1) instanceof ClassInfo classInfo)) {
            return null;
        }
        return text(pool, classInfo.getNameIndex() & 0xFFFF);
    }

    /** The position of the entry in the pool, from 1, or 0 when the pool holds none there. */
    private static int positionOf(List<ConstantPoolItem> pool, ConstantPoolItem item) {
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) == item) {
                return i + 1;
            }
        }
        return 0;
    }

    /**
     * One copy of a {@code NameAndType} entry the plan makes: the consumer that is pointed
     * at it, the entry, and the final name with the final descriptor.
     */
    private record NameAndTypeCopy(int position, int natIndex, String name, String descriptor) {
    }

    /** The bootstrap method of the class library that derives the methods of a record. */
    private static final String OBJECT_METHODS = "java/lang/runtime/ObjectMethods";

    /**
     * The simple name a row of the {@code InnerClasses} attribute is to give a renamed
     * class; nothing for a class that keeps its name and for an anonymous class, whose
     * index stays 0.
     */
    private static Texts.Wish innerName(ReferenceSite site, int position, List<ConstantPoolItem> pool, ClassRenames names) {
        if (!(site.owner() instanceof InnerClass row)) {
            return null;
        }
        int innerName = row.getInnerNameIndex() & 0xFFFF;
        if (innerName == 0) {
            return null;            // an anonymous class has no inner name, whatever it is renamed to
        }
        int classIndex = row.getInnerClassInfoIndex() & 0xFFFF;
        if (!(classIndex >= 1 && classIndex <= pool.size() && pool.get(classIndex - 1) instanceof ClassInfo named)) {
            return null;
        }
        String oldName = text(pool, named.getNameIndex() & 0xFFFF);
        if (oldName == null || !names.renames(oldName)) {
            return null;
        }
        String oldInnerName = text(pool, innerName);
        String newInnerName = InnerNames.simpleName(oldName, oldInnerName, names.of(oldName));
        return newInnerName.equals(oldInnerName) ? null : new Texts.Wish(site, position, newInnerName);
    }

    private static String kind(SiteKind kind) {
        return kind == SiteKind.SIGNATURE ? "signature" : kind == SiteKind.CLASS_NAME ? "class name" : "descriptor";
    }

    private static String section(SiteKind kind) {
        return kind == SiteKind.SIGNATURE ? "section 4.7.9.1" : "section 4.3";
    }

    /** A pool that can not hold what the plan adds is refused before anything changes. */
    private static void checkPools(List<FilePlan> files, List<RenameProblem> problems) {
        for (FilePlan file : files) {
            if (file.positions() > PoolEditor.MAX_POSITIONS) {
                problems.add(new RenameProblem(RenameProblem.POOL_OVERFLOW, RenameProblem.Severity.ERROR,
                        "the constant pool of " + ReferenceSite.where(file.entry()) + " holds "
                        + Texts.grouped(file.entry().classFile().getConstantPoolList().size()) + " entries, and"
                        + " constant_pool_count is a u2: at most " + Texts.grouped(PoolEditor.MAX_POSITIONS)
                        + " entries fit in a pool, so the " + file.additions() + " the renaming would add do not fit",
                        ReferenceSite.where(file.entry())));
            }
        }
    }

    /**
     * The paths the output would have: no two entries under one path when the renaming
     * causes it, and the path of every class file reading back as a file of the same
     * multi-release version.
     */
    private static void checkOutputPaths(ClassSpace space, ClassRenames names, List<RenameProblem> problems) {
        Map<String, StoredEntry> firsts = new HashMap<String, StoredEntry>();
        for (StoredEntry stored : space.entries()) {
            boolean renamed = false;
            String path;
            if (stored instanceof ClassFileEntry file) {
                String newName = names.after(file.binaryName());
                renamed = !newName.equals(file.binaryName());
                path = file.outputPathUnder(newName);
                int readsBack;
                try {
                    readsBack = MultiReleasePaths.classVersion(path, ReferenceSite.where(file));
                } catch (ClassSpaceException ambiguous) {
                    problems.add(new RenameProblem(RenameProblem.NAME_INVALID, RenameProblem.Severity.ERROR,
                            ambiguous.getMessage(), ReferenceSite.where(file)));
                    continue;
                }
                if (readsBack != file.version()) {
                    problems.add(new RenameProblem(RenameProblem.NAME_INVALID, RenameProblem.Severity.ERROR,
                            "the class " + file.binaryName() + " is renamed to " + newName + " and would be written under '"
                            + path + "', the path of a file of the multi-release version " + readsBack + ": written and"
                            + " read again, it would be the file of version " + readsBack + " of its class instead of its "
                            + (file.version() == 0 ? "base file" : "file of version " + file.version())
                            + "; a base file must be written outside " + MultiReleasePaths.PREFIX
                            + ", and a versioned one under the directory of its own version", ReferenceSite.where(file)));
                    continue;
                }
            } else {
                path = stored.outputPath();
            }
            StoredEntry first = firsts.putIfAbsent(path, stored);
            if (first != null && (renamed || renamed(first, names))) {
                problems.add(new RenameProblem(RenameProblem.NAME_TAKEN, RenameProblem.Severity.ERROR,
                        "two entries would be written under the path '" + path + "': " + described(stored, names)
                        + ", which the renaming gives that path, and " + described(first, names)
                        + ", which keeps it: two entries can not have one path", address(first)));
            }
        }
    }

    private static boolean renamed(StoredEntry entry, ClassRenames names) {
        return entry instanceof ClassFileEntry file && !names.after(file.binaryName()).equals(file.binaryName());
    }

    private static String described(StoredEntry entry, ClassRenames names) {
        if (entry instanceof ClassFileEntry file) {
            return "the class " + names.after(file.binaryName()) + " (" + file.location() + ")";
        }
        return "the entry " + entry.location();
    }

    private static String address(StoredEntry entry) {
        return entry instanceof ClassFileEntry file ? ReferenceSite.where(file) : entry.location();
    }

    /** The decoded text of the {@code Utf8} entry at an index, or {@code null} when there is none. */
    static String text(List<ConstantPoolItem> pool, int index) {
        return index >= 1 && index <= pool.size() && pool.get(index - 1) instanceof Utf8Info utf8 ? utf8.getBytesStr() : null;
    }

    /**
     * The version stamp of the space the plan was built at.
     *
     * @return the stamp
     */
    long stamp() {
        return stamp;
    }

    /**
     * The final names of the classes the plan renames.
     *
     * @return the names
     */
    ClassRenames names() {
        return names;
    }

    /**
     * Whether an error blocks the plan: nothing of it is applied.
     *
     * @return {@code true} when there is at least one error
     */
    boolean hasErrors() {
        for (RenameProblem problem : problems) {
            if (problem.isError()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The problems of the plan, in the order they were found.
     *
     * @return the problems
     */
    List<RenameProblem> problems() {
        return problems;
    }

    /**
     * The class files the plan changes, in the order of the space.
     *
     * @return the changed files
     */
    List<FilePlan> files() {
        return files;
    }

    /**
     * Rehearses the plan on copies of the files it changes and links the final state.
     *
     * @return the differences between the final state and the expected one
     */
    List<RenameProblem> rehearse() {
        if (hasErrors()) {
            return List.of();         // nothing of the set is applied: there is no final state to expect
        }
        return Rehearsal.of(linker, names, members, files);
    }

    /**
     * The state of every reference the renaming expects.
     *
     * @return the expected state
     */
    annotate4j.classfile.link.LinkSnapshot expectedState() {
        return Rehearsal.expectedState(linker, names, members);
    }

    /**
     * The report of the plan: its problems and what it renames.
     *
     * @return the report
     */
    RenameReport report() {
        return new RenameReport(problems, changes);
    }
}
