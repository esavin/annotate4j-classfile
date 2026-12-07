package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LogicalMember;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.RefKind;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.RuntimeView;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The resolution of the member references over the artifacts of the corpus (plan task 3.4,
 * items (a), (b) and (v)).
 * <ul>
 * <li>(a) Over the base files of snakeyaml, jackson-core and guava every reference gets
 *     one of the four outcomes of the audit of the plan, section 3.1 — the note to the
 *     table gives the absolute numbers of {@code RefStats} — and nothing is unresolved
 *     without a reason; the candidate sets are counted on their own and are not fitted to
 *     a number.</li>
 * <li>(b) Every physical file is resolved in every view that selects it, the version-only
 *     files included.</li>
 * <li>(v) The field {@code x} of {@code BigSignificand} is an {@code int[]} in the base
 *     file and a {@code byte[]} in the file of the version 11, and each reference resolves
 *     in the versions that declare it; the fields of {@code FastDoubleSwar} that exist in
 *     the versioned files only resolve to the declaration of the file the view selects.</li>
 * </ul>
 *
 * @author Eugene Savin
 */
public class ResolutionCorpusTest {

    /** An artifact of the audit and its base-only numbers: the four outcomes, in the order of the note to the table of the plan. */
    private record Artifact(String name, int declaredInOwner, int declaredInAncestor, int externalOwner, int externalAncestor) {
    }

    private static final List<Artifact> ARTIFACTS = List.of(
            new Artifact("snakeyaml-2.3", 2555, 169, 1425, 10),
            new Artifact("jackson-core-2.18.3", 3656, 574, 1170, 17),
            new Artifact("guava-r07", 5935, 422, 3524, 100));

    private static final String FDP = "com/fasterxml/jackson/core/internal/shaded/fdp/v2_18_3/";

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testEveryReferenceOfTheBaseFilesGetsOneOfTheFourOutcomesOfTheAudit() {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        ARTIFACTS.parallelStream().forEach(artifact -> {
            try {
                checkOutcomes(artifact, failures);
            } catch (RuntimeException e) {
                failures.add(artifact.name() + ": " + e);
            }
        });
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), "the four outcomes of the audit over the base files:\n" + String.join("\n", failures));
    }

    private void checkOutcomes(Artifact artifact, List<String> failures) {
        Linker linker = LinkerSpaces.of(artifact.name()).linker();
        RuntimeView base = linker.views().get(0);
        Map<Resolution.Origin, Integer> origins = new EnumMap<Resolution.Origin, Integer>(Resolution.Origin.class);
        int candidates = 0;
        int unresolved = 0;
        int references = 0;
        for (ClassFileEntry entry : linker.files()) {
            if (entry.version() != 0 || entry.isModule()) {
                continue;
            }
            for (Resolution resolution : linker.resolutions(entry)) {
                if (resolution.view() != base) {
                    continue;
                }
                references++;
                origins.merge(resolution.origin(), 1, Integer::sum);
                if (resolution.status() == Resolution.Status.CANDIDATES) {
                    candidates++;
                    Assert.assertFalse(resolution.targets().isEmpty());
                } else if (resolution.status() == Resolution.Status.RESOLVED) {
                    Assert.assertEquals(resolution.targets().size(), 1);
                } else {
                    unresolved++;
                    if (resolution.reason() == null || resolution.reason().isEmpty()) {
                        failures.add(artifact.name() + ": " + resolution.member() + " is unresolved without a reason: "
                                + resolution.entry().location());
                    }
                    Assert.assertTrue(resolution.targets().isEmpty());
                }
            }
        }
        if (origins.getOrDefault(Resolution.Origin.DECLARED_IN_OWNER, 0) != artifact.declaredInOwner()) {
            failures.add(artifact.name() + ": " + origins.getOrDefault(Resolution.Origin.DECLARED_IN_OWNER, 0)
                    + " references declared in the owner, the audit counted " + artifact.declaredInOwner());
        }
        if (origins.getOrDefault(Resolution.Origin.DECLARED_IN_ANCESTOR, 0) != artifact.declaredInAncestor()) {
            failures.add(artifact.name() + ": " + origins.getOrDefault(Resolution.Origin.DECLARED_IN_ANCESTOR, 0)
                    + " references declared in an ancestor of the space, the audit counted " + artifact.declaredInAncestor());
        }
        if (origins.getOrDefault(Resolution.Origin.EXTERNAL_OWNER, 0) != artifact.externalOwner()) {
            failures.add(artifact.name() + ": " + origins.getOrDefault(Resolution.Origin.EXTERNAL_OWNER, 0)
                    + " references to a class outside the space, the audit counted " + artifact.externalOwner());
        }
        if (origins.getOrDefault(Resolution.Origin.EXTERNAL_ANCESTOR, 0) != artifact.externalAncestor()) {
            failures.add(artifact.name() + ": " + origins.getOrDefault(Resolution.Origin.EXTERNAL_ANCESTOR, 0)
                    + " references declared only outside the space or nowhere, the audit counted " + artifact.externalAncestor());
        }
        System.out.println("[corpus] " + artifact.name() + ": " + references + " member references over the base files -> "
                + origins.getOrDefault(Resolution.Origin.DECLARED_IN_OWNER, 0) + " / "
                + origins.getOrDefault(Resolution.Origin.DECLARED_IN_ANCESTOR, 0) + " / "
                + origins.getOrDefault(Resolution.Origin.EXTERNAL_OWNER, 0) + " / "
                + origins.getOrDefault(Resolution.Origin.EXTERNAL_ANCESTOR, 0) + " (the audit: " + artifact.declaredInOwner()
                + " / " + artifact.declaredInAncestor() + " / " + artifact.externalOwner() + " / " + artifact.externalAncestor()
                + "); candidate sets " + candidates + ", unresolved with a reason " + unresolved);
    }

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testEveryFileIsResolvedInEveryViewThatSelectsIt() {
        List<String> failures = new ArrayList<String>();
        for (String artifact : List.of("jackson-core-2.18.3", "snakeyaml-2.3")) {
            Linker linker = LinkerSpaces.of(artifact).linker();
            int files = 0;
            int resolutions = 0;
            for (ClassFileEntry entry : linker.files()) {
                files++;
                List<RuntimeView> selecting = new ArrayList<RuntimeView>();
                for (RuntimeView view : linker.views()) {
                    if (view.selects(entry)) {
                        selecting.add(view);
                    }
                }
                int references = 0;
                for (ConstantPoolItem item : entry.classFile().getConstantPoolList()) {
                    if (item instanceof CommonRefInfo) {
                        references++;
                    }
                }
                // every view that selects the file resolves exactly its references; a view that does not selects none
                Map<Integer, Integer> perView = new LinkedHashMap<Integer, Integer>();
                for (RuntimeView view : selecting) {
                    perView.put(view.runtimeVersion(), 0);
                }
                for (Resolution resolution : linker.resolutions(entry)) {
                    resolutions++;
                    if (perView.merge(resolution.view().runtimeVersion(), 1, Integer::sum) == null) {
                        failures.add(artifact + ": " + entry.location() + " is resolved in " + resolution.view().name()
                                + ", which does not select it");
                    }
                }
                for (RuntimeView view : selecting) {
                    if (perView.get(view.runtimeVersion()) != references) {
                        failures.add(artifact + ": " + entry.location() + " in " + view.name() + ": " + perView.get(view.runtimeVersion())
                                + " resolutions for " + references + " member references");
                    }
                }
            }
            // the version-only module descriptor is selected from the runtime of its file on
            ClassNode descriptor = linker.space().node(artifact.equals("jackson-core-2.18.3")
                    ? "com.fasterxml.jackson.core" : "org.yaml.snakeyaml");
            if (descriptor == null || descriptor.base().isPresent() || descriptor.files().size() != 1) {
                failures.add(artifact + ": the module descriptor must exist as a versioned file only");
            } else {
                ClassFileEntry info = descriptor.files().get(0);
                int selecting = 0;
                for (RuntimeView view : linker.views()) {
                    if (view.effective(descriptor.name()) == info) {
                        selecting++;
                    } else {
                        Assert.assertNull(view.effective(descriptor.name()), artifact + ": no file of the descriptor below its version");
                    }
                }
                if (selecting != linker.views().size() - 1) {
                    failures.add(artifact + ": the descriptor is selected in " + selecting + " views");
                }
                linker.resolutions(info);
            }
            if (files == 0 || resolutions == 0) {
                failures.add(artifact + ": nothing resolved");
            }
            System.out.println("[corpus] " + artifact + ": " + files + " class files resolved in every view that selects them, "
                    + resolutions + " resolutions in " + linker.views().size() + " views");
        }
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testTheMembersOfAMultiReleaseClassResolveInTheVersionsThatDeclareThem() {
        Linker linker = LinkerSpaces.of("jackson-core-2.18.3").linker();
        List<Integer> runtimes = linker.views().stream().map(RuntimeView::runtimeVersion).toList();
        Assert.assertEquals(runtimes, List.of(0, 9, 11, 17, 21, 22), "the thresholds of jackson-core");
        ClassNode significand = linker.space().node(FDP + "BigSignificand");
        ClassFileEntry base = significand.base().orElseThrow();
        ClassFileEntry eleven = significand.files().get(1);
        Assert.assertEquals(eleven.version(), 11);

        // the field x is an int[] in the base file: the base file is selected below the runtime 11, the base view and
        // the view of the runtime 9 — the threshold another class brings
        Map<Integer, String> ints = resolveTo(linker, base, FDP + "BigSignificand", "x", "[I");
        Assert.assertEquals(ints, Map.of(0, FDP + "BigSignificand@base#x:[I", 9, FDP + "BigSignificand@base#x:[I"),
                "x:[I resolves below the runtime 11, to the base file");
        // and a byte[] in the file of the version 11: that file is selected from the runtime 11 on
        Map<Integer, String> bytes = resolveTo(linker, eleven, FDP + "BigSignificand", "x", "[B");
        Map<Integer, String> expected = new TreeMap<Integer, String>();
        for (int runtime : List.of(11, 17, 21, 22)) {
            expected.put(runtime, FDP + "BigSignificand@11#x:[B");
        }
        Assert.assertEquals(bytes, expected);
        LogicalMember intField = linker.member(FDP + "BigSignificand", "x", "[I");
        LogicalMember byteField = linker.member(FDP + "BigSignificand", "x", "[B");
        Assert.assertEquals(intField.status(), LogicalMember.Status.FOUND, "the int[] of the base file is one member");
        Assert.assertEquals(intField.declarations().size(), 1);
        Assert.assertEquals(byteField.status(), LogicalMember.Status.FOUND, "the byte[] of the version 11 is another member");
        Assert.assertEquals(byteField.declarations().get(0).entry(), eleven);
        Assert.assertEquals(intField.declarations().get(0).entry(), base);

        // the VarHandle fields of FastDoubleSwar exist in the versioned files only. Every version of the class has a
        // file, so each file is selected in the view of its version alone, and the reference each file holds to its
        // own field resolves there, to the declaration of that file
        ClassNode swar = linker.space().node(FDP + "FastDoubleSwar");
        Map<Integer, ClassFileEntry> files = new TreeMap<Integer, ClassFileEntry>();
        for (ClassFileEntry file : swar.files()) {
            files.put(file.version(), file);
        }
        Assert.assertEquals(new ArrayList<Integer>(files.keySet()), List.of(0, 11, 17, 21, 22));
        for (int version : List.of(11, 17, 21, 22)) {
            Map<Integer, String> readLongLE = resolveTo(linker, files.get(version), FDP + "FastDoubleSwar", "readLongLE",
                    "Ljava/lang/invoke/VarHandle;");
            Assert.assertEquals(String.valueOf(readLongLE), "{" + version + "=" + FDP + "FastDoubleSwar@" + version
                    + "#readLongLE:Ljava/lang/invoke/VarHandle;}", "the reference in the file of the version " + version
                    + " resolves in the view that runs that file, to the field that file declares");
        }
        LogicalMember field = linker.member(FDP + "FastDoubleSwar", "readLongLE", "Ljava/lang/invoke/VarHandle;");
        Assert.assertEquals(field.status(), LogicalMember.Status.FOUND, "declared in four files with the same flags");
        Assert.assertEquals(field.declarations().stream().map(declaration -> declaration.entry().version()).toList(), List.of(11, 17, 21, 22));
        // the methods that need the VarHandles are in the versioned files only too, and the base file does not know the field
        Assert.assertTrue(linker.declaration(files.get(0), "readLongLE", "Ljava/lang/invoke/VarHandle;").isEmpty());
        Assert.assertTrue(linker.declaration(files.get(22), "readLongLE", "Ljava/lang/invoke/VarHandle;").isPresent());
    }

    /** The resolutions of the references of the file to the member, by runtime version, as the key of the one target. */
    private static Map<Integer, String> resolveTo(Linker linker, ClassFileEntry entry, String owner, String name, String descriptor) {
        Map<Integer, String> targets = new TreeMap<Integer, String>();
        boolean found = false;
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        for (int i = 0; i < pool.size(); i++) {
            if (!(pool.get(i) instanceof CommonRefInfo reference)) {
                continue;
            }
            ClassInfo classInfo = (ClassInfo) pool.get((reference.getClassIndex() & 0xFFFF) - 1);
            NameAndTypeInfo member = (NameAndTypeInfo) pool.get((reference.getNameAndTypeIndex() & 0xFFFF) - 1);
            if (owner.equals(utf8(pool, classInfo.getNameIndex())) && name.equals(utf8(pool, member.getNameIndex()))
                    && descriptor.equals(utf8(pool, member.getDescriptorIndex()))) {
                found = true;
                for (RuntimeView view : linker.views()) {
                    if (!view.selects(entry)) {
                        continue;
                    }
                    Resolution resolution = linker.resolve(view, entry, i + 1);
                    Assert.assertEquals(resolution.status(), Resolution.Status.RESOLVED,
                            owner + "." + name + descriptor + " in " + view.name() + ": " + resolution.reason());
                    Assert.assertEquals(resolution.targets().size(), 1);
                    Assert.assertEquals(resolution.kind(), RefKind.FIELD);
                    Assert.assertEquals(resolution.member(), MemberKey.of(owner, name, descriptor));
                    targets.put(view.runtimeVersion(), resolution.targets().get(0).toString());
                }
            }
        }
        Assert.assertTrue(found, "the file holds a reference to " + owner + "." + name + descriptor + ": " + entry.location());
        return targets;
    }

    private static String utf8(List<ConstantPoolItem> pool, short index) {
        return ((Utf8Info) pool.get((index & 0xFFFF) - 1)).getBytesStr();
    }
}
