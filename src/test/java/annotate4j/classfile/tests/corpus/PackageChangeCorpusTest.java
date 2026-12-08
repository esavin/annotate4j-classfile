package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Path;

/**
 * The change of a package over the artifact the plan names for it (plan task 5.4, item
 * (ж) of the stage file): commons-lang3 3.4. One class of the package
 * {@code org.apache.commons.lang3} that uses classes with default access of its package
 * can not move away on its own — the mechanism refuses it with {@code E-ACCESS-BROKEN}
 * at every reference that would lose its access —; the whole package, with its
 * subpackages, moves without an error.
 *
 * @author Eugene Savin
 */
public class PackageChangeCorpusTest {

    @Test(dependsOnMethods = "annotate4j.classfile.rename.PackageChangeTest.testAClassWithDefaultAccessThatMovesAwayIsNotAccessibleFromThePackageItLeaves")
    public void testOneClassOfCommonsLang3DoesNotMoveAwayAndTheWholePackageDoes() throws Exception {
        Path jar;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            jar = Corpus.artifacts().get("commons-lang3-3.4");
        }
        ClassSpace space;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            space = ClassSpace.load(jar);
        }
        Assert.assertEquals(space.classes().size(), 224, "the 224 classes of the base files of commons-lang3 3.4");

        // the class alone: its nested classes with default access stay in the package
        RenameReport one = new Renamer(space, RenameOptions.defaults())
                .renameClass("org/apache/commons/lang3/StringEscapeUtils", "moved/StringEscapeUtils").check();
        Assert.assertFalse(one.problems().isEmpty(), "the class can not move on its own");
        for (RenameProblem problem : one.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.location().startsWith("org/apache/commons/lang3/StringEscapeUtils@"), problem.location());
        }
        Assert.assertTrue(one.problems().stream().anyMatch(problem -> problem.message().contains("CsvEscaper")), one.problems().toString());
        Assert.assertNotNull(space.node("org/apache/commons/lang3/StringEscapeUtils"), "check() changes nothing");

        // the whole package with its subpackages
        RenameReport all = new Renamer(space, RenameOptions.defaults()).renamePackage("org/apache/commons/lang3", "p").check();
        Assert.assertFalse(all.hasErrors(), all.problems().stream().filter(annotate4j.classfile.rename.RenameProblem::isError)
                .limit(5).toList().toString());
        Assert.assertEquals(all.renames().size(), 224, "every class of the package and of the packages below it");
        Assert.assertTrue(all.renames().stream().allMatch(change -> change.newKey().startsWith("p/")), all.renames().toString());
    }
}
