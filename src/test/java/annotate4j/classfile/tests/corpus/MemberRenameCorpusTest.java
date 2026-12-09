package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.AccessFlags;
import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.LogicalMember;
import annotate4j.classfile.rename.RenameChange;
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameOracles;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Every field and every private or static method of three artifacts of the corpus is
 * renamed, to a name of its own, and every oracle is asked of the jar the renaming wrote
 * (plan task 6.5, acceptance criterion 3 of the plan): the model reads every file and the
 * validator finds what it found before; every class file is written again as it was read;
 * the state of the references is the expected one in every runtime view; and the classes
 * the virtual machine can not initialize are the classes it could not initialize before
 * the renaming, in both directions. The targets the mechanism does not give —
 * a constructor, a constant of an enumeration, a member the files of its class declare
 * differently — are refused with the code the plan gives them, and the report of the
 * refused ones names every one of them; the applied set has no error.
 *
 * @author Eugene Savin
 */
public class MemberRenameCorpusTest {

    /** The artifacts of {@code mvn test} (the plan, section 5.1). */
    private static final List<String> ARTIFACTS = List.of("snakeyaml-2.3", "jackson-core-2.18.3", "guava-r07");

    /** The prefix of the names the members take: one that nothing spells. */
    private static final String PREFIX = "zzrnm";

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testEveryFieldAndEveryPrivateOrStaticMethodOfThreeArtifactsIsRenamedAndEveryOracleIsGreen()
            throws Exception {
        Map<String, Path> jars;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            jars = Corpus.artifacts();
        }
        List<String> failures = Collections.synchronizedList(new ArrayList<String>());
        Map<String, String> counters = Collections.synchronizedMap(new TreeMap<String, String>());
        ARTIFACTS.parallelStream().forEach(artifact -> {
            try {
                counters.put(artifact, sweep(artifact, jars.get(artifact), failures));
            } catch (Exception e) {
                failures.add(artifact + ": the sweep threw " + e);
            }
        });
        Collections.sort(failures);
        for (Map.Entry<String, String> counter : counters.entrySet()) {
            System.out.println("[corpus] member renaming " + counter.getKey() + ": " + counter.getValue());
        }
        Assert.assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private static String sweep(String artifact, Path jar, List<String> failures) throws Exception {
        long start = System.nanoTime();
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            ClassSpace space = ClassSpace.load(jar);
            RenameOracles.Baseline baseline = RenameOracles.baseline(space);
            List<String> order = new ArrayList<String>();
            for (ClassNode node : space.classes()) {
                if (!node.isModule()) {
                    order.add(node.name());
                }
            }
            Collections.sort(order);
            Map<String, String> before = RenameOracles.initializationFailures(jar, order);
            long loaded = System.nanoTime();

            // the members: the fields, and the private and the static methods of every file, each logical member
            // with the name of its own; what the mechanism does not give is collected for the report of the
            // refused ones
            List<MemberTarget> targets = new ArrayList<MemberTarget>();
            java.util.Set<String> logicalMembers = new java.util.HashSet<String>();
            for (ClassNode node : space.classes()) {
                if (node.isModule()) {
                    continue;
                }
                for (ClassFileEntry file : node.files()) {
                    targets.addAll(targetsOf(space, file));
                }
            }
            Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
            int ordinal = 0;
            List<MemberTarget> refused = new ArrayList<MemberTarget>();
            for (MemberTarget target : targets) {
                if (target.code() != null) {
                    refused.add(target);        // the mechanism does not give it: the report of the refused ones
                    continue;
                }
                // the member of every file of its class takes one name: the reference of another file resolves
                // it in the view of its own, and the views of a multi-release jar must agree on the name
                String logical = target.file().binaryName() + "#" + target.name() + ":" + target.descriptor();
                if (!logicalMembers.add(logical)) {
                    continue;           // the request for the member names every file of its class
                }
                if (target.method()) {
                    renamer.renameMethod(target.file().binaryName(), target.name(), target.descriptor(), PREFIX + ordinal);
                } else {
                    renamer.renameField(target.file().binaryName(), target.name(), target.descriptor(), PREFIX + ordinal);
                }
                ordinal++;
            }
            RenameReport report = renamer.check();
            // what the mechanism accepts with a warning — what a stream or the launcher finds by its name —
            // is not of the applied set either: the run asks the oracles of what the class files alone keep
            if (!report.hasErrors() && !report.problems(RenameProblem.LOOKED_UP_BY_NAME).isEmpty()) {
                renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
                ordinal = 0;
                refused = new ArrayList<MemberTarget>();
                logicalMembers = new java.util.HashSet<String>();
                for (MemberTarget target : targets) {
                    String logical = target.file().binaryName() + "#" + target.name() + ":" + target.descriptor();
                    if (target.code() != null || !logicalMembers.add(logical)) {
                        continue;
                    }
                    if (target.method()) {
                        renamer.renameMethod(target.file().binaryName(), target.name(), target.descriptor(),
                                PREFIX + ordinal);
                    } else {
                        renamer.renameField(target.file().binaryName(), target.name(), target.descriptor(),
                                PREFIX + ordinal);
                    }
                    ordinal++;
                }
                report = renamer.check();
                List<String> warned = warnedMembers(report);
                renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
                ordinal = 0;
                refused = new ArrayList<MemberTarget>();
                logicalMembers = new java.util.HashSet<String>();
                for (MemberTarget target : targets) {
                    String logical = target.file().binaryName() + "#" + target.name() + ":" + target.descriptor();
                    if (target.code() != null || !logicalMembers.add(logical)
                            || warned.contains(target.key().logical().toString())) {
                        if (target.code() != null || warned.contains(target.key().logical().toString())) {
                            refused.add(target);
                        }
                        continue;
                    }
                    if (target.method()) {
                        renamer.renameMethod(target.file().binaryName(), target.name(), target.descriptor(),
                                PREFIX + ordinal);
                    } else {
                        renamer.renameField(target.file().binaryName(), target.name(), target.descriptor(),
                                PREFIX + ordinal);
                    }
                    ordinal++;
                }
                report = renamer.check();
            }
            if (report.hasErrors()) {
                failures.add(artifact + ": the renaming of the members is refused: "
                        + report.problems().stream().filter(RenameProblem::isError).limit(5).toList());
                return "refused";
            }
            // the report of the refused ones: every member the mechanism does not give is named with the code
            // the plan refuses it with
            Renamer refusedRenamer = new Renamer(space, RenameOptions.defaults());
            Map<String, Integer> expectedCodes = new TreeMap<String, Integer>();
            int refusedOrdinal = 0;
            java.util.Set<String> refusedLogical = new java.util.HashSet<String>();
            for (MemberTarget target : refused) {
                if (target.code() == null) {
                    continue;
                }
                // the member of every file of its class is refused once: the requests for one member are one
                String logical = target.file().binaryName() + "#" + target.name() + ":" + target.descriptor();
                if (!refusedLogical.add(logical)) {
                    continue;
                }
                expectedCodes.merge(target.code(), 1, Integer::sum);
                if (target.method()) {
                    refusedRenamer.renameMethod(target.file().binaryName(), target.name(), target.descriptor(),
                            "zzref" + refusedOrdinal);
                } else {
                    refusedRenamer.renameField(target.file().binaryName(), target.name(), target.descriptor(),
                            "zzref" + refusedOrdinal);
                }
                refusedOrdinal++;
            }
            RenameReport refusedReport = refusedRenamer.check();
            Map<String, Integer> codes = new TreeMap<String, Integer>();
            for (RenameProblem problem : refusedReport.problems()) {
                if (problem.isError()) {
                    codes.merge(problem.code(), 1, Integer::sum);
                }
            }
            if (!codes.equals(expectedCodes)) {
                failures.add(artifact + ": the refused members are " + expectedCodes + " and the report names "
                        + codes);
            }
            // the state the renaming expects, built from the snapshot before the application
            LinkSnapshot expectedState = renamer.expectedState();
            long checked = System.nanoTime();
            report = renamer.apply();
            long applied = System.nanoTime();
            long renamed = report.renames().stream()
                    .filter(change -> change.kind().equals(RenameChange.METHOD)
                            || change.kind().equals(RenameChange.FIELD)).count();
            if (renamed != ordinal) {
                failures.add(artifact + ": " + renamed + " members renamed, " + ordinal + " requested");
            }
            Path out = Files.createTempDirectory("member-rename-corpus").resolve(artifact + ".jar");
            space.write(out);
            ClassSpace reloaded = ClassSpace.load(out);
            long written = System.nanoTime();

            // the oracles
            List<String> violations = RenameOracles.newViolations(baseline, RenameOracles.state(reloaded, Map.of()));
            if (!violations.isEmpty()) {
                failures.add(artifact + ": the validator finds " + violations.size() + " differences: "
                        + violations.subList(0, Math.min(violations.size(), 5)));
            }
            List<String> bytes = RenameOracles.redumpDifferences(reloaded);
            if (!bytes.isEmpty()) {
                failures.add(artifact + ": " + bytes.size() + " class files are not written again as they were read: "
                        + bytes.subList(0, Math.min(bytes.size(), 5)));
            }
            List<String> postLink = RenameOracles.postLinkDifferences(expectedState, space.linker().snapshot());
            if (!postLink.isEmpty()) {
                failures.add(artifact + ": the state of the references after the application is not the expected one: "
                        + postLink.subList(0, Math.min(postLink.size(), 5)));
            }
            long oracles = System.nanoTime();
            Map<String, String> after = RenameOracles.initializationFailures(out, order);
            for (String old : before.keySet()) {
                if (!after.containsKey(old)) {
                    failures.add(artifact + ": the class " + old + " could not be initialized before the renaming ("
                            + before.get(old) + ") and can be after it");
                }
            }
            for (String old : after.keySet()) {
                if (!before.containsKey(old)) {
                    failures.add(artifact + ": the class " + old + " can not be initialized after the renaming ("
                            + after.get(old) + ") and could be before it");
                }
            }
            long done = System.nanoTime();
            Map<String, AtomicInteger> warnings = new TreeMap<String, AtomicInteger>();
            for (RenameProblem problem : report.problems()) {
                warnings.computeIfAbsent(problem.code(), key -> new AtomicInteger()).incrementAndGet();
            }
            return ordinal + " members renamed, " + refused.size() + " refused, "
                    + entries(reloaded) + " class files written and read again, "
                    + space.linker().views().size() + " runtime views, warnings " + warnings + "; load "
                    + seconds(loaded, start) + ", check " + seconds(checked, loaded) + ", apply "
                    + seconds(applied, checked) + ", write and reload " + seconds(written, applied) + ", oracles "
                    + seconds(oracles, written) + ", virtual machine " + seconds(done, oracles);
        }
    }

    /**
     * The keys of the members a report warns of: what a stream or the launcher finds by
     * its name, spelled in the message of the warning. The keys of the message spell the
     * file a member of a multi-release class is declared in, and the keys of the targets
     * are compared without it.
     */
    private static List<String> warnedMembers(RenameReport report) {
        List<String> keys = new ArrayList<String>();
        for (RenameProblem problem : report.problems(RenameProblem.LOOKED_UP_BY_NAME)) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("the (?:method|field) (\\S+#\\S+) is renamed").matcher(problem.message());
            if (matcher.find()) {
                keys.add(matcher.group(1).replaceAll("@[^#]*#", "#"));
            }
        }
        return keys;
    }

    /** The members of the file: the fields, and the private and the static methods, with the code that refuses them. */
    private static List<MemberTarget> targetsOf(ClassSpace space, ClassFileEntry file) {
        List<MemberTarget> targets = new ArrayList<MemberTarget>();
        List<Field> fields = file.classFile().getFieldList();
        if (fields != null) {
            for (Field field : fields) {
                if (field == null) {
                    continue;
                }
                String name = MemberNames.text(file, field.getNameIndex());
                String descriptor = MemberNames.text(file, field.getDescriptorIndex());
                if (name == null || descriptor == null) {
                    continue;
                }
                if ((field.getAccessFlags() & AccessFlags.ENUM) != 0) {
                    targets.add(new MemberTarget(file, name, descriptor, false, "E-RESERVED-NAME"));
                } else {
                    targets.add(new MemberTarget(file, name, descriptor, false, null));
                }
            }
        }
        List<Method> methods = file.classFile().getMethodList();
        if (methods != null) {
            for (Method method : methods) {
                if (method == null) {
                    continue;
                }
                String name = MemberNames.text(file, method.getNameIndex());
                String descriptor = MemberNames.text(file, method.getDescriptorIndex());
                if (name == null || descriptor == null) {
                    continue;
                }
                int flags = method.getAccessFlags() & 0xFFFF;
                if ((flags & (AccessFlags.PRIVATE | AccessFlags.STATIC)) == 0) {
                    continue;           // the families are of the other test
                }
                if (name.equals("<init>") || name.equals("<clinit>")) {
                    targets.add(new MemberTarget(file, name, descriptor, true, "E-RESERVED-NAME"));
                    continue;
                }
                LogicalMember member = space.linker().member(file.binaryName(), name, descriptor);
                if (member.status() == LogicalMember.Status.DIVERGES) {
                    // the member the files of its class declare differently: the unrefined request is refused,
                    // and the request for one file of it is of the other tests
                    targets.add(new MemberTarget(file, name, descriptor, true, "E-MR-DIVERGES"));
                    continue;
                }
                if (isEnum(space, file) && (name.equals("values") || name.equals("valueOf"))) {
                    targets.add(new MemberTarget(file, name, descriptor, true, "E-RESERVED-NAME"));
                    continue;
                }
                targets.add(new MemberTarget(file, name, descriptor, true, null));
            }
        }
        return targets;
    }

    /** Whether the class of the file is an enumeration: it extends java/lang/Enum. */
    private static boolean isEnum(ClassSpace space, ClassFileEntry file) {
        return "java/lang/Enum".equals(space.linker().supertypes(file).superclass());
    }

    private static int entries(ClassSpace reloaded) {
        int entries = 0;
        for (annotate4j.classfile.space.StoredEntry stored : reloaded.entries()) {
            if (stored instanceof ClassFileEntry) {
                entries++;
            }
        }
        return entries;
    }

    private static String seconds(long end, long start) {
        return String.format("%.1f s", (end - start) / 1e9);
    }

    /** One member of one file of the space, with the code that refuses it, when one does. */
    private record MemberTarget(ClassFileEntry file, String name, String descriptor, boolean method, String code) {

        MemberKey key() {
            return MemberKey.of(file.binaryName(), name, descriptor).in(file.version());
        }
    }
}

/** The texts of the pool of a file, for the tests of the corpus. */
final class MemberNames {

    private MemberNames() {
    }

    static String text(ClassFileEntry file, short index) {
        int position = index & 0xFFFF;
        List<annotate4j.classfile.structure.constantpool.ConstantPoolItem> pool = file.classFile().getConstantPoolList();
        if (position < 1 || pool == null || position > pool.size()
                || !(pool.get(position - 1) instanceof annotate4j.classfile.structure.constantpool.Utf8Info utf8)) {
            return null;
        }
        return utf8.getBytesStr();
    }
}
