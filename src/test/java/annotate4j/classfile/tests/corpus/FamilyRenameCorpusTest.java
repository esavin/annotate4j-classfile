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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every family of the space — the fields, the private and the static methods, and the
 * internal override and selection families of the non-private instance methods — is
 * renamed, each family to a name of its own, and every oracle is asked of the jar the
 * renaming wrote (plan task 6.5, acceptance criterion 3 of the plan): the validator, the
 * bytes, the state of the references in every runtime view, and the classes the virtual
 * machine can not initialize. A family the mechanism refuses — one that overrides, or is
 * what a virtual invocation selects as, a method of a class outside the space, for one —
 * is diagnosed with the code the plan refuses it with and is left as it is.
 *
 * @author Eugene Savin
 */
public class FamilyRenameCorpusTest {

    /** The artifacts of {@code mvn test} (the plan, section 5.1). */
    private static final List<String> ARTIFACTS = List.of("snakeyaml-2.3", "jackson-core-2.18.3", "guava-r07");

    private static final String MEMBER_PREFIX = "zzrnm";
    private static final String FAMILY_PREFIX = "zzfam";

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)
    public void testEveryFamilyOfThreeArtifactsIsRenamedAndEveryOracleIsGreen() throws Exception {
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
            System.out.println("[corpus] family renaming " + counter.getKey() + ": " + counter.getValue());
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

            // the members and the families of the space, each with the name of its own; the families the
            // mechanism refuses are taken out of the set, round by round, each named with the code the plan
            // refuses it with — the errors of a round name the members of the families it refuses
            Set<String> refused = new LinkedHashSet<String>();
            List<String> codes = new ArrayList<String>();
            Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
            int members = request(renamer, space, refused, MEMBER_PREFIX, FAMILY_PREFIX, codes);
            RenameReport report = renamer.check();
            int rounds = 0;
            while (rounds < 12) {
                rounds++;
                Set<String> named = namedMembers(report);
                int beforeRefused = refused.size();
                refused.addAll(named);
                refused.addAll(warnedMembers(report));
                if (refused.size() == beforeRefused) {
                    break;          // the errors and the warnings name nothing new: the set is what it is
                }
                renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
                codes = new ArrayList<String>();
                members = request(renamer, space, refused, MEMBER_PREFIX, FAMILY_PREFIX, codes);
                report = renamer.check();
            }
            if (report.hasErrors()) {
                failures.add(artifact + ": the renaming of the families is refused after " + rounds + " rounds: "
                        + report.problems().stream().filter(RenameProblem::isError).limit(5).toList());
                return "refused";
            }
            if (!report.problems(RenameProblem.LOOKED_UP_BY_NAME).isEmpty()) {
                failures.add(artifact + ": the applied set holds " + report.problems(RenameProblem.LOOKED_UP_BY_NAME)
                        .size() + " members a stream or the launcher finds by its name");
            }
            LinkSnapshot expectedState = renamer.expectedState();
            long checked = System.nanoTime();
            report = renamer.apply();
            long applied = System.nanoTime();
            long renamed = report.renames().stream()
                    .filter(change -> change.kind().equals(RenameChange.METHOD)
                            || change.kind().equals(RenameChange.FIELD)
                            || change.kind().equals(RenameChange.RECORD_COMPONENT)).count();
            if (renamed < members) {
                failures.add(artifact + ": " + renamed + " members and families renamed, " + members + " requested");
            }
            Path out = Files.createTempDirectory("family-rename-corpus").resolve(artifact + ".jar");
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
            return renamed + " members and families renamed, " + refused.size() + " refused, "
                    + entries(reloaded) + " class files written and read again, "
                    + space.linker().views().size() + " runtime views, warnings " + warnings + "; load "
                    + seconds(loaded, start) + ", check " + seconds(checked, loaded) + ", apply "
                    + seconds(applied, checked) + ", write and reload " + seconds(written, applied) + ", oracles "
                    + seconds(oracles, written) + ", virtual machine " + seconds(done, oracles);
        }
    }

    /**
     * Requests the members and the families the set applies: every field, every private and
     * static method, and every family none of whose members is refused already.
     *
     * @return how many requests were made
     */
    private static int request(Renamer renamer, ClassSpace space, Set<String> refused, String memberPrefix,
                               String familyPrefix, List<String> codes) {
        int ordinal = 0;
        Set<String> logicalMembers = new LinkedHashSet<String>();
        for (ClassNode node : space.classes()) {
            if (node.isModule()) {
                continue;
            }
            for (ClassFileEntry file : node.files()) {
                ordinal = fields(renamer, file, ordinal, memberPrefix, logicalMembers, refused, codes);
                ordinal = methods(renamer, space, file, ordinal, memberPrefix, logicalMembers, refused, codes);
            }
        }
        // the families: every family none of whose members is refused, with the name of its own
        int familyOrdinal = 0;
        for (List<MemberKey> family : new Renamer(space, RenameOptions.defaults()).families()) {
            boolean refusedFamily = false;
            MemberKey seed = null;
            for (MemberKey key : family) {
                if (seed == null) {
                    seed = key.logical();
                }
                if (refused.contains(key.logical().toString())) {
                    refusedFamily = true;
                }
            }
            if (refusedFamily || seed == null) {
                continue;
            }
            LogicalMember member = space.linker().member(seed.owner(), seed.name(), seed.descriptor());
            if (member.status() != LogicalMember.Status.FOUND) {
                continue;
            }
            renamer.renameMethod(seed.owner(), seed.name(), seed.descriptor(), familyPrefix + familyOrdinal);
            familyOrdinal++;
            ordinal++;
        }
        return ordinal;
    }

    private static int fields(Renamer renamer, ClassFileEntry file, int ordinal, String prefix,
                              Set<String> logicalMembers, Set<String> refused, List<String> codes) {
        List<Field> fields = file.classFile().getFieldList();
        if (fields == null) {
            return ordinal;
        }
        for (Field field : fields) {
            if (field == null) {
                continue;
            }
            String name = MemberNames.text(file, field.getNameIndex());
            String descriptor = MemberNames.text(file, field.getDescriptorIndex());
            if (name == null || descriptor == null) {
                continue;
            }
            String logical = file.binaryName() + "#" + name + ":" + descriptor;
            if ((field.getAccessFlags() & AccessFlags.ENUM) != 0) {
                if (refused.add(logical)) {
                    codes.add("E-RESERVED-NAME");
                }
                continue;
            }
            if (!logicalMembers.add(logical)) {
                continue;           // the member of another file of the class: one request names them all
            }
            if (refused.contains(logical)) {
                continue;
            }
            renamer.renameField(file.binaryName(), name, descriptor, prefix + ordinal);
            ordinal++;
        }
        return ordinal;
    }

    private static int methods(Renamer renamer, ClassSpace space, ClassFileEntry file, int ordinal, String prefix,
                               Set<String> logicalMembers, Set<String> refused, List<String> codes) {
        List<Method> methods = file.classFile().getMethodList();
        if (methods == null) {
            return ordinal;
        }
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
                continue;           // the non-private instance methods are of the families
            }
            String logical = file.binaryName() + "#" + name + ":" + descriptor;
            if (name.equals("<init>") || name.equals("<clinit>")) {
                if (refused.add(logical)) {
                    codes.add("E-RESERVED-NAME");
                }
                continue;
            }
            LogicalMember member = space.linker().member(file.binaryName(), name, descriptor);
            if (member.status() == LogicalMember.Status.DIVERGES) {
                if (refused.add(logical)) {
                    codes.add("E-MR-DIVERGES");
                }
                continue;
            }
            if (isEnum(space, file) && (name.equals("values") || name.equals("valueOf"))) {
                if (refused.add(logical)) {
                    codes.add("E-RESERVED-NAME");
                }
                continue;
            }
            if (!logicalMembers.add(logical)) {
                continue;
            }
            if (refused.contains(logical)) {
                continue;
            }
            renamer.renameMethod(file.binaryName(), name, descriptor, prefix + ordinal);
            ordinal++;
        }
        return ordinal;
    }

    /**
     * The members the errors of a round name: every member key the messages spell, logical
     * or physical. A family is refused as a whole, and the request of the family names its
     * seed; the errors of the plan name the members of the family — every one of them is
     * taken out, and the family with it.
     */
    private static Set<String> namedMembers(RenameReport report) {
        Set<String> named = new LinkedHashSet<String>();
        // the keys the messages spell: the member renamed, the family that holds it, and what the request asked for
        Pattern keys = Pattern.compile("(?:the method|the field|the family of|the accessor) (\\S+#\\S+)");
        Pattern asked = Pattern.compile("asked by rename(?:Method|Field)\\((\\S+), (\\S+), (\\S+) [^)]*\\)");
        for (RenameProblem problem : report.problems()) {
            if (!problem.isError()) {
                continue;
            }
            Matcher matcher = keys.matcher(problem.message());
            if (matcher.find()) {
                named.add(matcher.group(1).replaceAll("@[^#]*#", "#"));
            }
            matcher = asked.matcher(problem.message());
            while (matcher.find()) {
                named.add(matcher.group(1) + "#" + matcher.group(2) + ":" + matcher.group(3));
            }
        }
        return named;
    }

    /** The keys of the members a report warns of: what a stream or the launcher finds by its name. */
    private static Set<String> warnedMembers(RenameReport report) {
        Set<String> keys = new LinkedHashSet<String>();
        Pattern pattern = Pattern.compile("the (?:method|field) (\\S+#\\S+) is renamed");
        for (RenameProblem problem : report.problems(RenameProblem.LOOKED_UP_BY_NAME)) {
            Matcher matcher = pattern.matcher(problem.message());
            if (matcher.find()) {
                keys.add(matcher.group(1).replaceAll("@[^#]*#", "#"));
            }
        }
        return keys;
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
}
