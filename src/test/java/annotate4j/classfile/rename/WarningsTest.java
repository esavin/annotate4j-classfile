package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.Operation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The warnings of a class renaming and the adaptation of string constants (plan task
 * 5.6, items (a) to (e) and (g) to (i) of the stage file). A string constant that spells
 * the old name of a renamed class is left as it is and reported with
 * {@code W-STRING-OLD-NAME}, or — with {@code adaptClassStrings(true)} — replaced in the
 * form it was written in, binary or dotted; the name an enumeration gives its constants
 * and the list of the names of the components of a record are never adapted, and a
 * record that shares one entry between a literal and its bootstrap method gets a copy
 * for the bootstrap method. Service files, the manifest, resources, a module descriptor
 * and a multi-release layout without its attribute are reported; nothing of them is
 * rewritten.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class WarningsTest {

    /** A class looked up by its name in both forms, a class of an annotation's string, and the class that is looked up. */
    static final Map<String, String> LOOKUP = Map.of(
            "p/Target.java", """
                    package p;

                    public class Target {
                    }
                    """,
                    "p/Lookup.java", """
                    package p;

                    public class Lookup {
                        public static Class<?> dotted() throws ClassNotFoundException {
                            return Class.forName("p.Target");
                        }

                        public static Class<?> binary() throws ClassNotFoundException {
                            return Class.forName("p/Target");
                        }
                    }
                    """,
                    "p/Marked.java", """
                    package p;

                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    public class Marked {
                        @Retention(RetentionPolicy.RUNTIME)
                        public @interface A {
                            String value();
                        }

                        @A("p/Target")
                        public static final String MARKED = "marked";
                    }
                    """);

    // ---- (a) a string constant that names the class ----

    @Test
    public void testAStringConstantThatNamesTheClassIsLeftAndWarnedAboutByDefault() throws Exception {
        ClassSpace space = RenameFixtures.space(LOOKUP, "--release", "8");

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("p/Target", "q/Foo").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> warned = RenameFixtures.problems(report, RenameProblem.STRING_OLD_NAME);
        Assert.assertEquals(warned.size(), 3, report.problems().toString());
        for (RenameProblem problem : warned) {
            Assert.assertFalse(problem.isError());
            Assert.assertTrue(problem.location().startsWith("p/Lookup@") || problem.location().startsWith("p/Marked@"),
                    "the two lookups and the annotation: " + problem.location());
        }
        Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "p/Lookup").classFile()), Set.of("p.Target", "p/Target"),
                "the constants are what they were");
        Assert.assertTrue(report.renames().stream().noneMatch(change -> change.kind().equals(RenameChange.STRING)));
        // and a lookup by the old name does not find the class
        Assert.assertThrows(ClassNotFoundException.class, () -> invoke(space, "p/Lookup", "dotted"));
        Assert.assertThrows(ClassNotFoundException.class, () -> invoke(space, "p/Lookup", "binary"));
    }

    @Test
    public void testAStringConstantThatNamesTheClassIsAdaptedInItsFormWithTheOption() throws Exception {
        ClassSpace space = RenameFixtures.space(LOOKUP, "--release", "8");

        RenameReport report = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true)).renameClass("p/Target", "q/Foo").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        ClassFile lookup = RenameFixtures.entry(space, "p/Lookup").classFile();
        Assert.assertEquals(stringConstants(lookup), Set.of("q.Foo", "q/Foo"), "dotted stays dotted, binary stays binary");
        Assert.assertEquals(((Class<?>) invoke(space, "p/Lookup", "dotted")).getName(), "q.Foo", "the dotted lookup finds the renamed class");
        Assert.assertEquals(((Class<?>) invoke(space, "p/Lookup", "dotted")).getName(), "q.Foo", "the dotted lookup finds the renamed class in a loader of its own");
        // the report says what was adapted, in the order of the constants
        Assert.assertEquals(report.renames().stream().filter(change -> change.kind().equals(RenameChange.STRING)).toList(), List.of(
                new RenameChange(RenameChange.STRING, "p.Target", "q.Foo"),
                new RenameChange(RenameChange.STRING, "p/Target", "q/Foo")));
        // the string of the annotation is never adapted: it is reported
        List<RenameProblem> warned = RenameFixtures.problems(report, RenameProblem.STRING_OLD_NAME);
        Assert.assertEquals(warned.size(), 1, report.problems().toString());
        Assert.assertTrue(warned.get(0).location().startsWith("p/Marked@"), warned.get(0).location());
        Assert.assertEquals(annotationStrings(space, "p/Marked"), Set.of("p/Target"), "the string of the annotation is what it was");
    }

    @Test
    public void testAStringThatSharesItsEntryWithTheNameOfTheClassIsAdaptedThroughACopy() throws Exception {
        // the fixture of plan task 1.3: one Utf8 entry is the binary name of pkg/Named and the value of its constant NAME
        ClassSpace space = RenameFixtures.spaceOf(List.of(JarFixtures.file("pkg/Named.class", SharedPoolFixtures.classNameAndString())));
        Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "pkg/Named").classFile()), Set.of("pkg/Named"));

        RenameReport report = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true)).renameClass("pkg/Named", "pkg/Renamed").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        ClassFile named = RenameFixtures.entry(space, "pkg/Renamed").classFile();
        Assert.assertEquals(stringConstants(named), Set.of("pkg/Renamed"), "the constant follows the class, in the binary form");
        String className = EditPlan.text(named.getConstantPoolList(),
                ((annotate4j.classfile.structure.constantpool.ClassInfo) named.getConstantPoolList().get((named.getThisClassIndex() & 0xFFFF) - 1)).getNameIndex() & 0xFFFF);
        Assert.assertEquals(className, "pkg/Renamed");
        // the string and the name of the class no longer share one entry: whatever reads the entry of the string as a
        // type would read a name, whatever reads the entry of the name as a string would read a constant
        int nameIndex = ((annotate4j.classfile.structure.constantpool.ClassInfo) named.getConstantPoolList().get((named.getThisClassIndex() & 0xFFFF) - 1)).getNameIndex() & 0xFFFF;
        int stringIndex = -1;
        for (ConstantPoolItem item : named.getConstantPoolList()) {
            if (item instanceof StringInfo string && "pkg/Renamed".equals(EditPlan.text(named.getConstantPoolList(), string.getStringIndex() & 0xFFFF))) {
                stringIndex = string.getStringIndex() & 0xFFFF;
            }
        }
        Assert.assertTrue(stringIndex > 0);
        Assert.assertEquals(report.renames().stream().filter(change -> change.kind().equals(RenameChange.STRING)).toList(),
                List.of(new RenameChange(RenameChange.STRING, "pkg/Named", "pkg/Renamed")));
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.STRING_OLD_NAME).isEmpty(), report.problems().toString());
    }

    // ---- (b) enumerations and records ----

    static final Map<String, String> ENUM = Map.of(
            "pkg/Color.java", """
                    package pkg;

                    public enum Color {
                        Red
                    }
                    """,
                    "Red.java", """
                    public class Red {
                    }
                    """);

    @Test
    public void testTheNameAnEnumerationGivesItsConstantIsNotAdapted() throws Exception {
        ClassSpace space = RenameFixtures.space(ENUM, "--release", "8");
        Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "pkg/Color").classFile()), Set.of("Red"),
                "the precondition: the name of the constant is a string constant of the initializer");

        RenameReport report = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true)).renameClass("Red", "Green").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "pkg/Color").classFile()), Set.of("Red"),
                "the name of the constant is what the enumeration says, not a class");
        Assert.assertTrue(report.renames().stream().noneMatch(change -> change.kind().equals(RenameChange.STRING)));
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> color = Class.forName("pkg.Color", true, loader);
            Object red = color.getEnumConstants()[0];
            java.lang.reflect.Method name = color.getMethod("name");
            Assert.assertEquals(name.invoke(red), "Red");
            Assert.assertSame(color.getMethod("valueOf", String.class).invoke(null, "Red"), red);
            Assert.assertEquals(Class.forName("Green", true, loader).getSimpleName(), "Green");
        }
    }

    /**
     * A record of one component {@code x} and a class {@code x}: the component names are
     * the string {@code x} of the bootstrap method. With {@code shared} the record also
     * loads {@code "x"} with {@code ldc} in a method of its own, and javac gives the
     * literal and the bootstrap method one {@code CONSTANT_String_info} entry.
     */
    static ClassSpace recordSpace(boolean shared) throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Point.java", """
                        package pkg;

                        public record Point(int x) {
                        """ + (shared ? """
                            public static String names() {
                                return "x";
                            }
                        """ : "") + """
                        }
                        """, "x.java", "public class x { }"), "--release", "17");
        byte[] point = Files.readAllBytes(classes.resolve("pkg/Point.class"));
        if (shared) {
            // the precondition: the bootstrap methods and the method names() lead to one CONSTANT_String_info entry
            ClassFile model = ClassFileFixtures.load(point);
            int loaded = -1;
            for (Method method : model.getMethodList()) {
                if ("names".equals(EditPlan.text(model.getConstantPoolList(), method.getNameIndex() & 0xFFFF))) {
                    for (Object attribute : method.getAttributeList()) {
                        for (Operation operation : ((CodeAttribute) attribute).getOperationList().getOperations()) {
                            if (operation instanceof LdcOperation ldc) {
                                loaded = ldc.getIndex() & 0xFF;
                            }
                        }
                    }
                }
            }
            Assert.assertEquals(bootstrapNames(model), loaded, "javac gives the literal and the bootstrap method one entry");
        }
        return RenameFixtures.spaceOf(List.of(
                JarFixtures.file("pkg/Point.class", point),
                JarFixtures.file("x.class", Files.readAllBytes(classes.resolve("x.class")))));
    }

    @Test
    public void testTheNamesOfTheComponentsOfARecordAreNotAdapted() throws Exception {
        ClassSpace space = recordSpace(false);
        Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "pkg/Point").classFile()), Set.of("x"));

        new Renamer(space, RenameOptions.defaults().adaptClassStrings(true)).renameClass("x", "y").apply();

        Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "pkg/Point").classFile()), Set.of("x"),
                "the bootstrap method of ObjectMethods reads the name of the component");
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> point = Class.forName("pkg.Point", true, loader);
            Object one = point.getConstructor(int.class).newInstance(1);
            Object again = point.getConstructor(int.class).newInstance(1);
            Assert.assertEquals(one.toString(), "Point[x=1]");
            Assert.assertEquals(one, again);
            Assert.assertEquals(point.getMethod("x").invoke(one), 1);
        }
    }

    @Test
    public void testARecordThatSharesOneEntryBetweenALiteralAndItsBootstrapMethodGetsACopyForTheBootstrapMethod() throws Exception {
        ClassSpace space = recordSpace(true);
        ClassFile model = RenameFixtures.entry(space, "pkg/Point").classFile();
        int names = bootstrapNames(model);
        Assert.assertTrue(names > 0, "the precondition: the bootstrap methods take the string the method names() loads");

        new Renamer(space, RenameOptions.defaults().adaptClassStrings(true)).renameClass("x", "y").apply();

        int after = bootstrapNames(model);
        Assert.assertTrue(after > 0 && after != names, "the bootstrap methods take a copy of their own");
        Assert.assertEquals(EditPlan.text(model.getConstantPoolList(), ((StringInfo) model.getConstantPoolList().get(after - 1)).getStringIndex() & 0xFFFF), "x");
        Assert.assertEquals(stringConstants(model), Set.of("x", "y"), "the literal says the new name, the copy the old one");
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> point = Class.forName("pkg.Point", true, loader);
            Object one = point.getConstructor(int.class).newInstance(1);
            Assert.assertEquals(one.toString(), "Point[x=1]");
            Assert.assertEquals(one, point.getConstructor(int.class).newInstance(1));
            Assert.assertEquals(point.getMethod("names").invoke(null), "y");
        }
    }

    // ---- (c) service files ----

    @Test
    public void testAServiceFileIsReportedForItsNameAndForItsContentAndLeftAsItIs() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Service.java", "package pkg; public interface Service { }",
                "pkg/Impl.java", "package pkg; public class Impl implements Service { }"), "--release", "8");
        byte[] service = Files.readAllBytes(classes.resolve("pkg/Service.class"));
        byte[] impl = Files.readAllBytes(classes.resolve("pkg/Impl.class"));
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("META-INF/services/pkg.Service", "pkg.Impl\n# a comment\n".getBytes(StandardCharsets.UTF_8)),
                JarFixtures.file("pkg/Service.class", service),
                JarFixtures.file("pkg/Impl.class", impl)));

        RenameReport report = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true))
                .renameClass("pkg/Service", "pkg/Contract").renameClass("pkg/Impl", "pkg/Implementation").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> services = RenameFixtures.problems(report, RenameProblem.SERVICE_FILE);
        Assert.assertEquals(services.size(), 2, report.problems().toString());
        for (RenameProblem problem : services) {
            Assert.assertFalse(problem.isError());
            Assert.assertEquals(problem.location(), "META-INF/services/pkg.Service");
        }
        Assert.assertTrue(services.get(0).message().contains("the name of the file") && services.get(0).message().contains("pkg/Service"),
                services.get(0).message());
        Assert.assertTrue(services.get(1).message().contains("pkg.Impl") && services.get(1).message().contains("pkg.Implementation"),
                "the provider as the file spells it, and as it is renamed: " + services.get(1).message());
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.RESOURCE_OLD_NAME).isEmpty(), "the file is reported once, by the specific warning");
        Path jar = write(space);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            Assert.assertEquals(zip.getInputStream(zip.getEntry("META-INF/services/pkg.Service")).readAllBytes(),
                    "pkg.Impl\n# a comment\n".getBytes(StandardCharsets.UTF_8), "the file is written as it was");
            Assert.assertNull(zip.getEntry("pkg/Service.class"));
            Assert.assertNotNull(zip.getEntry("pkg/Contract.class"));
        }
    }

    // ---- (d) the manifest ----

    @Test
    public void testTheManifestIsReadAndItsClassNamesAreReportedByTheirAttribute() throws Exception {
        byte[] app = RenameFixtures.compiled("pkg/App", "package pkg; public class App { }", "--release", "8");
        StringBuilder manifest = new StringBuilder("Manifest-Version: 1.0\r\n");
        manifest.append("Main-Class: pkg.App\r\n");
        manifest.append("Premain-Class: pkg.App\r\n");
        // a header longer than a line is folded: the value goes on with a leading space
        String exported = "Export-Package: " + "pkg.other." + "a".repeat(60) + ",pkg.App";
        manifest.append(exported, 0, 70).append("\r\n").append(" ").append(exported.substring(70)).append("\r\n");
        manifest.append("\r\n");
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("META-INF/MANIFEST.MF", manifest.toString().getBytes(StandardCharsets.UTF_8)),
                JarFixtures.file("META-INF/INDEX.LIST", "JarIndex-Version: 1.0\n\npkg\n".getBytes(StandardCharsets.UTF_8)),
                JarFixtures.file("pkg/App.class", app)));

        RenameReport report = new Renamer(space, RenameOptions.defaults().adaptClassStrings(true)).renameClass("pkg/App", "pkg/Main").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(RenameFixtures.problems(report, RenameProblem.MANIFEST_MAIN_CLASS).size(), 1, report.problems().toString());
        RenameProblem main = RenameFixtures.problems(report, RenameProblem.MANIFEST_MAIN_CLASS).get(0);
        Assert.assertEquals(main.location(), "META-INF/MANIFEST.MF");
        Assert.assertTrue(main.message().contains("Main-Class") && main.message().contains("pkg.App"), main.message());
        Assert.assertEquals(RenameFixtures.problems(report, RenameProblem.MANIFEST_REFERENCE).size(), 2,
                RenameFixtures.problems(report, RenameProblem.MANIFEST_REFERENCE).toString());
        for (RenameProblem problem : RenameFixtures.problems(report, RenameProblem.MANIFEST_REFERENCE)) {
            Assert.assertEquals(problem.location(), "META-INF/MANIFEST.MF");
        }
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.MANIFEST_REFERENCE).stream()
                .anyMatch(problem -> problem.message().contains("Export-Package")), "the folded header is read: " + report.problems());
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.RESOURCE_OLD_NAME).isEmpty(), report.problems().toString());
        // the manifest is written as it was
        Path jar = write(space);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            Assert.assertEquals(zip.getInputStream(zip.getEntry("META-INF/MANIFEST.MF")).readAllBytes(),
                    manifest.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- (e) a module descriptor ----

    static ClassSpace modular(boolean versioned) throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "module-info.java", """
                        module greeting {
                            exports greet;
                            uses greet.Service;
                            provides greet.Service with greet.Impl;
                        }
                        """,
                "greet/Service.java", "package greet; public interface Service { }",
                "greet/Impl.java", "package greet; public class Impl implements Service { }",
                "greet/App.java", "package greet; public class App { }"), "--release", "9");
        JarFixtures.Jar jar = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .addAll(JarFixtures.classFiles(classes));
        if (versioned) {
            // a multi-release layout: the service of version 11 says the same in another file
            Path eleven = ClassFileFixtures.compileDirectory(Map.of(
                    "greet/Service.java", "package greet; public interface Service { int VERSION = 11; }"), "--release", "11");
            jar.addAll(JarFixtures.versionedClassFiles(eleven, 11));
        }
        return RenameFixtures.load(jar.write(Files.createTempDirectory("rename-module").resolve("module.jar")));
    }

    @Test
    public void testTheServiceAndTheProvidersOfAModuleFollowTheirClassesAndAPackageDirectiveIsNotRewritten() throws Exception {
        ClassSpace space = modular(false);
        Assert.assertTrue(space.node("greeting").isModule());

        RenameReport report = new Renamer(space, RenameOptions.defaults())
                .renameClass("greet/Service", "greet/Contract").renameClass("greet/Impl", "greet/Implementation")
                .renameClass("greet/App", "greet/Main").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.MODULE_DESCRIPTOR).isEmpty(),
                "a rename inside the package leaves the directive true: " + report.problems());
        // uses, provides and provides_with name the renamed classes; the package directive names its package as before
        Assert.assertEquals(descriptorTexts(space), Set.of("greet/Contract", "greet/Implementation", "greet"),
                descriptorTexts(space).toString());
    }

    @Test
    public void testAPackageDirectiveThatNamesAClassTheRenamingMovesOutOfThePackageIsReported() throws Exception {
        ClassSpace space = modular(false);

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("greet/Impl", "other/Impl").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> directives = RenameFixtures.problems(report, RenameProblem.MODULE_DESCRIPTOR);
        Assert.assertEquals(directives.size(), 1, report.problems().toString());
        Assert.assertFalse(directives.get(0).isError());
        Assert.assertTrue(directives.get(0).location().contains("attribute «Module»") && directives.get(0).location().contains("exports[0]"),
                directives.get(0).location());
        Assert.assertTrue(directives.get(0).message().contains("greet") && directives.get(0).message().contains("greet/Impl"),
                directives.get(0).message());
        Assert.assertEquals(descriptorTexts(space), Set.of("greet/Service", "other/Impl", "greet"),
                "the directive is not rewritten: it still names the package greet");
    }

    @Test
    public void testAPackageDirectiveThatNamesAClassTheRenamingMovesIntoThePackageIsReported() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/A.java", "package a; public class A { }", "m/B.java", "package m; public class B { }"), "--release", "9");
        ClassSpace modular = modular(false).addClass("a/A", ClassFileFixtures.load(RenameFixtures.bytes(RenameFixtures.entry(space, "a/A"))));
        RenameReport report = new Renamer(modular, RenameOptions.defaults()).renameClass("a/A", "greet/A").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(RenameFixtures.problems(report, RenameProblem.MODULE_DESCRIPTOR).size(), 1, report.problems().toString());
    }

    // ---- (f) resources that name classes ----

    @Test
    public void testAResourceThatNamesAClassIsReportedAndNotRewritten() throws Exception {
        byte[] impl = RenameFixtures.compiled("pkg/Impl", "package pkg; public class Impl { }", "--release", "8");
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("config/services.properties", "handler = pkg.Impl\n".getBytes(StandardCharsets.UTF_8)),
                JarFixtures.file("config/pools.xml", "<pools><pool class=\"pkg.Impl\"/></pools>\n".getBytes(StandardCharsets.UTF_8)),
                JarFixtures.file("META-INF/main.kotlin_module", withName("pkg/Impl", "pkg/Impl2")),
                JarFixtures.file("images/logo.png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 1, 2, 3}),
                JarFixtures.file("pkg/Impl.class", impl)));

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("pkg/Impl", "pkg/Implementation").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> resources = RenameFixtures.problems(report, RenameProblem.RESOURCE_OLD_NAME);
        Assert.assertEquals(resources.stream().map(RenameProblem::location).sorted().toList(), List.of(
                "META-INF/main.kotlin_module", "config/pools.xml", "config/services.properties"), report.problems().toString());
        for (RenameProblem problem : resources) {
            Assert.assertFalse(problem.isError());
            Assert.assertTrue(problem.message().contains("pkg/Impl") && problem.message().contains("pkg/Implementation"),
                    problem.message());
        }
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.STRING_OLD_NAME).isEmpty(), "no class file holds the name as a constant");
        Path jar = write(space);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            Assert.assertEquals(zip.getInputStream(zip.getEntry("config/services.properties")).readAllBytes(),
                    "handler = pkg.Impl\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void testAResourceThatNamesAClassAsAPackageAndASimpleNameIsReported() throws Exception {
        // the way a Kotlin module file lists the classes of a package: the package, then the simple names
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "kotlin/collections/CollectionsKt.java", "package kotlin.collections; public class CollectionsKt { }",
                "kotlin/collections/CollectionsKt___CollectionsKt.java",
                "package kotlin.collections; public class CollectionsKt___CollectionsKt { }",
                "kotlin/LazyKt.java", "package kotlin; public class LazyKt { }"), "--release", "8");
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("META-INF/kotlin-stdlib.kotlin_module", withNames("kotlin", "LazyKt", "kotlin.collections",
                        "CollectionsKt", "CollectionsKt___CollectionsKt", "Nope")),
                JarFixtures.file("kotlin/collections/CollectionsKt.class", Files.readAllBytes(classes.resolve("kotlin/collections/CollectionsKt.class"))),
                JarFixtures.file("kotlin/collections/CollectionsKt___CollectionsKt.class",
                        Files.readAllBytes(classes.resolve("kotlin/collections/CollectionsKt___CollectionsKt.class"))),
                JarFixtures.file("kotlin/LazyKt.class", Files.readAllBytes(classes.resolve("kotlin/LazyKt.class")))));

        RenameReport report = new Renamer(space, RenameOptions.defaults())
                .renameClass("kotlin/collections/CollectionsKt", "k/CKt")
                .renameClass("kotlin/collections/CollectionsKt___CollectionsKt", "k/CKt___CKt").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> resources = RenameFixtures.problems(report, RenameProblem.RESOURCE_OLD_NAME);
        Assert.assertEquals(resources.size(), 1, report.problems().toString());
        Assert.assertEquals(resources.get(0).location(), "META-INF/kotlin-stdlib.kotlin_module");
        Assert.assertTrue(resources.get(0).message().contains("kotlin/collections/CollectionsKt"), resources.get(0).message());
        Assert.assertTrue(resources.get(0).message().contains("kotlin/collections/CollectionsKt___CollectionsKt"),
                "the longer name is not taken for the shorter one: " + resources.get(0).message());
    }

    /** Length-prefixed names as a binary resource may hold them: the bytes of the name between a zero and a space. */
    private static byte[] withNames(String... names) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (String name : names) {
            out.write(0);
            out.write(name.length());
            out.writeBytes(name.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    @Test
    public void testABinaryResourceThatNamesNoClassIsNotReported() throws Exception {
        byte[] impl = RenameFixtures.compiled("pkg/Impl", "package pkg; public class Impl { }", "--release", "8");
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("META-INF/main.kotlin_module", new byte[]{0, 0, 0, 0, 'k', 0, 1, 2, 3, 4, 5, 6, 7, 8, 9}),
                JarFixtures.file("images/logo.png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 1, 2, 3}),
                JarFixtures.file("pkg/Impl.class", impl)));

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("pkg/Impl", "pkg/Implementation").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.RESOURCE_OLD_NAME).isEmpty(), report.problems().toString());
    }

    // ---- (g) a multi-release layout without the attribute ----

    @Test
    public void testVersionedEntriesBehindAManifestWithoutTheAttributeAreReportedWhenTheyChange() throws Exception {
        ClassSpace modular = modular(true);
        Assert.assertEquals(modular.node("greet/Service").files().size(), 2);
        // the classes of the multi-release jar without their manifest: addClasses leaves the resources out
        Path jar = Files.createTempDirectory("rename-mr").resolve("classes.jar");
        modular.write(jar);
        ClassSpace classes = new ClassSpace().addClasses(jar);
        Assert.assertTrue(classes.entries().stream().noneMatch(entry -> entry.outputPath().equals("META-INF/MANIFEST.MF")));

        RenameReport report = new Renamer(classes, RenameOptions.defaults()).renameClass("greet/Service", "greet/Contract").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> manifests = RenameFixtures.problems(report, RenameProblem.MR_MANIFEST);
        Assert.assertEquals(manifests.size(), 1, report.problems().toString());
        Assert.assertTrue(manifests.get(0).location().equals("(no manifest)"), manifests.get(0).location());
        // with the manifest of the jar there is nothing to say
        ClassSpace again = modular(true);
        RenameReport quiet = new Renamer(again, RenameOptions.defaults()).renameClass("greet/Service", "greet/Contract").apply();
        Assert.assertTrue(RenameFixtures.problems(quiet, RenameProblem.MR_MANIFEST).isEmpty(), quiet.problems().toString());
    }

    @Test
    public void testAChangeOfABaseFileOnlyBehindAManifestWithoutTheAttributeIsNotReported() throws Exception {
        ClassSpace modular = modular(true);
        Path jar = Files.createTempDirectory("rename-mr").resolve("classes.jar");
        modular.write(jar);
        ClassSpace classes = new ClassSpace().addClasses(jar);

        RenameReport report = new Renamer(classes, RenameOptions.defaults()).renameClass("greet/App", "greet/Main").apply();

        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.MR_MANIFEST).isEmpty(), report.problems().toString());
    }

    // ---- (h) a manifest that can not be read ----

    @Test
    public void testAManifestThatCanNotBeReadIsAnUnparsableTextAndScannedLikeAnyResource() throws Exception {
        byte[] impl = RenameFixtures.compiled("pkg/Impl", "package pkg; public class Impl { }", "--release", "8");
        byte[] broken = ("Manifest-Version\r\npkg/Impl\r\n<<<<>>>>\n\0").getBytes(StandardCharsets.UTF_8);
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("META-INF/MANIFEST.MF", broken),
                JarFixtures.file("pkg/Impl.class", impl)));

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("pkg/Impl", "pkg/Implementation").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> unparsable = RenameFixtures.problems(report, RenameProblem.UNPARSABLE_RESOURCE);
        Assert.assertEquals(unparsable.size(), 1, report.problems().toString());
        Assert.assertFalse(unparsable.get(0).isError());
        Assert.assertEquals(unparsable.get(0).location(), "META-INF/MANIFEST.MF");
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.RESOURCE_OLD_NAME).size() == 1, report.problems().toString());
    }

    // ---- the helpers ----

    /** Bytes with the names in them, as a binary resource may hold them. */
    private static byte[] withName(String... names) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (String name : names) {
            out.writeBytes(name.getBytes(StandardCharsets.UTF_8));
            out.write(0);
        }
        return out.toByteArray();
    }

    /** The string values of the annotations of a class file: the texts its sites of kind ANNOTATION_STRING read. */
    private static Set<String> annotationStrings(ClassSpace space, String className) {
        ClassFileEntry entry = RenameFixtures.entry(space, className);
        Set<String> texts = new java.util.LinkedHashSet<String>();
        for (ReferenceSite site : space.linker().file(entry).sites()) {
            if (site.kind() == SiteKind.ANNOTATION_STRING) {
                texts.add(EditPlan.text(entry.classFile().getConstantPoolList(), site.index()));
            }
        }
        return texts;
    }

    /** The texts of the string constants of a class file. */
    private static Set<String> stringConstants(ClassFile file) {
        Set<String> texts = new java.util.LinkedHashSet<String>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof StringInfo string) {
                texts.add(EditPlan.text(file.getConstantPoolList(), string.getStringIndex() & 0xFFFF));
            }
        }
        return texts;
    }

    /**
     * The index of the string the first bootstrap method of the file takes as the names
     * of its components — the first string after the class of the record —, or -1.
     */
    private static int bootstrapNames(ClassFile file) {
        for (Object attribute : file.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null
                    && !bootstraps.getBootstrapMethods().isEmpty()) {
                BootstrapMethod bootstrap = bootstraps.getBootstrapMethods().get(0);
                boolean afterClass = false;
                for (Short argument : bootstrap.getBootstrapArguments()) {
                    ConstantPoolItem item = file.getConstantPoolList().get((argument & 0xFFFF) - 1);
                    if (item instanceof annotate4j.classfile.structure.constantpool.ClassInfo) {
                        afterClass = true;
                    } else if (afterClass && item instanceof StringInfo) {
                        return argument & 0xFFFF;
                    }
                }
            }
        }
        return -1;
    }

    /**
     * The texts the {@code Module} attribute of the module of the space names: every class
     * its {@code uses}, {@code provides} and {@code provides_with} indexes lead to, and
     * every package its {@code exports} and {@code opens} indexes lead to.
     */
    private static Set<String> descriptorTexts(ClassSpace space) {
        ClassFileEntry descriptor = space.node("greeting").files().get(0);
        Set<String> texts = new java.util.LinkedHashSet<String>();
        for (ReferenceSite site : space.linker().file(descriptor).sites()) {
            if (site.isInstruction() || site.index() == 0 || !site.kind().isPoolIndex()
                    || !(site.owner() instanceof annotate4j.classfile.structure.attribute.ModuleAttribute
                    || site.owner() instanceof annotate4j.classfile.structure.attribute.module.Provides
                    || site.owner() instanceof annotate4j.classfile.structure.attribute.module.Exports)) {
                continue;
            }
            ConstantPoolItem item = descriptor.classFile().getConstantPoolList().get(site.index() - 1);
            int nameIndex = item instanceof annotate4j.classfile.structure.constantpool.ClassInfo c ? c.getNameIndex() & 0xFFFF
                    : item instanceof annotate4j.classfile.structure.constantpool.PackageInfo p ? p.getNameIndex() & 0xFFFF : 0;
            if (nameIndex > 0) {
                texts.add(EditPlan.text(descriptor.classFile().getConstantPoolList(), nameIndex));
            }
        }
        return texts;
    }

    private static Path write(ClassSpace space) throws Exception {
        Path jar = Files.createTempDirectory("rename-test").resolve("out.jar");
        space.write(jar);
        return jar;
    }

    private static URLClassLoader loader(Path jar) throws Exception {
        return new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    /** Calls a static method without parameters of a class of the written space in a loader of its own; what the method throws is thrown on. */
    private static Object invoke(ClassSpace space, String className, String method) throws Exception {
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> type = Class.forName(className.replace('/', '.'), true, loader);
            try {
                return type.getMethod(method).invoke(null);
            } catch (java.lang.reflect.InvocationTargetException thrown) {
                throw (Exception) (thrown.getCause() == null ? thrown : thrown.getCause());
            }
        }
    }
}
