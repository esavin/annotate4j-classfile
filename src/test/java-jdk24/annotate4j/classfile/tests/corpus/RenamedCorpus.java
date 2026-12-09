package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.rename.RenameChange;
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The renamed output of the corpus for the differential test (plan task 5.7): every
 * source of the corpus is loaded into a class space, every ordinary class is renamed
 * behind the package prefix {@code renamed/} with the string constants adapted — what
 * {@code RenameSweep classes} does with a jar —, the space is written to a jar, and the
 * class files of that jar are the files the JDK parser reads. A module descriptor is not
 * renamed and is among the files all the same, and a file of a multi-release version is
 * written under its version.
 * <p>
 * The source of a file names the source it came from and says that it was renamed, so
 * that a difference says which file of which renaming it is about. The sources are
 * renamed in parallel, each in a space of its own, once per JVM.
 *
 * @author Eugene Savin
 */
final class RenamedCorpus {

    /** The prefix every class is renamed behind. */
    private static final String PREFIX = "renamed/";

    private static List<Corpus.CorpusFile> files;
    private static List<Corpus.CorpusFile> memberFiles;
    private static List<Corpus.CorpusFile> familyFiles;

    private RenamedCorpus() {
    }

    /**
     * Every class file of the corpus as the renaming of every class wrote it.
     *
     * @return the files, in the order of the sources and of the entries of the jar written
     * @throws Exception when a source can not be loaded, renamed or written
     */
    static synchronized List<Corpus.CorpusFile> files() throws Exception {
        if (files == null) {
            files = rename();
        }
        return files;
    }

    /**
     * Every class file of the corpus as the renaming of the members wrote it — what
     * {@code RenameSweep members} does with a jar (plan task 6.5): every field and every
     * private or static method is renamed, one name per member, with the string constants
     * adapted, and what a stream or the launcher finds by its name stays as it is.
     *
     * @return the files
     * @throws Exception when a source can not be loaded, renamed or written
     */
    static synchronized List<Corpus.CorpusFile> memberFiles() throws Exception {
        if (memberFiles == null) {
            memberFiles = renameMembers();
        }
        return memberFiles;
    }

    /**
     * Every class file of the corpus as the renaming of the families wrote it — what
     * {@code RenameSweep families} does with a jar (plan task 6.5): the members of the
     * member renaming, and every internal override and selection family of the
     * non-private instance methods, one name per family.
     *
     * @return the files
     * @throws Exception when a source can not be loaded, renamed or written
     */
    static synchronized List<Corpus.CorpusFile> familyFiles() throws Exception {
        if (familyFiles == null) {
            familyFiles = renameMembers(true);
        }
        return familyFiles;
    }

    private static List<Corpus.CorpusFile> renameMembers() {
        return renameMembers(false);
    }

    private static List<Corpus.CorpusFile> renameMembers(boolean families) {
        List<Corpus.Source> sources = Corpus.sources();
        List<List<Corpus.CorpusFile>> perSource = new ArrayList<List<Corpus.CorpusFile>>(Collections.nCopies(sources.size(), null));
        // a class file load always logs the injection warnings of core: one per file
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            IntStream.range(0, sources.size()).parallel().forEach(index -> perSource.set(index, renameMembers(sources.get(index), families)));
        }
        List<Corpus.CorpusFile> all = new ArrayList<Corpus.CorpusFile>();
        for (List<Corpus.CorpusFile> ofSource : perSource) {
            all.addAll(ofSource);
        }
        return all;
    }

    /**
     * The members — and, when the families are asked, the families — of one source are
     * renamed, and the class files of the jar written are read back.
     */
    private static List<Corpus.CorpusFile> renameMembers(Corpus.Source source, boolean families) {
        try {
            ClassSpace space = CorpusSpaces.spaceOf(source);
            // what a stream or the launcher finds by its name stays as it is, and what the mechanism refuses is
            // not of the set: the rounds take the named members out, like the sweep and the corpus tests do
            Set<String> refused = new java.util.HashSet<String>();
            Renamer renamer = renamerOf(space, refused, families);
            int candidates = requests(renamer, space, refused, families);
            RenameReport report = renamer.check();
            int rounds = 0;
            while (rounds < 12 && (report.hasErrors() || !report.problems(RenameProblem.LOOKED_UP_BY_NAME).isEmpty())) {
                rounds++;
                Set<String> named = namedMembers(report);
                if (refused.addAll(named)) {
                    renamer = renamerOf(space, refused, families);
                    candidates = requests(renamer, space, refused, families);
                    report = renamer.check();
                } else {
                    break;          // the errors and the warnings name nothing new: the set is what it is
                }
            }
            Assert.assertTrue(!report.hasErrors(), source.name() + ": the renaming of its members is refused: "
                    + errors(report));
            Assert.assertTrue(report.problems(RenameProblem.LOOKED_UP_BY_NAME).isEmpty(),
                    source.name() + ": the applied set holds members a stream or the launcher finds by its name");
            report = renamer.apply();
            Assert.assertTrue(errors(report).isEmpty(), source.name() + ": the application is refused: " + errors(report));

            Path jar = Files.createTempDirectory("renamed-corpus")
                    .resolve(source.name().replaceAll("[^A-Za-z0-9._-]", "_") + (families ? "-families" : "-members") + ".jar");
            space.write(jar);
            List<Corpus.CorpusFile> files = new ArrayList<Corpus.CorpusFile>();
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                for (ZipEntry entry : Collections.list(zip.entries())) {
                    if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            files.add(new Corpus.CorpusFile(source.name() + (families ? " families" : " members"),
                                    entry.getName(), in.readAllBytes()));
                        }
                    }
                }
            }
            Assert.assertEquals(files.size(), source.files().size(), source.name() + ": every class file of the source is written");
            return files;
        } catch (Exception e) {
            throw new AssertionError(source.name() + ": the renaming of the source threw " + e, e);
        }
    }

    /** The renamer of a round: the members and the families but the refused ones, each with the name of its own. */
    private static Renamer renamerOf(ClassSpace space, Set<String> refused, boolean families) {
        Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
        requests(renamer, space, refused, families);
        return renamer;
    }

    /**
     * Asks the requests of the round: every field and every private or static method of
     * every logical member but the refused ones, and — when the families are asked — every
     * family none of whose members is refused, one name per family.
     *
     * @return how many requests were made
     */
    private static int requests(Renamer renamer, ClassSpace space, Set<String> refused, boolean families) {
        int ordinal = 0;
        Set<String> logicalMembers = new java.util.HashSet<String>();
        for (ClassNode node : space.classes()) {
            if (node.isModule()) {
                continue;
            }
            for (ClassFileEntry file : node.files()) {
                if (file.classFile().getFieldList() != null) {
                    for (annotate4j.classfile.structure.Field field : file.classFile().getFieldList()) {
                        if (field == null) {
                            continue;
                        }
                        String name = text(file, field.getNameIndex());
                        String descriptor = text(file, field.getDescriptorIndex());
                        if (name == null || descriptor == null) {
                            continue;
                        }
                        String logical = file.binaryName() + "#" + name + ":" + descriptor;
                        if ((field.getAccessFlags() & annotate4j.classfile.link.AccessFlags.ENUM) != 0
                                || refused.contains(logical) || !logicalMembers.add(logical)) {
                            continue;
                        }
                        renamer.renameField(file.binaryName(), name, descriptor, "zzrnm" + ordinal);
                        ordinal++;
                    }
                }
                if (file.classFile().getMethodList() != null) {
                    for (annotate4j.classfile.structure.Method method : file.classFile().getMethodList()) {
                        if (method == null) {
                            continue;
                        }
                        int flags = method.getAccessFlags() & 0xFFFF;
                        if ((flags & (annotate4j.classfile.link.AccessFlags.PRIVATE
                                | annotate4j.classfile.link.AccessFlags.STATIC)) == 0) {
                            continue;
                        }
                        String name = text(file, method.getNameIndex());
                        String descriptor = text(file, method.getDescriptorIndex());
                        if (name == null || descriptor == null) {
                            continue;
                        }
                        String logical = file.binaryName() + "#" + name + ":" + descriptor;
                        if (name.equals("<init>") || name.equals("<clinit>")) {
                            refused.add(logical);
                            continue;
                        }
                        if (space.linker().member(file.binaryName(), name, descriptor).status()
                                == annotate4j.classfile.link.LogicalMember.Status.DIVERGES) {
                            refused.add(logical);
                            continue;
                        }
                        if ("java/lang/Enum".equals(space.linker().supertypes(file).superclass())
                                && (name.equals("values") || name.equals("valueOf"))) {
                            refused.add(logical);
                            continue;
                        }
                        if (refused.contains(logical) || !logicalMembers.add(logical)) {
                            continue;
                        }
                        renamer.renameMethod(file.binaryName(), name, descriptor, "zzrnm" + ordinal);
                        ordinal++;
                    }
                }
            }
        }
        if (families) {
            int familyOrdinal = 0;
            for (List<annotate4j.classfile.link.MemberKey> family : renamer.families()) {
                annotate4j.classfile.link.MemberKey seed = null;
                boolean refusedFamily = false;
                for (annotate4j.classfile.link.MemberKey key : family) {
                    if (seed == null) {
                        seed = key.logical();
                    }
                    if (refused.contains(key.logical().toString())) {
                        refusedFamily = true;
                    }
                }
                if (seed == null || refusedFamily
                        || space.linker().member(seed.owner(), seed.name(), seed.descriptor()).status()
                        != annotate4j.classfile.link.LogicalMember.Status.FOUND) {
                    continue;
                }
                renamer.renameMethod(seed.owner(), seed.name(), seed.descriptor(), "zzfam" + familyOrdinal);
                familyOrdinal++;
                ordinal++;
            }
        }
        return ordinal;
    }

    /** The keys of the members the errors and the warnings of a report name, logical or physical. */
    private static Set<String> namedMembers(RenameReport report) {
        Set<String> named = new java.util.HashSet<String>();
        // the keys the messages spell: the member renamed, the family that holds it, and what the request asked for
        java.util.regex.Pattern keys = java.util.regex.Pattern.compile(
                "(?:the method|the field|the family of|the accessor) (\\S+#\\S+)");
        java.util.regex.Pattern asked = java.util.regex.Pattern.compile(
                "asked by rename(?:Method|Field)\\((\\S+), (\\S+), (\\S+) [^)]*\\)");
        for (RenameProblem problem : report.problems()) {
            if (!problem.isError() && !problem.code().equals(RenameProblem.LOOKED_UP_BY_NAME)) {
                continue;
            }
            java.util.regex.Matcher matcher = keys.matcher(problem.message());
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

    private static String text(ClassFileEntry file, short index) {
        int position = index & 0xFFFF;
        List<annotate4j.classfile.structure.constantpool.ConstantPoolItem> pool = file.classFile().getConstantPoolList();
        if (position < 1 || pool == null || position > pool.size()
                || !(pool.get(position - 1) instanceof annotate4j.classfile.structure.constantpool.Utf8Info utf8)) {
            return null;
        }
        return utf8.getBytesStr();
    }

    private static List<Corpus.CorpusFile> rename() {
        List<Corpus.Source> sources = Corpus.sources();
        List<List<Corpus.CorpusFile>> perSource = new ArrayList<List<Corpus.CorpusFile>>(Collections.nCopies(sources.size(), null));
        // a class file load always logs the injection warnings of core: one per file
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            IntStream.range(0, sources.size()).parallel().forEach(index -> perSource.set(index, rename(sources.get(index))));
        }
        List<Corpus.CorpusFile> all = new ArrayList<Corpus.CorpusFile>();
        for (List<Corpus.CorpusFile> ofSource : perSource) {
            all.addAll(ofSource);
        }
        return all;
    }

    /** Every ordinary class of one source is renamed, and the class files of the jar written are read back. */
    private static List<Corpus.CorpusFile> rename(Corpus.Source source) {
        try {
            ClassSpace space = CorpusSpaces.spaceOf(source);
            Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
            int candidates = 0;
            for (ClassNode node : space.classes()) {
                if (!node.isModule()) {
                    renamer.renameClass(node.name(), PREFIX + node.name());
                    candidates++;
                }
            }
            RenameReport report = renamer.check();
            List<String> errors = errors(report);
            Assert.assertTrue(errors.isEmpty(), source.name() + ": the renaming of its classes is refused: " + errors);
            report = renamer.apply();
            Assert.assertTrue(errors(report).isEmpty(), source.name() + ": the application is refused: " + errors(report));
            Assert.assertEquals(report.renames().stream().filter(change -> change.kind().equals(RenameChange.CLASS)).count(),
                    candidates, source.name() + ": every ordinary class is renamed");

            Path jar = Files.createTempDirectory("renamed-corpus").resolve(source.name().replaceAll("[^A-Za-z0-9._-]", "_") + ".jar");
            space.write(jar);
            List<Corpus.CorpusFile> files = new ArrayList<Corpus.CorpusFile>();
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                for (ZipEntry entry : Collections.list(zip.entries())) {
                    if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            files.add(new Corpus.CorpusFile(source.name() + " renamed", entry.getName(), in.readAllBytes()));
                        }
                    }
                }
            }
            Assert.assertEquals(files.size(), source.files().size(), source.name() + ": every class file of the source is written");
            for (Corpus.CorpusFile file : files) {
                if (!file.path().startsWith("META-INF/versions/") && !file.path().startsWith(PREFIX)
                        && !file.path().equals("module-info.class")) {
                    Assert.fail(source.name() + ": the file " + file.path() + " is not under " + PREFIX
                            + " and is no module descriptor");
                }
            }
            return files;
        } catch (Exception e) {
            throw new AssertionError(source.name() + ": the renaming of the source threw " + e, e);
        }
    }

    private static List<String> errors(RenameReport report) {
        List<String> errors = new ArrayList<String>();
        for (RenameProblem problem : report.problems()) {
            if (problem.isError()) {
                errors.add(problem.toString());
            }
        }
        return errors;
    }
}
