package annotate4j.classfile.link;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.rename.RenameProblem;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The global runtime views of a multi-release jar (plan task 3.4, items (b) and (g)): the
 * base view and one view per multi-release threshold of the space, each selecting for
 * every class its newest file not above the runtime. The fixture is built from sources
 * compiled per release, so a versioned file declares what that version declares:
 * {@code A} has a base file and one for 9, {@code B} a base file and files for 11 and 17,
 * {@code C} a base file and one for 17 — the gap below 17 — and {@code E} a base file that
 * extends one class and implements one interface and a file for 17 that extends another
 * and implements another. A base caller sees a versioned callee on a later runtime; {@code A/9}
 * sees {@code B/17}; a gap selects the former version; a class whose superclass or
 * interfaces differ between its versions makes every member it declares in both a
 * divergence ({@code E-MR-DIVERGES}), while a member whose declarations agree across the
 * versions is one logical member.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RuntimeViewTest {

    private static final String PKG = "pkg/";

    /** The base sources (release 8): the callers, the callees and the class that changes its supertypes. */
    private static final Map<String, String> BASE = sources(
            "A", "public class A {\n    public static int callB() {\n        return B.foo();\n    }\n\n"
                    + "    public static int aBase() {\n        return 1;\n    }\n}\n",
            "B", "public class B {\n    public static int foo() {\n        return 1;\n    }\n\n"
                    + "    public static int bar() {\n        return 1;\n    }\n}\n",
            "C", "public class C {\n    public static int cBase() {\n        return 1;\n    }\n}\n",
            "D", "public class D {\n    public static int callB() {\n        return B.foo();\n    }\n}\n",
            "E", "public class E extends X implements Y {\n    public void m() {\n    }\n}\n",
            "X", "public class X {\n    public void x() {\n    }\n}\n",
            "Y", "public interface Y {\n    default void y() {\n    }\n}\n",
            "Z", "public class Z {\n}\n",
            "W", "public interface W {\n}\n");
    /** The file of A for the version 9: it declares a member of its own and calls B.foo too. */
    private static final String A9 = "public class A {\n    public static int callB() {\n        return B.foo();\n    }\n\n"
            + "    public static int aBase() {\n        return 1;\n    }\n\n    public static int a9() {\n        return 9;\n    }\n}\n";
    /** The file of B for the version 11: foo still static, with a member of its own. */
    private static final String B11 = "public class B {\n    public static int foo() {\n        return 11;\n    }\n\n"
            + "    public static int bar() {\n        return 11;\n    }\n\n    public static int b11() {\n        return 11;\n    }\n}\n";
    /** The files for the version 17: B keeps foo static and makes bar an instance method; E extends Z and implements W. */
    private static final String B17 = "public class B {\n    public static int foo() {\n        return 17;\n    }\n\n"
            + "    public int bar() {\n        return 17;\n    }\n\n    public static int b17() {\n        return 17;\n    }\n}\n";
    private static final String E17 = "public class E extends Z implements W {\n    public void m() {\n    }\n\n"
            + "    public void m17() {\n    }\n}\n";
    /** The file of C for the version 17: between its base file and 17 the views select the base file. */
    private static final String C17 = "public class C {\n    public static int cBase() {\n        return 1;\n    }\n\n"
            + "    public static int c17() {\n        return 17;\n    }\n}\n";

    private static ClassSpace space;
    private static Linker linker;

    @BeforeClass
    public void buildTheFixture() throws Exception {
        Path base = ClassFileFixtures.compileDirectory(BASE, "--release", "8");
        // a versioned file is compiled from the sources of its release, next to the base sources of the classes it refers to
        Map<String, String> forNine = sources("A", A9);
        forNine.put(PKG + "B.java", BASE.get(PKG + "B.java"));
        Path nine = ClassFileFixtures.compileDirectory(forNine, "--release", "9");
        Map<String, String> forSeventeen = sources("B", B17, "E", E17);
        forSeventeen.put(PKG + "Z.java", BASE.get(PKG + "Z.java"));
        forSeventeen.put(PKG + "W.java", BASE.get(PKG + "W.java"));
        Path eleven = ClassFileFixtures.compileDirectory(sources("B", B11), "--release", "11");
        Path seventeen = ClassFileFixtures.compileDirectory(forSeventeen, "--release", "17");
        Path seventeenC = ClassFileFixtures.compileDirectory(sources("C", C17), "--release", "17");
        JarFixtures.Jar jar = JarFixtures.jar()
                .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                .addAll(JarFixtures.classFiles(base));
        jar.add(versioned("9", nine, "A"));
        jar.add(versioned("11", eleven, "B"));
        jar.add(versioned("17", seventeen, "B"));
        jar.add(versioned("17", seventeen, "E"));
        jar.add(versioned("17", seventeenC, "C"));
        space = ClassSpace.load(jar.write(Files.createTempDirectory("views").resolve("fixture.jar")));
        linker = space.linker();
    }

    @Test
    public void testTheViewsAreTheBaseViewAndOnePerMultiReleaseThreshold() throws Exception {
        List<RuntimeView> views = linker.views();
        Assert.assertEquals(views.stream().map(RuntimeView::name).toList(), List.of("base", "runtime 9", "runtime 11", "runtime 17"));
        Assert.assertTrue(views.get(0).isBase());
        Assert.assertEquals(views.get(0).runtimeVersion(), 0);
        Assert.assertEquals(views.get(3).runtimeVersion(), 17);
        for (RuntimeView view : views) {
            Assert.assertEquals(view.selected().size(), space.classes().size(), "every class has a file in " + view.name());
        }
        // a space without versioned files has the base view only
        ClassSpace plain = ClassSpace.load(ClassFileFixtures.compileDirectory(sources("P", "public class P {\n}\n"), "--release", "8"));
        Assert.assertEquals(plain.linker().views().stream().map(RuntimeView::name).toList(), List.of("base"));
    }

    @Test
    public void testAViewSelectsTheNewestFileOfAClassNotAboveTheRuntime() {
        RuntimeView base = linker.views().get(0);
        RuntimeView nine = linker.views().get(1);
        RuntimeView eleven = linker.views().get(2);
        RuntimeView seventeen = linker.views().get(3);
        ClassFileEntry aBase = file("A", 0);
        ClassFileEntry a9 = file("A", 9);
        ClassFileEntry bBase = file("B", 0);
        ClassFileEntry b11 = file("B", 11);
        ClassFileEntry b17 = file("B", 17);
        ClassFileEntry cBase = file("C", 0);
        ClassFileEntry c17 = file("C", 17);
        ClassFileEntry eBase = file("E", 0);
        ClassFileEntry e17 = file("E", 17);
        for (RuntimeView view : linker.views()) {
            Assert.assertSame(view.effective(PKG + "D"), file("D", 0), view.name() + ": D has a base file only");
            Assert.assertSame(view.effective(PKG + "X"), file("X", 0));
        }
        Assert.assertSame(base.effective(PKG + "A"), aBase);
        Assert.assertSame(base.effective(PKG + "B"), bBase);
        Assert.assertSame(base.effective(PKG + "C"), cBase);
        Assert.assertSame(base.effective(PKG + "E"), eBase);
        Assert.assertSame(nine.effective(PKG + "A"), a9);
        Assert.assertSame(nine.effective(PKG + "B"), bBase, "B has nothing for 9");
        Assert.assertSame(eleven.effective(PKG + "A"), a9, "the newest file of A not above 11");
        Assert.assertSame(eleven.effective(PKG + "B"), b11);
        Assert.assertSame(eleven.effective(PKG + "C"), cBase, "the gap between the base file and 17 selects the base file");
        Assert.assertSame(seventeen.effective(PKG + "A"), a9, "the newest file of A not above 17");
        Assert.assertSame(seventeen.effective(PKG + "B"), b17);
        Assert.assertSame(seventeen.effective(PKG + "C"), c17);
        Assert.assertSame(seventeen.effective(PKG + "E"), e17);
        // which files a view selects
        Assert.assertTrue(nine.selects(a9));
        Assert.assertFalse(nine.selects(aBase));
        Assert.assertTrue(base.selects(aBase));
        Assert.assertFalse(base.selects(a9));
        Assert.assertNull(seventeen.effective(PKG + "Nope"), "a class the space does not hold");
    }

    @Test
    public void testABaseCallerSeesAVersionedCalleeOnALaterRuntime() {
        // D has a base file only: it is the effective file in every view, and B.foo() is B/17 from the runtime 17 on
        List<Resolution> resolutions = referencesTo(file("D", 0), PKG + "B");
        Assert.assertEquals(resolutions.size(), linker.views().size(), "one resolution per view for the reference to B of D");
        Assert.assertEquals(target(resolutions, 0), PKG + "B@base#foo:()I");
        Assert.assertEquals(target(resolutions, 9), PKG + "B@base#foo:()I");
        Assert.assertEquals(target(resolutions, 11), PKG + "B@11#foo:()I");
        Assert.assertEquals(target(resolutions, 17), PKG + "B@17#foo:()I");
        for (Resolution resolution : resolutions) {
            Assert.assertEquals(resolution.kind(), RefKind.METHOD);
            Assert.assertEquals(resolution.owner(), PKG + "B");
            Assert.assertEquals(resolution.name(), "foo");
            Assert.assertEquals(resolution.descriptor(), "()I");
            Assert.assertEquals(resolution.status(), Resolution.Status.RESOLVED);
            Assert.assertEquals(resolution.origin(), Resolution.Origin.DECLARED_IN_OWNER);
        }
    }

    @Test
    public void testAVersionedCallerSeesTheNewestFileOfTheCallee() {
        // A/9 calls B.foo(): B/base at the runtime 9, B/11 at the runtime 11, B/17 from the runtime 17 on
        ClassFileEntry a9 = file("A", 9);
        List<Resolution> resolutions = referencesTo(a9, PKG + "B");
        Assert.assertEquals(resolutions.stream().map(r -> r.view().runtimeVersion()).toList(), List.of(9, 11, 17),
                "A/9 is selected from the runtime 9 on");
        Assert.assertEquals(target(resolutions, 9), PKG + "B@base#foo:()I");
        Assert.assertEquals(target(resolutions, 11), PKG + "B@11#foo:()I");
        Assert.assertEquals(target(resolutions, 17), PKG + "B@17#foo:()I", "A/9 sees B/17");
        // the base file of A is selected in the base view only
        Assert.assertEquals(referencesTo(file("A", 0), PKG + "B").stream().map(r -> r.view().name()).toList(), List.of("base"));
        // the same through the direct question
        int foo = reference(a9, PKG + "B", "foo", "()I");
        Resolution resolution = linker.resolve(linker.views().get(3), a9, foo);
        Assert.assertEquals(resolution.view().name(), "runtime 17");
        Assert.assertEquals(resolution.targets(), List.of(MemberKey.of(PKG + "B", "foo", "()I").in(17)));
        Assert.assertSame(resolution.entry(), a9);
        Assert.assertEquals(resolution.poolIndex(), foo);
    }

    @Test
    public void testASuperclassOrAnInterfaceThatDiffersBetweenTheVersionsIsADivergence() {
        Supertypes base = linker.supertypes(file("E", 0));
        Supertypes seventeen = linker.supertypes(file("E", 17));
        Assert.assertEquals(base.superclass(), PKG + "X");
        Assert.assertEquals(base.interfaces(), List.of(PKG + "Y"));
        Assert.assertEquals(seventeen.superclass(), PKG + "Z");
        Assert.assertEquals(seventeen.interfaces(), List.of(PKG + "W"));
        Assert.assertEquals(base.name(), PKG + "E");
        Assert.assertFalse(base.interfaceType());
        Assert.assertTrue(AccessFlags.has(base.accessFlags(), AccessFlags.PUBLIC | AccessFlags.SUPER));

        // m is declared in both files with the same flags, and the hierarchy of E differs: a request is not allowed
        LogicalMember m = linker.member(PKG + "E", "m", "()V");
        Assert.assertEquals(m.status(), LogicalMember.Status.DIVERGES);
        Assert.assertEquals(m.declarations().size(), 2);
        List<String> locations = m.problems().stream().map(RenameProblem::location).toList();
        Assert.assertEquals(locations, List.of(ReferenceSite.where(file("E", 0)), ReferenceSite.where(file("E", 17))),
                "the addresses of both versions");
        for (RenameProblem problem : m.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.MR_DIVERGES);
            Assert.assertEquals(problem.severity(), RenameProblem.Severity.ERROR);
            Assert.assertTrue(problem.message().contains("superclass") || problem.message().contains("interface"),
                    problem.message());
        }
        // the supertypes of the other classes do not differ
        Assert.assertEquals(linker.supertypes(file("B", 0)).superclass(), "java/lang/Object");
        Assert.assertEquals(linker.supertypes(file("B", 17)).superclass(), "java/lang/Object");
    }

    @Test
    public void testAMemberWhoseDeclarationsAgreeAcrossTheVersionsIsOneLogicalMember() {
        LogicalMember foo = linker.member(PKG + "B", "foo", "()I");
        Assert.assertEquals(foo.status(), LogicalMember.Status.FOUND);
        Assert.assertEquals(foo.problems(), List.of());
        Assert.assertEquals(foo.declarations().stream().map(Declaration::key).toList(),
                List.of(MemberKey.of(PKG + "B", "foo", "()I").in(0), MemberKey.of(PKG + "B", "foo", "()I").in(11),
                        MemberKey.of(PKG + "B", "foo", "()I").in(17)));
        for (Declaration declaration : foo.declarations()) {
            Assert.assertTrue(AccessFlags.has(declaration.accessFlags(), AccessFlags.PUBLIC | AccessFlags.STATIC));
        }
        // a member that exists in one version only is found there
        LogicalMember a9 = linker.member(PKG + "A", "a9", "()I");
        Assert.assertEquals(a9.status(), LogicalMember.Status.FOUND);
        Assert.assertEquals(a9.declarations().stream().map(Declaration::key).toList(), List.of(MemberKey.of(PKG + "A", "a9", "()I").in(9)));
        Assert.assertEquals(a9.declarations().get(0).entry(), file("A", 9));
        Assert.assertEquals(a9.declarations().get(0).position(), 4, "after the constructor, callB and aBase");
        LogicalMember c17 = linker.member(PKG + "C", "c17", "()I");
        Assert.assertEquals(c17.declarations().stream().map(Declaration::key).toList(), List.of(MemberKey.of(PKG + "C", "c17", "()I").in(17)));
        // the interface W
        Assert.assertTrue(linker.supertypes(file("W", 0)).interfaceType());
        // what the space does not hold
        Assert.assertEquals(linker.member(PKG + "Nope", "m", "()V").status(), LogicalMember.Status.NOT_FOUND);
        Assert.assertEquals(linker.member(PKG + "B", "nope", "()V").status(), LogicalMember.Status.NOT_FOUND);
    }

    @Test
    public void testAMemberWhoseFlagsDifferBetweenTheVersionsIsADivergence() {
        LogicalMember bar = linker.member(PKG + "B", "bar", "()I");
        Assert.assertEquals(bar.status(), LogicalMember.Status.DIVERGES);
        Assert.assertEquals(bar.declarations().size(), 3);
        Assert.assertTrue(AccessFlags.has(bar.declarations().get(0).accessFlags(), AccessFlags.STATIC));
        Assert.assertTrue(AccessFlags.has(bar.declarations().get(1).accessFlags(), AccessFlags.STATIC));
        Assert.assertFalse(AccessFlags.has(bar.declarations().get(2).accessFlags(), AccessFlags.STATIC));
        List<String> locations = bar.problems().stream().map(RenameProblem::location).toList();
        Assert.assertEquals(locations, List.of(ReferenceSite.where(file("B", 0)), ReferenceSite.where(file("B", 11)),
                ReferenceSite.where(file("B", 17))));
        Assert.assertTrue(bar.problems().get(0).message().contains("static"), bar.problems().get(0).message());
    }

    @Test
    public void testADeclarationIsFoundInAFileAndTheSupertypesAreReadFromTheFile() throws Exception {
        Declaration bar = linker.declaration(file("B", 17), "bar", "()I").orElseThrow();
        Assert.assertEquals(bar.key(), MemberKey.of(PKG + "B", "bar", "()I").in(17));
        Assert.assertEquals(bar.entry(), file("B", 17));
        Assert.assertEquals(bar.position(), 3, "after the constructor and foo");
        Assert.assertTrue(linker.declaration(file("B", 0), "bar", "()I").isPresent());
        Assert.assertTrue(linker.declaration(file("B", 0), "b17", "()I").isEmpty(), "declared in the version 17 only");
        Assert.assertTrue(linker.declaration(file("B", 0), "bar", "()J").isEmpty(), "another descriptor");
        // a class whose superclass is Object and one whose super_class is 0: the descriptor of a module
        Assert.assertEquals(linker.supertypes(file("X", 0)).superclass(), "java/lang/Object");
        Assert.assertEquals(linker.supertypes(file("X", 0)).interfaces(), List.of());
        Path module = ClassFileFixtures.compileDirectory(Map.of("module-info.java", "module views.m {\n    requires java.base;\n}\n"),
                "--release", "9");
        ClassSpace withModule = ClassSpace.load(module);
        ClassFileEntry descriptor = withModule.node("views.m").base().orElseThrow();
        Supertypes info = withModule.linker().supertypes(descriptor);
        Assert.assertNull(info.superclass(), "the super_class of a module descriptor is 0");
        Assert.assertTrue(info.module());
        Assert.assertTrue(AccessFlags.has(info.accessFlags(), AccessFlags.MODULE));
        Assert.assertEquals(info.name(), "views.m");
    }

    // ---- the fixtures and the helpers ----

    private static Map<String, String> sources(String... namesAndSources) {
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (int i = 0; i < namesAndSources.length; i += 2) {
            sources.put(PKG + namesAndSources[i] + ".java", "package pkg;\n\n" + namesAndSources[i + 1]);
        }
        return sources;
    }

    /** The class file of the directory as a versioned entry. */
    private static JarFixtures.Entry versioned(String version, Path classes, String type) throws Exception {
        return JarFixtures.file("META-INF/versions/" + version + "/" + PKG + type + ".class",
                Files.readAllBytes(classes.resolve(PKG + type + ".class")));
    }

    private static ClassFileEntry file(String type, int version) {
        for (ClassFileEntry file : space.node(PKG + type).files()) {
            if (file.version() == version) {
                return file;
            }
        }
        throw new AssertionError("no file of version " + version + " for " + type);
    }

    private static String target(List<Resolution> resolutions, int runtime) {
        for (Resolution resolution : resolutions) {
            if (resolution.view().runtimeVersion() == runtime) {
                return resolution.targets().get(0).toString();
            }
        }
        throw new AssertionError("no resolution for the runtime " + runtime);
    }

    /** The resolutions of the references of the file that name the class, in every view that selects the file. */
    private static List<Resolution> referencesTo(ClassFileEntry entry, String owner) {
        List<Resolution> references = new ArrayList<Resolution>();
        for (Resolution resolution : linker.resolutions(entry)) {
            if (owner.equals(resolution.owner())) {
                references.add(resolution);
            }
        }
        return references;
    }

    private static int reference(ClassFileEntry entry, String owner, String name, String descriptor) {
        ClassFile model = entry.classFile();
        for (int i = 0; i < model.getConstantPoolList().size(); i++) {
            ConstantPoolItem item = model.getConstantPoolList().get(i);
            if (item instanceof CommonRefInfo reference) {
                NameAndTypeInfo nat = (NameAndTypeInfo) model.getConstantPoolList()
                        .get((reference.getNameAndTypeIndex() & 0xFFFF) - 1);
                ClassInfo ownerInfo = (ClassInfo) model.getConstantPoolList().get((reference.getClassIndex() & 0xFFFF) - 1);
                if (owner.equals(utf8(model, ownerInfo.getNameIndex())) && name.equals(utf8(model, nat.getNameIndex()))
                        && descriptor.equals(utf8(model, nat.getDescriptorIndex()))) {
                    return i + 1;
                }
            }
        }
        throw new AssertionError("no reference " + owner + "." + name + descriptor);
    }

    private static String utf8(ClassFile model, short index) {
        return ((Utf8Info) model.getConstantPoolList().get((index & 0xFFFF) - 1)).getBytesStr();
    }
}
