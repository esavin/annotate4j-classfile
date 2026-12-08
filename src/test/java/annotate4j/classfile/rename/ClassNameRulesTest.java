package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The checks of the names of a class renaming (plan task 5.3, section 4.4.1 of the plan):
 * a new name that is not a binary name a class file can spell is
 * {@code E-NAME-INVALID}; a module descriptor is never a target of a request
 * ({@code E-RESERVED-NAME}, decision D22); and a class that implements
 * {@code Serializable} or {@code Externalizable} — itself, through an ancestor of the
 * space or through one the provider knows — is renamed with
 * {@code W-LOOKED-UP-BY-NAME} (decision D21).
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ClassNameRulesTest {

    /** A module descriptor in a jar of its own: the node is named by the module, {@code com.example.greeting}. */
    static byte[] moduleJar() throws Exception {
        Path module = ClassFileFixtures.compileDirectory(Map.of(
                "module-info.java", """
                        module com.example.greeting {
                            exports greet;
                        }
                        """, "greet/Hello.java", "package greet; public class Hello { }"), "--release", "9");
        return JarFixtures.jar().addAll(JarFixtures.classFiles(module)).bytes();
    }

    static ClassSpace modular() throws Exception {
        Path jar = Files.write(Files.createTempDirectory("rename-test").resolve("module.jar"), moduleJar());
        return RenameFixtures.load(jar);
    }

    /** Classes of every kind of serializability. */
    static final Map<String, String> SERIAL = Map.of(
            "p/Base.java", """
                    package p;

                    import java.io.Serializable;

                    public class Base implements Serializable {
                    }
                    """,
            "p/Sub.java", """
                    package p;

                    public class Sub extends Base {
                    }
                    """,
            "p/Direct.java", """
                    package p;

                    import java.io.Externalizable;
                    import java.io.ObjectOutput;
                    import java.io.ObjectInput;
                    import java.io.IOException;

                    public class Direct implements Externalizable {
                        public void writeExternal(ObjectOutput out) throws IOException {
                        }

                        public void readExternal(ObjectInput in) throws IOException {
                        }
                    }
                    """,
            "p/ThroughJdk.java", """
                    package p;

                    import java.util.ArrayList;

                    public class ThroughJdk extends ArrayList<String> {
                    }
                    """,
            "p/Plain.java", """
                    package p;

                    public class Plain {
                    }
                    """);

    // ---- E-NAME-INVALID ----

    @Test
    public void testANameThatIsNoBinaryNameIsANameInvalid() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of("a/B.java", "package a; public class B { }"), "--release", "8");
        String[] invalid = {
                "x.y.C",                 // a dot
                "x//C",                  // an empty segment
                "/C",                    // an empty first segment
                "x/",                    // an empty last segment
                "",                      // nothing
                "x/C;",                  // a semicolon
                "x/[C",                  // a bracket
                "x/<C>",                 // a signature can not spell it either
        };
        for (String newName : invalid) {
            Renamer renamer = new Renamer(space, RenameOptions.defaults());
            renamer.renameClass("a/B", newName);
            RenameReport report = renamer.check();
            Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_INVALID), "the new name " + newName);
            Assert.assertTrue(report.problems().get(0).location().equals(newName), "the address is the name asked for: "
                    + report.problems().get(0).location());
            Assert.assertTrue(report.problems().get(0).message().contains("renameClass(a/B → " + newName + ")"),
                    report.problems().get(0).message());
        }
        Assert.assertNotNull(space.node("a/B"));
    }

    @Test
    public void testANameUnderJavaIsANameInvalid() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of("a/B.java", "package a; public class B { }"), "--release", "8");
        for (String newName : new String[]{"java/Foo", "java/util/Foo", "java"}) {
            Renamer renamer = new Renamer(space, RenameOptions.defaults());
            renamer.renameClass("a/B", newName);
            RenameReport report = renamer.check();
            Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_INVALID), "the new name " + newName);
            Assert.assertTrue(report.problems().get(0).message().contains("java/"), report.problems().get(0).message());
        }
        // the same for a package
        Renamer intoJava = new Renamer(space, RenameOptions.defaults());
        intoJava.renamePackage("a", "java/util");
        Assert.assertEquals(RenameFixtures.codes(intoJava.check()), List.of(RenameProblem.NAME_INVALID));
        // a package that only starts with the letters is another package
        Renamer javacc = new Renamer(space, RenameOptions.defaults());
        javacc.renamePackage("a", "javacc");
        Assert.assertFalse(javacc.check().hasErrors(), javacc.check().problems().toString());
    }

    @Test
    public void testANameOfMoreThan65535BytesIsANameInvalid() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of("a/B.java", "package a; public class B { }"), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("a/B", "n/" + "b".repeat(65535));
        RenameReport report = renamer.check();
        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_INVALID), report.problems().toString());
        Assert.assertTrue(report.problems().get(0).message().contains("65 535"), report.problems().get(0).message());
    }

    @Test
    public void testAShortValidNameIsAccepted() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of("a/B.java", "package a; public class B { }"), "--release", "8");
        for (String newName : new String[]{"b", "x/y/Z", "x/Y$Inner", "x/Y$1", "C", "$", "_under", "имя/Класс"}) {
            ClassSpace again = RenameFixtures.space(Map.of("a/B.java", "package a; public class B { }"), "--release", "8");
            RenameReport report = new Renamer(again, RenameOptions.defaults()).renameClass("a/B", newName).apply();
            Assert.assertFalse(report.hasErrors(), "the new name " + newName + ": " + report.problems());
            Assert.assertNotNull(again.node(newName));
        }
    }

    // ---- E-RESERVED-NAME ----

    @Test
    public void testAModuleDescriptorIsNoTargetOfARequest() throws Exception {
        ClassSpace space = modular();
        Assert.assertTrue(space.node("com.example.greeting").isModule());
        long stamp = space.versionStamp();

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("com.example.greeting", "com.example.other");
        RenameReport report = renamer.apply();

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.RESERVED_NAME), report.problems().toString());
        Assert.assertTrue(report.problems().get(0).message().contains("com.example.greeting"), report.problems().get(0).message());
        Assert.assertTrue(report.problems().get(0).location().startsWith("com.example.greeting@"), report.problems().get(0).location());
        Assert.assertEquals(space.versionStamp(), stamp, "nothing was applied");
        Assert.assertNotNull(space.node("com.example.greeting"));

        // the classes of the module are renamed like any other class
        RenameReport hello = new Renamer(space, RenameOptions.defaults()).renameClass("greet/Hello", "greet/Hi").apply();
        Assert.assertFalse(hello.hasErrors(), hello.problems().toString());
        Assert.assertNotNull(space.node("greet/Hi"));
    }

    // ---- W-LOOKED-UP-BY-NAME ----

    @Test
    public void testAClassThatIsSerializableIsRenamedWithALookedUpByNameWarning() throws Exception {
        ClassSpace space = RenameFixtures.space(SERIAL, "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/Direct", "q/Direct")          // Externalizable itself
                .renameClass("p/Sub", "q/Sub")                // through an ancestor of the space
                .renameClass("p/ThroughJdk", "q/ThroughJdk")  // through java.util.ArrayList, which the provider knows
                .renameClass("p/Plain", "q/Plain");
        RenameReport report = renamer.apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> looked = RenameFixtures.problems(report, RenameProblem.LOOKED_UP_BY_NAME);
        Assert.assertEquals(looked.size(), 3, report.problems().toString());
        for (RenameProblem problem : looked) {
            Assert.assertFalse(problem.isError());
        }
        Assert.assertTrue(looked.get(0).location().startsWith("p/Direct@"), looked.get(0).location());
        Assert.assertTrue(looked.get(0).message().contains("Externalizable"), looked.get(0).message());
        Assert.assertTrue(looked.get(1).location().startsWith("p/Sub@"), looked.get(1).location());
        Assert.assertTrue(looked.get(1).message().contains("p/Base"), "the message names the ancestor: " + looked.get(1).message());
        Assert.assertTrue(looked.get(2).location().startsWith("p/ThroughJdk@"), looked.get(2).location());
        Assert.assertTrue(looked.get(2).message().contains("java/util/ArrayList"), looked.get(2).message());
        Assert.assertEquals(report.renames().size(), 4, "a warning does not block the renaming");
        Assert.assertNull(space.node("p/Sub"));
        Assert.assertNotNull(space.node("q/Sub"));
    }

    @Test
    public void testAClassThatIsNotSerializableIsRenamedWithoutTheWarning() throws Exception {
        ClassSpace space = RenameFixtures.space(SERIAL, "--release", "8");
        ClassFileEntry plain = RenameFixtures.entry(space, "p/Plain");
        Assert.assertFalse(plain.classFile().getAttributeList().stream().anyMatch(a -> a instanceof annotate4j.classfile.structure.attribute.UnknownAttribute));
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("p/Plain", "q/Plain").apply();
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.LOOKED_UP_BY_NAME).isEmpty(), report.problems().toString());
    }
}
