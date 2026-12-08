package annotate4j.classfile.tests.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.rename.RenameChange;
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.tests.corpus.LoaderWarnings;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The program of the renaming (plan task 5.7): the sources of
 * {@code src/test/resources/rename} — inheritance, interfaces, nested, inner, local and
 * anonymous classes, generics, lambdas, annotations read at run time with the class
 * literals of a class, of an array and of {@code void}, an enumeration, an exception,
 * array constants, a class looked up by its name from a string constant, a string
 * constant that shares its entry of the constant pool with the name of a class, and from
 * release 17 on records — are compiled when the test runs for the releases 8, 11, 17 and
 * 21; after every class of the program is renamed into another package {@code App.run()}
 * in a loader of its own returns the same string as before the renaming. Without
 * {@code adaptClassStrings(true)} the program says that it could not find its own class
 * by the name the constant spells, and that the constant which shares its entry with
 * the name of the annotation no longer says that name: the lookups by name are what the
 * option is for, and the shared entry keeps its text.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RenameProgramTest {

    private static final String ROOT = "/rename/";
    private static final List<String> BASE = List.of("rename/App.java", "rename/Marker.java");
    private static final List<String> RECORDS = List.of("rename/records/Records.java");

    @DataProvider(name = "releases")
    public Object[][] releases() {
        return new Object[][]{{8}, {11}, {17}, {21}};
    }

    @Test(dataProvider = "releases")
    public void testTheProgramSaysTheSameAfterEveryClassIsRenamed(int release) throws Exception {
        Map<String, String> sources = sources(BASE, "base");
        if (hasRecords(release)) {
            sources.putAll(sources(RECORDS, "records"));
        }
        Path classes = ClassFileFixtures.compileDirectory(sources, "--release", Integer.toString(release));
        String before = run(classes, "rename/App");
        // the shape of the program's string: what the classes say before anything is renamed
        Assert.assertTrue(before.startsWith("circle(" + Math.PI * 4 + ");9.0;18.0;[circle(" + Math.PI * 4 + ")];nested;seed;local;")
                && before.contains(";boxed;42;2.5;5;4;16;ran;app:App:[4, 5];Circle;void;param:Square;true;RED:g:1:2;boom;finally;"
                        + "Circle;true;int[][];0;true;App;"), before);
        Assert.assertTrue(hasRecords(release)
                ? before.endsWith("App;record Point[x=1, label=one] true true 4 2 one held Record") : before.endsWith("App;no records"),
                before);

        Path jar = JarFixtures.jar().addAll(JarFixtures.classFiles(classes))
                .write(Files.createTempDirectory("rename-program").resolve("program.jar"));
        ClassSpace space = load(jar);
        int classFiles = space.entries().size();

        Renamer renamer = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true));
        renamer.renamePackage("rename", "moved");
        RenameReport report = renamer.apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(report.renames().stream().filter(change -> change.kind().equals(RenameChange.CLASS)).count(), classFiles,
                "every class of the program is renamed, the nested and the anonymous ones among them");
        Assert.assertNull(space.node("rename/App"));
        Assert.assertNotNull(space.node("moved/App"));
        Path out = Files.createTempDirectory("rename-program").resolve("renamed.jar");
        space.write(out);

        String after = run(out, "moved.App");
        Assert.assertEquals(after, before);
    }

    @Test(dataProvider = "releases")
    public void testWithoutTheOptionTheProgramDoesNotFindItsClassesByNameAndTheSharedEntryKeepsItsText(int release)
            throws Exception {
        Map<String, String> sources = sources(BASE, "base");
        if (hasRecords(release)) {
            sources.putAll(sources(RECORDS, "records"));
        }
        Path classes = ClassFileFixtures.compileDirectory(sources, "--release", Integer.toString(release));
        String before = run(classes, "rename/App");
        Path jar = JarFixtures.jar().addAll(JarFixtures.classFiles(classes))
                .write(Files.createTempDirectory("rename-program").resolve("program.jar"));

        ClassSpace space = load(jar);
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renamePackage("rename", "moved").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertTrue(report.problems().stream().anyMatch(problem -> problem.code().equals("W-STRING-OLD-NAME")),
                "the two constants that name a class are reported: " + report.problems());
        Path out = Files.createTempDirectory("rename-program").resolve("renamed.jar");
        space.write(out);

        String without = run(out, "moved.App");
        Assert.assertNotEquals(without, before, "the lookups by name do not find the classes under the old names");
        Assert.assertTrue(without.contains(";int[][];0;false;no own class;"), without);
        Assert.assertTrue(without.endsWith("no records"), without);
    }

    /** Records exist since release 17. */
    private static boolean hasRecords(int release) {
        return release >= 17;
    }

    private static Map<String, String> sources(List<String> files, String set) throws Exception {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (String file : files) {
            try (InputStream in = RenameProgramTest.class.getResourceAsStream(ROOT + set + "/" + file)) {
                Assert.assertNotNull(in, "the source " + ROOT + set + "/" + file + " is not on the class path");
                sources.put(file, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return sources;
    }

    private static ClassSpace load(Path jar) throws Exception {
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            return ClassSpace.load(jar);
        }
    }

    /** Runs {@code run()} of the class in a loader over a directory or a jar with the platform as its parent. */
    private static String run(Path root, String className) throws Exception {
        try (java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[]{root.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            Class<?> program = Class.forName(className.replace('/', '.'), true, loader);
            try {
                return String.valueOf(program.getMethod("run").invoke(null));
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw new AssertionError("the program threw " + e.getCause(), e.getCause());
            }
        }
    }
}
