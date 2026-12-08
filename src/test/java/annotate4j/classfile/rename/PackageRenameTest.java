package annotate4j.classfile.rename;

import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;

/**
 * The request that renames a package (plan task 5.5): every class of the package, and of
 * the packages below it, gets the new package in the place of the old one, and the report
 * lists every class; a class of another package is not touched, and one that names a
 * class of the package is changed where it names it.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class PackageRenameTest {

    static final Map<String, String> SOURCES = Map.of(
            "com/x/A.java", """
                    package com.x;

                    public class A {
                    }
                    """,
                    "com/x/sub/B.java", """
                    package com.x.sub;

                    import com.x.A;

                    public class B {
                        public A a;
                    }
                    """,
                    "com/y/C.java", """
                    package com.y;

                    import com.x.A;

                    public class C {
                        public A a;
                    }
                    """);

    @Test
    public void testAPackageIsRenamedWithEveryClassOfItAndOfThePackagesBelowIt() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES, "--release", "8");

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renamePackage("com/x", "p").apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(report.renames(), List.of(
                new RenameChange(RenameChange.CLASS, "com/x/A", "p/A"),
                new RenameChange(RenameChange.CLASS, "com/x/sub/B", "p/sub/B")));
        Assert.assertNull(space.node("com/x/A"));
        Assert.assertNull(space.node("com/x/sub/B"));
        Assert.assertNotNull(space.node("p/A"));
        Assert.assertNotNull(space.node("p/sub/B"));
        Assert.assertNotNull(space.node("com/y/C"), "a class of another package keeps its name");
        Assert.assertEquals(space.classes().size(), 3);
        // the class of another package names the class of the package: its field says the new name
        ClassFile c = RenameFixtures.entry(space, "com/y/C").classFile();
        Assert.assertEquals(EditPlan.text(c.getConstantPoolList(), c.getFieldList().get(0).getDescriptorIndex() & 0xFFFF), "Lp/A;");
        Assert.assertEquals(RenameFixtures.entry(space, "p/sub/B").outputPath(), "p/sub/B.class");
    }

    @Test
    public void testAPackageBelowIsRenamedOnItsOwn() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES, "--release", "8");

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renamePackage("com/x/sub", "q").apply();

        Assert.assertEquals(report.renames(), List.of(new RenameChange(RenameChange.CLASS, "com/x/sub/B", "q/B")));
        Assert.assertNotNull(space.node("com/x/A"), "the class of the package above stays");
        Assert.assertNotNull(space.node("q/B"));
    }

    @Test
    public void testADottedNameOfAPackageIsNoPackage() throws Exception {
        ClassSpace space = RenameFixtures.space(SOURCES, "--release", "8");
        // the package is spelled the way a binary name spells it, with slashes; with dots it names no class
        RenameReport dotted = new Renamer(space, RenameOptions.defaults()).renamePackage("com.x", "p").check();
        Assert.assertEquals(RenameFixtures.codes(dotted), List.of(RenameProblem.UNKNOWN_TARGET), dotted.problems().toString());
        // and a package with dots can not be the new one
        RenameReport into = new Renamer(space, RenameOptions.defaults()).renamePackage("com/x", "p.q").check();
        Assert.assertEquals(RenameFixtures.codes(into), List.of(RenameProblem.NAME_INVALID), into.problems().toString());
    }

    @Test
    public void testTheDefaultPackageIsAPackage() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "Top.java", "public class Top { }",
                "sub/Under.java", "package sub; public class Under { }"), "--release", "8");

        RenameReport into = new Renamer(space, RenameOptions.defaults()).renamePackage("", "pkg").apply();

        Assert.assertFalse(into.hasErrors(), into.problems().toString());
        Assert.assertEquals(into.renames(), List.of(new RenameChange(RenameChange.CLASS, "Top", "pkg/Top")));
        Assert.assertNotNull(space.node("pkg/Top"));
        Assert.assertNotNull(space.node("sub/Under"));

        RenameReport out = new Renamer(space, RenameOptions.defaults()).renamePackage("sub", "").apply();
        Assert.assertEquals(out.renames(), List.of(new RenameChange(RenameChange.CLASS, "sub/Under", "Under")));
        Assert.assertNotNull(space.node("Under"));
    }
}
