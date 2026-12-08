package annotate4j.classfile.rename;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.ClassSpaceException;
import annotate4j.classfile.space.MultiReleasePaths;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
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
    private final List<RenameProblem> problems;
    private final List<RenameChange> changes;
    /** The class files the plan changes, in the order of the space. */
    private final List<FilePlan> files;

    private EditPlan(Linker linker, ClassRenames names, List<RenameProblem> problems, List<RenameChange> changes,
                     List<FilePlan> files) {
        this.linker = linker;
        this.stamp = linker.versionStamp();
        this.names = names;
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
                FilePlan file = planFile(linker, entry, names, options, problems, stringChanges);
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
            problems.addAll(Rehearsal.of(linker, names, files));
        }
        return new EditPlan(linker, names, problems, changes, files);
    }

    /**
     * Plans one class file: every site that reads a text as a type says what it wants,
     * every entry is decided, and the copies are interned.
     */
    private static FilePlan planFile(Linker linker, ClassFileEntry entry, ClassRenames names, RenameOptions options,
                                     List<RenameProblem> problems, List<RenameChange> stringChanges) {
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
            if (!notReadable && texts.size() == 1 && sites.editableInPlace(utf8Index)) {
                // the entry is read as a type and as nothing else, and all its readers want one text: it says it
                String text = texts.iterator().next();
                plan.textInPlace(utf8Index, text);
                virtual.retext(utf8Index, text(pool, utf8Index), text);
            } else {
                // a string, a member name or an unreadable text shares the entry, or the file has an attribute the
                // specification does not define: the sites are pointed at the entries of the texts they want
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
        return Rehearsal.of(linker, names, files);
    }

    /**
     * The state of every reference the renaming expects.
     *
     * @return the expected state
     */
    annotate4j.classfile.link.LinkSnapshot expectedState() {
        return Rehearsal.expectedState(linker, names);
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
