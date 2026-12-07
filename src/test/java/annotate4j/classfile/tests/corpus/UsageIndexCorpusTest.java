package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.link.ResolutionState;
import annotate4j.classfile.link.Usage;
import annotate4j.classfile.link.UsageKind;
import annotate4j.classfile.link.UsageState;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The index of the uses over the artifacts of the corpus (plan task 3.5): the index is
 * built over every file, every view and every site of the three artifacts the suite loads,
 * it is deterministic — the same snapshot twice — and it agrees with what the linker
 * answers one question at a time: every resolution of every reference is in the snapshot
 * at the address of its entry of the pool, every use has an address, and every class of
 * the space is named at least by its own file.
 * <p>
 * The method depends on the focused tests of the linker, so that a defect shows there
 * first; the dependency is declared on the method.
 *
 * @author Eugene Savin
 */
public class UsageIndexCorpusTest {

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testTheIndexOfTheUsesIsDeterministicAndCompleteOverTheArtifacts() {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        List.of("snakeyaml-2.3", "jackson-core-2.18.3", "guava-r07").parallelStream().forEach(artifact -> {
            try {
                check(artifact, failures);
            } catch (RuntimeException e) {
                failures.add(artifact + ": " + e);
            }
        });
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private static void check(String artifact, List<String> failures) {
        long start = System.nanoTime();
        ClassSpace space = LinkerSpaces.of(artifact);
        Linker linker = space.linker();
        LinkSnapshot snapshot = linker.snapshot();
        long built = System.nanoTime();
        if (!snapshot.equals(linker.snapshot())) {
            failures.add(artifact + ": the snapshot is not deterministic");
        }
        // every resolution of every file, in every view, is in the snapshot, at the address of the entry of the pool
        int resolutions = 0;
        for (ClassFileEntry entry : linker.files()) {
            int position = 0;
            for (Resolution resolution : linker.resolutions(entry)) {
                resolutions++;
                ResolutionState state = snapshot.resolutions().get(resolutions - 1);
                if (state.runtime() != resolution.view().runtimeVersion()
                        || !state.site().entry().equals(entry.binaryName() + "@" + (entry.version() == 0 ? "base" : entry.version()))
                        || !state.owner().equals(resolution.owner()) || !state.name().equals(resolution.name())
                        || !state.descriptor().equals(resolution.descriptor()) || state.status() != resolution.status()
                        || !state.targets().equals(resolution.targets())) {
                    failures.add(artifact + ": " + resolution + " is not the state " + state + " of the snapshot");
                    break;
                }
                String address = linker.address(state.site());
                String suffix = " / constant_pool #" + resolution.poolIndex();
                if (!address.endsWith(suffix) || !address.startsWith(entry.binaryName() + "@")) {
                    failures.add(artifact + ": the address of " + resolution + " is " + address + ", not ... " + suffix);
                    break;
                }
                position++;
            }
            // a file without member references has no state
            int references = 0;
            for (ConstantPoolItem item : entry.classFile().getConstantPoolList()) {
                if (item instanceof CommonRefInfo) {
                    references++;
                }
            }
            if (position != references * linker.views().stream().filter(view -> view.selects(entry)).count()) {
                failures.add(artifact + ": " + entry.location() + " has " + references + " references and " + position + " states");
            }
        }
        if (snapshot.resolutions().size() != resolutions) {
            failures.add(artifact + ": the snapshot holds " + snapshot.resolutions().size() + " resolutions, the files " + resolutions);
        }
        // every use has an address, and the list is sorted
        for (UsageState state : snapshot.usages()) {
            String address = linker.address(state.site());
            if (address.isEmpty()) {
                failures.add(artifact + ": no address for " + state);
            }
            if (state.kind().dependsOnView() != (state.runtime() >= 0)) {
                failures.add(artifact + ": a use of the kind " + state.kind() + " must " + (state.kind().dependsOnView() ? "" : "not ")
                        + "be decided in a view: " + state);
            }
        }
        List<UsageState> sorted = new ArrayList<UsageState>(snapshot.usages());
        sorted.sort(null);
        if (!sorted.equals(snapshot.usages())) {
            failures.add(artifact + ": the uses of the snapshot are not in their order");
        }
        // every class of the space is named at least once — by its own file — and a member of the space is used where the
        // linker says so
        for (ClassFileEntry entry : linker.files()) {
            if (!entry.isModule() && linker.mentions(entry.binaryName()).isEmpty()) {
                failures.add(artifact + ": " + entry.binaryName() + " is named nowhere");
            }
        }
        int sampled = 0;
        for (UsageState state : snapshot.usages()) {
            if (sampled >= 200) {
                break;
            }
            if (state.member().isPhysical() && state.kind() == UsageKind.RESOLUTION) {
                sampled++;
                List<Usage> uses = linker.uses(state.member());
                if (uses.stream().noneMatch(usage -> usage.kind() == state.kind()
                        && usage.location().equals(linker.address(state.site()))
                        && usage.view().runtimeVersion() == state.runtime())) {
                    failures.add(artifact + ": the use " + state + " is not among uses(" + state.member() + ")");
                    break;
                }
            }
        }
        System.out.println("[corpus] " + artifact + ": the index of the uses built in " + (built - start) / 1_000_000
                + " ms: " + snapshot.resolutions().size() + " resolutions, " + snapshot.selections().size() + " selections, "
                + snapshot.usages().size() + " uses, " + linker.mentions("java/lang/Object").size() + " places that name Object");
    }
}
