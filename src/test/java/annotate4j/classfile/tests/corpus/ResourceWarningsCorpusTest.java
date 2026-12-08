package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.rename.RenameChange;
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.List;

/**
 * The warnings of a renaming over the artifacts the plan names for them (plan task
 * 5.6, items (e) and (g) of the stage file): the resources of jackson-core 2.18.3 — a
 * service file whose name and content name a class, and the package directives of its
 * multi-release module descriptor — and of kotlin-stdlib 1.0.7 — the module file of
 * Kotlin that lists the classes of every package, and the strings of
 * {@code @kotlin.Metadata} that name classes. Everything is reported and nothing is
 * rewritten; the strings of the metadata are never adapted.
 *
 * @author Eugene Savin
 */
public class ResourceWarningsCorpusTest {

    @Test(dependsOnMethods = "annotate4j.classfile.rename.WarningsTest.testAServiceFileIsReportedForItsNameAndForItsContentAndLeftAsItIs")
    public void testTheResourcesOfJacksonCoreAndKotlinStdlibAreReportedAndNotRewritten() throws Exception {
        ClassSpace jackson = load("jackson-core-2.18.3");
        RenameReport core = prefix(jackson, RenameOptions.defaults().adaptClassStrings(true)).apply();
        Assert.assertFalse(core.hasErrors(), errors(core));
        // the service file names its service, which is its own provider
        List<RenameProblem> services = core.problems(RenameProblem.SERVICE_FILE);
        Assert.assertEquals(services.size(), 2, core.problems().toString());
        for (RenameProblem problem : services) {
            Assert.assertEquals(problem.location(), "META-INF/services/com.fasterxml.jackson.core.JsonFactory", problem.toString());
            // the service as the mechanism names it, the provider as the file spells it
            Assert.assertTrue(problem.message().contains("com/fasterxml/jackson/core/JsonFactory")
                    || problem.message().contains("com.fasterxml.jackson.core.JsonFactory"), problem.toString());
        }
        Assert.assertTrue(services.get(0).message().contains("the name of the file"), services.get(0).toString());
        Assert.assertTrue(services.get(1).message().contains("the provider"), services.get(1).toString());
        // every package the descriptor of version 9 exports is left by its classes
        List<RenameProblem> directives = core.problems(RenameProblem.MODULE_DESCRIPTOR);
        Assert.assertEquals(directives.size(), 12, core.problems().toString());
        for (RenameProblem problem : directives) {
            Assert.assertTrue(problem.location().startsWith("com.fasterxml.jackson.core@9"), problem.toString());
            Assert.assertTrue(problem.message().contains("com/fasterxml/jackson/core"), problem.toString());
        }
        // the manifest names packages and a module, no class
        Assert.assertTrue(core.problems(RenameProblem.MANIFEST_MAIN_CLASS).isEmpty(), core.problems().toString());
        Assert.assertTrue(core.problems(RenameProblem.MANIFEST_REFERENCE).isEmpty(), core.problems().toString());
        Assert.assertTrue(core.problems(RenameProblem.RESOURCE_OLD_NAME).isEmpty(), core.problems().toString());
        Assert.assertTrue(core.problems(RenameProblem.MR_MANIFEST).isEmpty(), "the manifest says Multi-Release: true");
        // the classes the descriptor uses and provides follow their classes
        Assert.assertNotNull(jackson.node("renamed/com/fasterxml/jackson/core/JsonFactory"));

        ClassSpace kotlin = load("kotlin-stdlib-1.0.7");
        RenameReport stdlib = prefix(kotlin, RenameOptions.defaults().adaptClassStrings(true)).apply();
        Assert.assertFalse(stdlib.hasErrors(), errors(stdlib));
        // the module file of Kotlin lists every class as a package and a simple name
        List<RenameProblem> module = stdlib.problems(RenameProblem.RESOURCE_OLD_NAME);
        Assert.assertEquals(module.size(), 1, module.toString());
        Assert.assertEquals(module.get(0).location(), "META-INF/kotlin-stdlib.kotlin_module");
        Assert.assertTrue(module.get(0).message().contains("kotlin/collections/CollectionsKt"), module.get(0).toString());
        Assert.assertTrue(module.get(0).message().contains("kotlin/LazyKt"), module.get(0).toString());
        // the strings of @kotlin.Metadata name classes: they are reported, and never adapted
        List<RenameProblem> metadata = stdlib.problems(RenameProblem.STRING_OLD_NAME);
        Assert.assertTrue(metadata.size() > 100, metadata.toString());
        Assert.assertTrue(metadata.stream().allMatch(problem -> problem.location().contains("attribute «RuntimeVisibleAnnotations»")),
                metadata.get(0).toString());
        Assert.assertTrue(metadata.stream().anyMatch(problem -> problem.message().contains("kotlin/ExceptionsKt__ExceptionsKt")),
                metadata.toString());
        Assert.assertTrue(stdlib.renames().stream().noneMatch(change -> change.kind().equals(RenameChange.STRING)),
                "nothing is adapted in kotlin-stdlib: " + stdlib.renames().stream().filter(change -> change.kind().equals(RenameChange.STRING)).toList());
        Assert.assertTrue(stdlib.problems(RenameProblem.SERVICE_FILE).isEmpty(), stdlib.problems().toString());
    }

    private static ClassSpace load(String artifact) throws Exception {
        Path jar;
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            jar = Corpus.artifacts().get(artifact);
        }
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(jar);
        }
    }

    /** Asks that every class of the space is renamed behind the prefix {@code renamed/}. */
    private static Renamer prefix(ClassSpace space, RenameOptions options) {
        Renamer renamer = new Renamer(space, options);
        for (ClassNode node : space.classes()) {
            if (!node.isModule()) {
                renamer.renameClass(node.name(), "renamed/" + node.name());
            }
        }
        return renamer;
    }

    private static String errors(RenameReport report) {
        return report.problems().stream().filter(RenameProblem::isError).limit(5).toList().toString();
    }
}
