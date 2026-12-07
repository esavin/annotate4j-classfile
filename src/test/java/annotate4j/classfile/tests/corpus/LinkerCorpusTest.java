package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.tests.corpus.Corpus.Source;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The reference linker over the whole corpus (plan task 3.1, items (a) and (g)). Every
 * source of the corpus becomes a class space and every space gets its linker: files with
 * records, annotations, stack map tables and module descriptors, of every version from
 * 48.0 to 69.65535. The linker must be built over each of them, and its sites must be
 * exactly the sites of an independent walk ({@link SiteOracle}): for every class file, every
 * index the oracle finds must be a site of the linker with the same owner, the same kind
 * and the same value, and the linker must find nothing else. Together the files must
 * exercise every kind of a site there is.
 * <p>
 * The method depends on the focused tests of the linker, so that a defect shows there
 * first and not after a minute of loads; the dependency is declared on the method, the
 * way TestNG 7.9 honours it.
 *
 * @author Eugene Savin
 */
public class LinkerCorpusTest {

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testTheLinkerIsBuiltOverEverySourceOfTheCorpusAndFindsWhatAnIndependentWalkFinds() throws Exception {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        Set<SiteKind> kinds = ConcurrentHashMap.newKeySet();
        AtomicInteger files = new AtomicInteger();
        AtomicInteger sites = new AtomicInteger();
        Corpus.sources().parallelStream().forEach(source -> {
            try {
                ClassSpace space = LinkerSpaces.of(source);
                check(source, space, space.linker(), kinds, files, sites, failures);
            } catch (RuntimeException e) {
                failures.add(source.name() + ": " + e);
            }
        });
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), "the linker must be built over every source of the corpus and find exactly"
                + " the sites of the independent walk:\n" + String.join("\n", failures));
        Set<SiteKind> expected = EnumSet.allOf(SiteKind.class);
        expected.remove(SiteKind.NOT_POOL);
        Assert.assertEquals(kinds, expected, "every kind of a site but NOT_POOL occurs in the corpus");
        Assert.assertTrue(files.get() >= 2600, "every class file of the corpus: " + files.get());
        System.out.println("[corpus] the reference linker walked " + files.get() + " class files of "
                + Corpus.sources().size() + " sources, " + sites.get() + " sites, every kind of a site among them");
    }

    /** An artifact of the audit and the number of its {@code Utf8} entries that are the name of a member and a string. */
    private record Artifact(String name, int memberNameAndString) {
    }

    /** The base-only numbers of the audit of the plan, section 3.1: the row «Utf8 — одновременно имя члена и строка». */
    private static final List<Artifact> ARTIFACTS = List.of(
            new Artifact("snakeyaml-2.3", 62),
            new Artifact("jackson-core-2.18.3", 136),
            new Artifact("guava-r07", 72));

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testTheMemberNamesThatAreStringsAreCountedAsTheAuditCountedThem() {
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        ARTIFACTS.parallelStream().forEach(artifact -> {
            try {
                checkRoles(artifact, failures);
            } catch (RuntimeException e) {
                failures.add(artifact.name() + ": " + e);
            }
        });
        Collections.sort(failures);
        Assert.assertTrue(failures.isEmpty(), "the roles of the Utf8 entries must give the numbers of the audit over the"
                + " base files, and the versioned files must be walked like any other:\n" + String.join("\n", failures));
    }

    /**
     * The number of {@code Utf8} entries with the roles {@code MEMBER_NAME} and
     * {@code STRING} over the base files of the artifact must be the number of the audit
     * (plan task 3.2, item (v)); the versioned files are counted the same way, without a
     * number to compare with, and every class file of the jar must be walked.
     */
    private static void checkRoles(Artifact artifact, List<String> failures) {
        Linker linker = LinkerSpaces.of(artifact.name()).linker();
        int base = 0;
        int versioned = 0;
        int files = 0;
        for (ClassFileEntry entry : linker.files()) {
            files++;
            FileSites file = linker.file(entry);
            int module = entry.isModule() ? 1 : 0;
            int inFile = 0;
            for (Map.Entry<Integer, Set<SiteKind>> role : file.roles().entrySet()) {
                if (role.getValue().contains(SiteKind.MEMBER_NAME) && role.getValue().contains(SiteKind.STRING)) {
                    inFile++;
                }
            }
            if (entry.version() == 0 && module == 0) {
                base += inFile;
            } else if (entry.version() > 0) {
                versioned += inFile;
            }
        }
        if (base != artifact.memberNameAndString()) {
            failures.add(artifact.name() + ": " + base + " Utf8 entries are the name of a member and a string over the base"
                    + " files, the audit counted " + artifact.memberNameAndString());
        }
        if (files == 0) {
            failures.add(artifact.name() + ": no class file was walked");
        }
        System.out.println("[corpus] " + artifact.name() + ": Utf8 entries that are a member name and a string: " + base
                + " over the base files (the audit: " + artifact.memberNameAndString() + "), " + versioned
                + " over the versioned files; " + files + " class files walked");
    }

    private static void check(Source source, ClassSpace space, Linker linker, Set<SiteKind> kinds,
                              AtomicInteger files, AtomicInteger sites, List<String> failures) {
        int classFiles = 0;
        for (StoredEntry entry : space.entries()) {
            if (entry.isClassFile()) {
                classFiles++;
            }
        }
        if (linker.files().size() != classFiles) {
            failures.add(source.name() + ": the linker has " + linker.files().size() + " class files, the space "
                    + classFiles);
        }
        if (linker.versionStamp() != space.versionStamp()) {
            failures.add(source.name() + ": the linker was built for another stamp of the space");
        }
        for (ClassFileEntry entry : linker.files()) {
            FileSites file = linker.file(entry);
            IdentityHashMap<Object, List<String>> expected = SiteOracle.of(entry.classFile());
            int poolSize = entry.classFile().getConstantPoolList().size();
            for (ReferenceSite site : file.sites()) {
                sites.incrementAndGet();
                kinds.add(site.kind());
                String where = source.name() + ": " + entry.location() + ": ";
                if (site.kind() == SiteKind.NOT_POOL) {
                    failures.add(where + "a site of the kind NOT_POOL: " + site.location());
                }
                if (site.index() > poolSize) {
                    failures.add(where + "the index " + site.index() + " is past the pool of " + poolSize + " entries: "
                            + site.location());
                }
                List<String> indexes = expected.get(site.owner());
                if (indexes == null || !indexes.remove(site.kind() + ":" + site.index())) {
                    failures.add(where + "a site the independent walk does not know: " + site.kind() + " " + site.field()
                            + "=" + site.index() + " of " + site.owner().getClass().getSimpleName());
                }
            }
            for (Map.Entry<Object, List<String>> owner : expected.entrySet()) {
                if (!owner.getValue().isEmpty()) {
                    failures.add(source.name() + ": " + entry.location() + ": the linker did not find "
                            + owner.getValue() + " of " + owner.getKey().getClass().getSimpleName());
                }
            }
            files.incrementAndGet();
        }
    }
}
