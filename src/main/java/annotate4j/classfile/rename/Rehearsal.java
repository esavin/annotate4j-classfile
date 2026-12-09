package annotate4j.classfile.rename;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.ResolutionState;
import annotate4j.classfile.link.SelectionState;
import annotate4j.classfile.link.SiteRef;
import annotate4j.classfile.link.UsageState;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.utils.Descriptors;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * The rehearsal of the final state (section 4.4.6 of the plan): before the first model
 * of the space is changed, the plan is applied to copies of the class files it changes,
 * the copies are put in a space of their own next to the models of the files the plan
 * does not change, and that final state is linked. The state of every reference the new
 * linker finds is compared with the state the renaming expects — the snapshot of the
 * space before the renaming, mapped through the final names: an untouched reference
 * resolves to the same declaration, a changed one to the renamed declaration, and a
 * virtual invocation selects the same method for every run-time class of every view.
 * <p>
 * A difference is a reference the plan does not treat as the renaming means it:
 * {@code E-RESOLUTION-CHANGED} when a reference resolves to another declaration or to
 * none, {@code E-AMBIGUOUS-RESOLUTION} when a set of candidates a virtual machine
 * chooses from changes, {@code E-SELECTION-CHANGED} when a virtual invocation selects
 * another method on a run-time class of the space. The oracle is independent of the
 * checks that come before it — it reads the bytes the application would write and asks
 * the real linker what they mean — and so it is the backstop of the relations the plan
 * computes; the tests take one change out of a plan and see it red.
 * <p>
 * The rehearsal changes no model of the space: the copies are loaded from the bytes the
 * files have now, and the models of the files the plan does not change are only read.
 *
 * @author Eugene Savin
 */
final class Rehearsal {

    private Rehearsal() {
    }

    /**
     * Rehearses the plan.
     *
     * @param linker  the linker of the space the plan was built over
     * @param names   the final names of the classes
     * @param members the final names of the members
     * @param files   the files the plan changes, in the order of the space
     * @return the differences between the final state and the expected one; empty when
     *         the renaming keeps every reference what it means
     */
    static List<RenameProblem> of(Linker linker, ClassRenames names, MemberRenames members, List<FilePlan> files) {
        Map<ClassFileEntry, FilePlan> plans = new IdentityHashMap<ClassFileEntry, FilePlan>();
        for (FilePlan file : files) {
            plans.put(file.entry(), file);
        }
        ClassSpace staging = new ClassSpace();
        Map<ClassFileEntry, ClassFileEntry> copies = new IdentityHashMap<ClassFileEntry, ClassFileEntry>();
        for (StoredEntry stored : linker.space().entries()) {
            if (!(stored instanceof ClassFileEntry entry)) {
                continue;
            }
            FilePlan plan = plans.get(entry);
            ClassFile model = entry.classFile();
            if (plan != null) {
                // a copy of the file as it is now: the bytes it was read from, or the bytes of a model changed before
                byte[] bytes = entry.isChanged() || entry.originalBytes() == null ? dump(model) : entry.originalBytes();
                model = read(bytes, entry);
            }
            try {
                staging.addClass(entry.binaryName(), entry.version(), model);
            } catch (annotate4j.classfile.space.ClassSpaceException e) {
                // the space holds one file per version of a class: the staging space, built the same way, can not refuse
                throw new IllegalStateException("the rehearsal space refuses " + entry.location(), e);
            }
            for (ClassFileEntry file : staging.node(entry.binaryName()).files()) {
                if (file.version() == entry.version()) {
                    copies.put(entry, file);
                }
            }
        }
        Linker stagingLinker = new Linker(staging);
        for (FilePlan plan : files) {
            ClassFileEntry copy = copies.get(plan.entry());
            PoolEditor editor = new PoolEditor(copy.classFile(), stagingLinker.file(copy));
            plan.apply(editor, stagingLinker.file(copy));
        }
        for (String old : names.olds()) {
            staging.renameNode(old, names.of(old));
        }
        Linker after = new Linker(staging, linker.externals());
        return differences(linker, names, expectedState(linker, names, members), after.snapshot());
    }

    /**
     * The state of every reference the renaming expects: the snapshot of the space as it
     * is, with the classes, the descriptors and the names of the members mapped through
     * the final names.
     *
     * @param linker  the linker of the space
     * @param names   the final names of the classes
     * @param members the final names of the members
     * @return the expected state
     */
    static LinkSnapshot expectedState(Linker linker, ClassRenames names, MemberRenames members) {
        return linker.snapshot().renamed(names.function(), members(names, members));
    }

    /**
     * What every member becomes: its owner under the new name — an owner that is an array
     * type, the reference {@code [].clone()} of an enumeration for one, with the renamed
     * classes written into its descriptor —, its descriptor with the renamed classes
     * written into it, and its name under the name the renaming gives it.
     */
    static LinkSnapshot.MemberMapping members(ClassRenames names, MemberRenames renames) {
        if (renames == null || renames.keys().isEmpty()) {
            return classesOnly(names);
        }
        return renames.mapper(names);
    }

    /** What every member becomes when only the classes are renamed: the name is what it was. */
    private static LinkSnapshot.MemberMapping classesOnly(ClassRenames names) {
        return new LinkSnapshot.MemberMapping() {
            @Override
            public MemberKey map(MemberKey key, annotate4j.classfile.link.SiteRef site, int runtime) {
                MemberKey renamed = MemberKey.of(owner(key.owner(), names), key.name(),
                        Descriptors.rewrite(key.descriptor(), names.function()).orElse(key.descriptor()));
                return key.isPhysical() ? renamed.in(key.entryVersion()) : renamed;
            }
        };
    }

    private static String owner(String owner, ClassRenames names) {
        if (owner.startsWith("[")) {
            return Descriptors.rewrite(owner, names.function()).orElse(owner);
        }
        return names.after(owner);
    }

    /**
     * The differences between two states of the references of a space whose classes keep
     * their names, named by their kind.
     *
     * @param linker   the linker of the space: it gives the address of a place
     * @param expected the state expected
     * @param actual   the state found
     * @return the problems, in the order of the places
     */
    static List<RenameProblem> differences(Linker linker, LinkSnapshot expected, LinkSnapshot actual) {
        return differences(linker, ClassRenames.none(), expected, actual);
    }

    /**
     * The differences between two states of the references, named by their kind.
     *
     * @param linker   the linker of the space before the renaming: it gives the address of a place
     * @param names    the final names of the classes: they give a place of the final state its name before the renaming
     * @param expected the state the renaming expects
     * @param actual   the state the final state gives
     * @return the problems, in the order of the places of the expected state and then of the actual one
     */
    static List<RenameProblem> differences(Linker linker, ClassRenames names, LinkSnapshot expected, LinkSnapshot actual) {
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        java.util.Set<String> changed = new java.util.HashSet<String>();
        Map<String, ResolutionState> wantedResolutions = new HashMap<String, ResolutionState>();
        for (ResolutionState state : expected.resolutions()) {
            wantedResolutions.put(place(state.site(), state.runtime()), state);
        }
        Map<String, ResolutionState> foundResolutions = new HashMap<String, ResolutionState>();
        for (ResolutionState state : actual.resolutions()) {
            foundResolutions.put(place(state.site(), state.runtime()), state);
        }
        for (String place : union(wantedResolutions.keySet(), foundResolutions.keySet())) {
            ResolutionState wanted = wantedResolutions.get(place);
            ResolutionState found = foundResolutions.get(place);
            if (wanted != null && wanted.equals(found)) {
                continue;
            }
            boolean candidates = wanted != null && wanted.status() == Resolution.Status.CANDIDATES;
            String what;
            if (wanted == null) {
                what = described(found) + " resolves to " + found.status() + " " + found.targets() + " after the renaming and"
                        + " resolved to nothing before it";
            } else if (found == null) {
                what = described(wanted) + " resolves to nothing after the renaming and to " + wanted.status() + " " + wanted.targets()
                        + " before it";
            } else if (candidates) {
                what = described(wanted) + " names " + (wanted.targets().size() == 1 ? "a candidate" : "a set of candidates")
                        + " a virtual machine chooses from arbitrarily (" + wanted.targets() + " before the renaming, "
                        + found.status() + " " + found.targets() + " after), which the renaming does not keep whole"
                        + " (the JVM specification, sections 5.4.3.3 and 5.4.3.4)";
            } else {
                what = described(wanted) + " resolves to " + found.status() + " " + found.targets() + " after the renaming, not to "
                        + wanted.status() + " " + wanted.targets() + " as the renaming expects (the JVM specification, section 5.4.3)";
            }
            problems.add(new RenameProblem(candidates ? RenameProblem.AMBIGUOUS_RESOLUTION : RenameProblem.RESOLUTION_CHANGED,
                    RenameProblem.Severity.ERROR, what, address(linker, names, (wanted == null ? found : wanted).site())));
            changed.add(place((wanted == null ? found : wanted).site()));
        }
        Map<String, SelectionState> wantedSelections = new HashMap<String, SelectionState>();
        for (SelectionState state : expected.selections()) {
            wantedSelections.put(place(state.site(), state.runtime()), state);
        }
        Map<String, SelectionState> foundSelections = new HashMap<String, SelectionState>();
        for (SelectionState state : actual.selections()) {
            foundSelections.put(place(state.site(), state.runtime()), state);
        }
        for (String place : union(wantedSelections.keySet(), foundSelections.keySet())) {
            SelectionState wanted = wantedSelections.get(place);
            SelectionState found = foundSelections.get(place);
            if (wanted != null && wanted.equals(found)) {
                continue;
            }
            SelectionState any = wanted == null ? found : wanted;
            problems.add(new RenameProblem(RenameProblem.SELECTION_CHANGED, RenameProblem.Severity.ERROR, "the " + any.mnemonic()
                    + " of " + any.resolved() + " selects " + (found == null ? "nothing" : found.selected()) + " on the run-time"
                    + " classes of the space after the renaming, not " + (wanted == null ? "nothing" : wanted.selected()) + " as the"
                    + " renaming expects (the JVM specification, section 5.4.6)", address(linker, names, any.site())));
            changed.add(place(any.site()));
        }
        java.util.Set<UsageState> foundUsages = new java.util.HashSet<UsageState>(actual.usages());
        for (UsageState wanted : expected.usages()) {
            if (foundUsages.contains(wanted) || changed.contains(place(wanted.site()))) {
                continue;
            }
            problems.add(new RenameProblem(wanted.kind() == annotate4j.classfile.link.UsageKind.SELECTION
                    ? RenameProblem.SELECTION_CHANGED : RenameProblem.RESOLUTION_CHANGED, RenameProblem.Severity.ERROR,
                    "the use of " + wanted.member() + " of the kind " + wanted.kind() + " at this place is not among the uses the"
                            + " final state has", address(linker, names, wanted.site())));
        }
        java.util.Set<UsageState> wantedUsages = new java.util.HashSet<UsageState>(expected.usages());
        for (UsageState found : actual.usages()) {
            if (!wantedUsages.contains(found) && !changed.contains(place(found.site()))) {
                problems.add(new RenameProblem(RenameProblem.RESOLUTION_CHANGED, RenameProblem.Severity.ERROR, "the final state"
                        + " uses " + found.member() + " of the kind " + found.kind() + " at this place, which the renaming does not"
                        + " expect", address(linker, names, found.site())));
            }
        }
        return problems;
    }

    /** The place of a state: its file, its site and the runtime of its view; the name of the entry is left out, since it changes. */
    private static String place(SiteRef site, int runtime) {
        return site.file() + ":" + site.site() + ":" + runtime;
    }

    private static String place(SiteRef site) {
        return site.file() + ":" + site.site();
    }

    /** The keys of two maps, those of the first map first. */
    private static List<String> union(java.util.Set<String> first, java.util.Set<String> second) {
        List<String> all = new ArrayList<String>(first);
        for (String key : second) {
            if (!first.contains(key)) {
                all.add(key);
            }
        }
        return all;
    }

    private static String address(Linker linker, ClassRenames names, SiteRef site) {
        int at = site.entry().lastIndexOf('@');
        String old = names.before(site.entry().substring(0, at)) + site.entry().substring(at);
        return linker.address(new SiteRef(site.file(), old, site.site()));
    }

    private static String described(ResolutionState state) {
        return "the reference to " + state.owner() + "." + state.name() + ":" + state.descriptor();
    }

    private static byte[] dump(ClassFile model) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            new EntrySizeDumpBuilder(out).dump(model);
        } catch (annotate4j.core.bin.dump.exceptions.FieldWriteException e) {
            throw new IllegalStateException("the model of " + model.getClass().getName() + " can not be written", e);
        }
        return out.toByteArray();
    }

    private static ClassFile read(byte[] bytes, ClassFileEntry entry) {
        try {
            return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(bytes)).load();
        } catch (annotate4j.core.bin.exceptions.FieldReadException e) {
            throw new IllegalStateException("the bytes of " + entry.location() + " can not be read again", e);
        }
    }
}
