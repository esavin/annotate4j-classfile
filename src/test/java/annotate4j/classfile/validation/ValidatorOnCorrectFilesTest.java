package annotate4j.classfile.validation;

import annotate4j.classfile.ClassFileFixtures;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The criterion of stage 3 of the plan on the files a test can make: the validator reports
 * nothing on a correct class file of any version. The files are compiled at run time for
 * every release from 8 whose class file has something to check — annotations, generics,
 * lambdas, type annotations, records, sealed classes, a preview feature — and the module
 * declarations of the running JDK are read from its image. Every rule runs on every file;
 * one violation of any rule fails the test.
 *
 * @author Eugene Savin
 */
public class ValidatorOnCorrectFilesTest {

    /** Compiles for every release from 8 to 25; for release 8 it still has the ACC_STRICT flag. */
    private static final String SAMPLE = ""
            + "import java.lang.annotation.ElementType;\n"
            + "import java.lang.annotation.Retention;\n"
            + "import java.lang.annotation.RetentionPolicy;\n"
            + "import java.lang.annotation.Target;\n"
            + "import java.util.ArrayList;\n"
            + "import java.util.List;\n"
            + "/** A type annotation: RuntimeVisibleTypeAnnotations. */\n"
            + "@Target(ElementType.TYPE_USE) @Retention(RetentionPolicy.RUNTIME) @interface Marked { }\n"
            + "@Deprecated\n"
            + "public class Sample<T extends Comparable<T>> {\n"
            + "    public static final long BIG = 123456789012345L;\n"
            + "    public static final double RATIO = 0.25d;\n"
            + "    private final List<@Marked String> names = new ArrayList<>();\n"
            + "    private final T value;\n"
            + "    public Sample(T value) { this.value = value; }\n"
            + "    public T value() { return value; }\n"
            + "    @SafeVarargs public final void add(T... more) { for (T t : more) { names.add(String.valueOf(t)); } }\n"
            + "    public Runnable task() { return () -> { names.add(\"x\"); }; }\n"
            + "    public static strictfp double half(double x) { return x / 2; }\n"
            + "    public Comparable<Object> anonymous() { return new Comparable<Object>() {\n"
            + "        public int compareTo(Object other) { return 0; }\n"
            + "    }; }\n"
            + "    public Class<?> local() { class Local { }\n"
            + "        return Local.class; }\n"
            + "    public enum Kind { ONE, TWO }\n"
            + "    public interface View { default String name() { return \"view\"; } }\n"
            + "    public static int count(Kind kind) { int n = 0; switch (kind) { case ONE: n = 1; break; default: n = 2; } return n; }\n"
            + "    public static void main(String[] args) throws IllegalStateException { System.out.println(new Sample<String>(\"x\").task()); }\n"
            + "    static { assert Sample.class != null; }\n"
            + "}\n";

    private static final String POINT = "public record Point(int x, int y) implements Comparable<Point> {\n"
            + "    public int compareTo(Point other) { return Integer.compare(x, other.x); }\n"
            + "}\n";

    private static final Map<String, String> SHAPES = Map.of("Sealed.java", ""
            + "sealed interface Shape permits Circle, Square { }\n"
            + "record Circle(double r) implements Shape { }\n"
            + "record Square(double s) implements Shape { }\n");

    private static final List<byte[]> correct = new ArrayList<byte[]>();
    private static final List<String> versions = new ArrayList<String>();

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        // javac of a release compiles for the releases up to its own
        int own = Runtime.version().feature();
        for (int release : new int[]{8, 11, 17, 21, 25}) {
            if (release <= own) {
                collect("release " + release, ClassFileFixtures.compileDirectory(Map.of("Sample.java", SAMPLE), "--release", Integer.toString(release)));
            }
        }
        collect("release 16", ClassFileFixtures.compileDirectory(Map.of("Point.java", POINT), "--release", "16"));
        collect("release 17", ClassFileFixtures.compileDirectory(SHAPES, "--release", "17"));
        Assert.assertTrue(versions.contains("52.0") && versions.contains("55.0") && versions.contains("61.0") && versions.contains("60.0"),
                "the files cover the releases with new constants and attributes: " + versions);
        if (own >= 25) {
            Assert.assertTrue(versions.contains("69.0"), "Java 25: " + versions);
        }
    }

    @Test
    public void testTheValidatorReportsNothingOnAClassFileCompiledForARelease() throws Exception {
        Assert.assertTrue(correct.size() >= 20, "the nested, anonymous and local classes are validated too: " + correct.size());
        RuleBasedClassFileValidator validator = new RuleBasedClassFileValidator();
        List<String> ids = validator.rules().stream().map(ValidationRule::id).toList();
        Assert.assertTrue(ids.containsAll(List.of("V-01", "V-02", "V-03", "V-04", "V-09", "V-13", "V-14")),
                "the default validator has the rules of plan tasks 3.3 and 3.4: " + ids);
        for (byte[] classFile : correct) {
            Assert.assertEquals(validator.validate(ClassFileFixtures.load(classFile)), List.of(),
                    "no violation on a correct class file of version " + version(classFile));
        }
    }

    @Test
    public void testTheValidatorReportsNothingOnAPreviewClassFileOfTheRunningJdk() throws Exception {
        int feature = Runtime.version().feature();
        if (feature < 21 || feature + 44 > 69) {
            return;     // the preview features the source below uses exist in Java 21 through 25
        }
        String source = feature >= 23
                ? "public class Previewed { public static String describe(Object o) { if (o instanceof int i) { return \"int \" + i; } return \"other\"; } }\n"
                : "public class Previewed { public static String describe(Object o) { int i = 1; return \"int \\{i}\"; } }\n";
        byte[] preview = ClassFileFixtures.compile("Previewed", source, "--release", Integer.toString(feature), "--enable-preview");
        Assert.assertEquals(version(preview), (feature + 44) + ".65535", "a preview feature makes the file <major>.65535");
        Assert.assertEquals(ClassFileFixtures.validate(preview), List.of(), "no violation on the preview class file of the running JDK");
    }

    @Test
    public void testTheValidatorReportsNothingOnAModuleDeclaration() throws Exception {
        // every module-info.class of the image of the running JDK: the Module attribute, CONSTANT_Module_info and
        // CONSTANT_Package_info with ACC_MODULE, and attributes the specification does not define (ModuleTarget)
        FileSystem jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
        int checked = 0;
        try (DirectoryStream<Path> modules = Files.newDirectoryStream(jrt.getPath("/modules"))) {
            for (Path module : modules) {
                Path moduleInfo = module.resolve("module-info.class");
                if (!Files.isRegularFile(moduleInfo)) {
                    continue;
                }
                byte[] bytes = Files.readAllBytes(moduleInfo);
                Assert.assertEquals(ClassFileFixtures.validate(bytes), List.of(), "no violation on " + moduleInfo);
                checked++;
            }
        }
        Assert.assertTrue(checked > 50, "the image is expected to carry dozens of modules, found " + checked);
    }

    private static void collect(String label, Path classes) throws IOException {
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (file.toString().endsWith(".class")) {
                    byte[] bytes = Files.readAllBytes(file);
                    correct.add(bytes);
                    String version = version(bytes);
                    versions.add(version);
                    Assert.assertTrue(version.endsWith(".0"), label + " produces a final class file, not " + version);
                }
            }
        }
    }

    private static String version(byte[] classFile) {
        return ClassFileFixtures.u2(classFile, ClassFileFixtures.VERSION_OFFSET + 2) + "." + ClassFileFixtures.u2(classFile, ClassFileFixtures.VERSION_OFFSET);
    }
}
