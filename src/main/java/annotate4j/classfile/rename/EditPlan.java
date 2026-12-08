package annotate4j.classfile.rename;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The plan of a set of requests (section 4.6 of the plan): the final names of the
 * classes, the change of every site of every class file the requests touch, the entries
 * every pool gains, and the report. Built before the first mutation and applied as it
 * is: the application only performs what the plan checked.
 * <p>
 * <b>Not one index moves.</b> A text that is read as a type and as nothing else is
 * changed in place; every other text is copied at the end of the pool and the type sites
 * are pointed at the copy, so that a string constant that shares the entry keeps its
 * value. The decision is made on the final state of the pool: an entry the plan changes
 * in place is found under its new text and under no other, and a site wanting a text is
 * pointed at an entry whose <b>final</b> text is that text — never at an entry that is
 * about to say something else.
 * <p>
 * The order of everything is the order of the entries of the space and of the sites of a
 * file, so that the plan, the indexes of the new entries and the report do not depend on
 * the order in which the requests were made.
 *
 * @author Eugene Savin
 */
final class EditPlan {

    private final long stamp;
    private final ClassRenames names;
    private final List<RenameProblem> problems;
    private final List<RenameChange> changes;
    /** The class files the plan changes, in the order of the space. */
    private final List<FilePlan> files;

    private EditPlan(long stamp, ClassRenames names, List<RenameProblem> problems, List<RenameChange> changes,
                     List<FilePlan> files) {
        this.stamp = stamp;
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
    static EditPlan build(Linker linker, List<Request> requests) {
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        ClassRenames names = Requests.resolve(linker.space(), requests, problems);
        List<RenameChange> changes = new ArrayList<RenameChange>();
        for (String old : names.olds()) {
            changes.add(new RenameChange(RenameChange.CLASS, old, names.of(old)));
        }
        List<FilePlan> files = new ArrayList<FilePlan>();
        if (problems.stream().noneMatch(RenameProblem::isError)) {
            for (ClassFileEntry entry : linker.files()) {
                FilePlan file = planFile(linker, entry, names, problems);
                if (file.isChanged()) {
                    files.add(file);
                }
            }
        }
        return new EditPlan(linker.versionStamp(), names, problems, changes, files);
    }

    /**
     * Plans one class file: the class entries that name a renamed class, and the texts
     * that name one inside a descriptor or a signature.
     */
    private static FilePlan planFile(Linker linker, ClassFileEntry entry, ClassRenames names, List<RenameProblem> problems) {
        FileSites sites = linker.file(entry);
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        FilePlan plan = new FilePlan(entry, names.after(entry.binaryName()));
        VirtualPool virtual = new VirtualPool(pool);
        // what every text entry is to say, by the readers that name a renamed class: the name index → the new name
        Map<Integer, String> namesWanted = new TreeMap<Integer, String>();
        Map<Object, Integer> classIndexes = new IdentityHashMap<Object, Integer>();
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof ClassInfo classInfo) {
                classIndexes.put(classInfo, i + 1);
                int nameIndex = classInfo.getNameIndex() & 0xFFFF;
                String text = text(pool, nameIndex);
                if (text != null && names.renames(text)) {
                    namesWanted.put(nameIndex, names.of(text));
                }
            }
        }
        Map<ReferenceSite, Integer> positions = positions(sites);
        for (Map.Entry<Integer, String> wanted : namesWanted.entrySet()) {
            int utf8Index = wanted.getKey();
            String before = text(pool, utf8Index);
            if (sites.editableInPlace(utf8Index)) {
                // the entry is read as a type and as nothing else: it says the new name from now on
                plan.textInPlace(utf8Index, wanted.getValue());
                virtual.retext(utf8Index, before, wanted.getValue());
            } else {
                // a string or a member name shares the entry, or the file has an attribute the specification does
                // not define: the class entries are pointed at the entry of the new name and the old one stays
                virtual.need(wanted.getValue());
                for (ReferenceSite site : sites.roleSites(utf8Index)) {
                    if (site.kind() == SiteKind.CLASS_NAME) {
                        plan.className(positions.get(site), classIndexes.get(site.owner()), wanted.getValue());
                    }
                }
            }
        }
        plan.additions(virtual.additions());
        return plan;
    }

    /** The positions of the sites of a file, by the site object. */
    private static Map<ReferenceSite, Integer> positions(FileSites sites) {
        Map<ReferenceSite, Integer> positions = new IdentityHashMap<ReferenceSite, Integer>();
        List<ReferenceSite> all = sites.sites();
        for (int i = 0; i < all.size(); i++) {
            positions.put(all.get(i), i);
        }
        return positions;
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
     * The report of the plan: its problems and what it renames.
     *
     * @return the report
     */
    RenameReport report() {
        return new RenameReport(problems, changes);
    }
}
