package annotate4j.classfile.tests.corpus;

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
