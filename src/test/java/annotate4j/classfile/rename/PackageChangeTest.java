package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The change of a package (plan task 5.4, items (a) to (e) and (g) of the stage file;
 * section 4.4.4 of the plan): a package-private member of a class that stays behind is
 * not accessible from a class that moves away, whether it is the owner of the reference
 * that moves, the class that declares the member or the class that makes the reference;
 * a protected member is reachable from a subclass in another package only while the
 * rule of section 4.10.1.8 holds, which the mechanism can prove only when the class the
 * reference names is the referring class or a subclass of it; the constraints of section
 * 5.4.3.5 on a method handle are checked on their own; a member of a nest must stay in
 * the run-time package of its host; an override relation between methods with default
 * access appears and disappears with the packages of their classes; a class with default
 * access must stay in the run-time package of the sealed class it extends; and what the
 * space can not see outside it is a warning, an error with {@code strictExternal(true)}.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class PackageChangeTest {

    /** A class with default access and a method with default access, and a public class of the package that uses both. */
    static final Map<String, String> PACKAGE_PRIVATE = Map.of(
            "a/Hidden.java", """
                    package a;

                    class Hidden {
                        int hidden() {
                            return 1;
                        }
                    }
                    """,
            "a/User.java", """
                    package a;

                    public class User {
                        Hidden hidden;

                        int use() {
                            return hidden.hidden();
                        }
                    }
                    """);

    /** The same with a public class and a public method. */
    static final Map<String, String> PUBLIC = Map.of(
            "a/Hidden.java", """
                    package a;

                    public class Hidden {
                        public int hidden() {
                            return 1;
                        }
                    }
                    """,
            "a/User.java", """
                    package a;

                    public class User {
                        Hidden hidden;

                        int use() {
                            return hidden.hidden();
                        }
                    }
                    """);

    // ---- (a) package-private access ----

    @Test
    public void testAClassWithDefaultAccessThatMovesAwayIsNotAccessibleFromThePackageItLeaves() throws Exception {
        ClassSpace space = RenameFixtures.space(PACKAGE_PRIVATE, "--release", "8");
        long stamp = space.versionStamp();

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("a/Hidden", "b/Hidden");
        RenameReport report = renamer.apply();

        Assert.assertTrue(RenameFixtures.codes(report).contains(RenameProblem.ACCESS_BROKEN), report.problems().toString());
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.location().startsWith("a/User@"), "the reference in the class that stays: " + problem.location());
        }
        Assert.assertTrue(report.problems().stream().anyMatch(problem -> problem.message().contains("hidden")),
                "the method reference is among them: " + report.problems());
        Assert.assertEquals(space.versionStamp(), stamp, "nothing was applied");
        Assert.assertNotNull(space.node("a/Hidden"));
    }

    @Test
    public void testAClassWithDefaultAccessMovesWithTheClassThatUsesIt() throws Exception {
        ClassSpace space = RenameFixtures.space(PACKAGE_PRIVATE, "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults())
                .renameClass("a/Hidden", "b/Hidden").renameClass("a/User", "b/User").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertNotNull(space.node("b/Hidden"));
        Assert.assertNotNull(space.node("b/User"));
    }

    @Test
    public void testAPublicClassMovesAwayFromTheClassThatUsesIt() throws Exception {
        ClassSpace space = RenameFixtures.space(PUBLIC, "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Hidden", "b/Hidden").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(fieldDescriptor(RenameFixtures.entry(space, "a/User").classFile(), "hidden"), "Lb/Hidden;");
    }

    @Test
    public void testTheClassThatMakesTheReferenceMovesAwayFromWhatItUses() throws Exception {
        // only the referring class moves; the owner and the target of the reference stay
        ClassSpace space = RenameFixtures.space(PACKAGE_PRIVATE, "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/User", "b/User").apply();
        Assert.assertFalse(RenameFixtures.codes(report).isEmpty(), "the reference is not accessible from the new package");
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.location().startsWith("a/User@"), problem.location());
        }
        Assert.assertNotNull(space.node("a/User"), "nothing was applied");
    }

    // ---- (b) protected members ----

    static final Map<String, String> PROTECTED = Map.of(
            "a/Base.java", """
                    package a;

                    public class Base {
                        protected void m() {
                        }
                    }
                    """,
                    "a/Sub.java", """
                    package a;

                    public class Sub extends Base {
                        public void call() {
                            super.m();
                        }
                    }
                    """);

    @Test
    public void testAProtectedMethodIsReachableFromASubclassThatMovesToAnotherPackage() throws Exception {
        ClassSpace space = RenameFixtures.space(PROTECTED, "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        // and it runs: the subclass in another package calls the protected method of its superclass
        Assert.assertEquals(invoke(space, "b/Sub", "call"), null);
    }

    @Test
    public void testAProtectedMethodCalledThroughTheSuperclassIsRefusedWhenTheSubclassMovesToAnotherPackage() throws Exception {
        // the subclass names its superclass in the invocation: once the two classes are in different run-time
        // packages, the verifier requires the object on the stack to be of the subclass (the JVM specification,
        // section 4.10.1.8), and the mechanism can not prove that without following the stack
        ClassSpace space = RenameFixtures.space(PROTECTED, "--release", "8");
        byte[] sub = RenameFixtures.bytes(RenameFixtures.entry(space, "a/Sub"));
        int call = methodReference(space, "a/Sub", "a/Base", "m", "()V");
        int at = indexOf(sub, new byte[]{0x2a, (byte) 0xb7, (byte) (call >> 8), (byte) call});   // aload_0, invokespecial #call
        Assert.assertTrue(at > 0, "the super call is found in the bytes of the class");
        sub[at + 1] = (byte) 0xb6;                                                           // invokevirtual
        ClassSpace through = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("a/Base.class", RenameFixtures.bytes(RenameFixtures.entry(space, "a/Base"))),
                JarFixtures.file("a/Sub.class", sub)));
        boolean seen = false;
        for (ReferenceSite site : through.linker().file(RenameFixtures.entry(through, "a/Sub")).sites()) {
            seen |= site.isInstruction() && site.owner() instanceof annotate4j.classfile.structure.operation.InvokevirtualOperation;
        }
        Assert.assertTrue(seen, "the precondition: the subclass calls m() of its superclass through invokevirtual");
        Assert.assertEquals(invoke(through, "a/Sub", "call"), null, "and it runs while the classes share the package");

        RenameReport report = new Renamer(through, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();

        Assert.assertFalse(RenameFixtures.codes(report).isEmpty(), "conservatively refused");
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.location().contains("code["), "the instruction: " + problem.location());
            Assert.assertTrue(problem.message().contains("4.10.1.8"), problem.message());
        }
        Assert.assertNotNull(through.node("a/Sub"), "nothing was applied");
    }

    @Test
    public void testAProtectedMethodCalledThroughTheSubclassItselfIsKeptWhenTheSubclassMovesToAnotherPackage() throws Exception {
        // the invocation names the subclass itself: the object on the stack is of the subclass or of a subclass of
        // it, which is what section 4.10.1.8 asks for
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Base.java", PROTECTED.get("a/Base.java"),
                "a/Sub.java", """
                        package a;

                        public class Sub extends Base {
                            public void call() {
                                m();
                            }
                        }
                        """), "--release", "8");
        Assert.assertEquals(methodReference(space, "a/Sub", "a/Sub", "m", "()V") > 0, true,
                "the precondition: javac names the subclass in a call of an inherited method");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(invoke(space, "b/Sub", "call"), null);
    }

    // ---- (c) method handles ----

    static final Map<String, String> HANDLES = Map.of(
            "a/Base.java", """
                    package a;

                    public class Base {
                        protected int f;

                        protected static int stat() {
                            return 3;
                        }

                        protected void m() {
                        }

                        protected Base() {
                        }
                    }
                    """,
                    "a/Sub.java", """
                    package a;

                    import java.util.function.Supplier;

                    public class Sub extends Base {
                        public Sub() {
                        }

                        Supplier<Base> make = Base::new;
                        Runnable run = this::m;
                        Supplier<Integer> stat = Sub::stat;
                    }
                    """);

    @Test
    public void testTheConstraintsOfAMethodHandleAreCheckedOnTheirOwn() throws Exception {
        ClassSpace space = RenameFixtures.space(HANDLES, "--release", "8");
        ClassFileEntry sub = RenameFixtures.entry(space, "a/Sub");
        List<String> handles = new ArrayList<String>();
        for (ConstantPoolItem item : sub.classFile().getConstantPoolList()) {
            if (item instanceof MethodHandleInfo handle) {
                handles.add(handle.getReferenceKind() + " " + described(sub.classFile(), handle));
            }
        }
        Assert.assertTrue(handles.stream().anyMatch(h -> h.startsWith("8 a/Base.<init>")), "a protected constructor handle: " + handles);
        Assert.assertTrue(handles.stream().anyMatch(h -> h.startsWith("5 a/")), "a virtual handle: " + handles);
        Assert.assertTrue(handles.stream().anyMatch(h -> h.startsWith("6 ")), "a static handle: " + handles);

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();

        // section 5.4.3.5: the constructor handle of a protected constructor requires the same run-time package
        Assert.assertFalse(RenameFixtures.codes(report).isEmpty(), report.problems().toString());
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.location().contains("constant_pool #"), "the handle: " + problem.location());
            Assert.assertTrue(problem.message().contains("method handle") && problem.message().contains("5.4.3.5"), problem.message());
        }
        Assert.assertTrue(report.problems().stream().anyMatch(problem -> problem.message().contains("a/Base.<init>")),
                "the constructor handle: " + report.problems());
        Assert.assertNotNull(space.node("a/Sub"), "nothing was applied");
    }

    @Test
    public void testAHandleOfAStaticProtectedMethodNeedsNoPackage() throws Exception {
        // REF_invokeStatic of a protected static method: the rule of section 5.4.4 wants the subclass only, and
        // section 5.4.3.5 has no rule for a protected member of that kind
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Base.java", HANDLES.get("a/Base.java"),
                "a/Sub.java", """
                        package a;

                        import java.util.function.Supplier;

                        public class Sub extends Base {
                            Supplier<Integer> stat = Sub::stat;
                        }
                        """), "--release", "8");
        ClassFileEntry sub = RenameFixtures.entry(space, "a/Sub");
        boolean staticHandle = false;
        for (ConstantPoolItem item : sub.classFile().getConstantPoolList()) {
            staticHandle |= item instanceof MethodHandleInfo handle && handle.getReferenceKind() == 6;
        }
        Assert.assertTrue(staticHandle, "the precondition: a static method handle");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
    }

    // ---- (d) a nest ----

    static final Map<String, String> NEST = Map.of(
            "a/Outer.java", """
                    package a;

                    public class Outer {
                        private int x = 7;

                        public class Inner {
                            public int get() {
                                return x;
                            }
                        }

                        public int viaInner() {
                            return new Inner().get();
                        }
                    }
                    """);

    @Test
    public void testAMemberOfANestDoesNotLeaveThePackageOfItsHost() throws Exception {
        ClassSpace space = RenameFixtures.space(NEST, "--release", "17");
        Assert.assertNotNull(space.node("a/Outer$Inner"));

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Outer$Inner", "b/Inner").apply();

        Assert.assertFalse(RenameFixtures.codes(report).isEmpty(), report.problems().toString());
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.message().contains("nest"), problem.message());
            Assert.assertTrue(problem.location().contains("attribute «NestHost»") || problem.location().contains("attribute «NestMembers»"),
                    problem.location());
        }
        Assert.assertNotNull(space.node("a/Outer$Inner"), "nothing was applied");
    }

    @Test
    public void testAWholeNestMovesToOnePackageAndItsPrivateAccessWorks() throws Exception {
        ClassSpace space = RenameFixtures.space(NEST, "--release", "17");
        RenameReport report = new Renamer(space, RenameOptions.defaults())
                .renameClass("a/Outer", "b/Outer").renameClass("a/Outer$Inner", "b/Outer$Inner").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertNull(space.node("a/Outer$Inner"));

        // the private field of the host is read by the member from inside the moved nest
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> outer = Class.forName("b.Outer", true, loader);
            Object instance = outer.getDeclaredConstructor().newInstance();
            Method viaInner = outer.getMethod("viaInner");
            Assert.assertEquals(viaInner.invoke(instance), 7);
        }
    }

    // ---- (e) override relations with default access ----

    static final String BASE = """
            package a;

            public class Base {
                %s void m() {
                }
            }
            """;

    @Test
    public void testAMoveThatMakesAMethodOverrideAnotherIsAnOverrideChanged() throws Exception {
        // two classes in two packages: the methods with default access are not in an override relation
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Base.java", String.format(BASE, ""),
                "b/Sub.java", """
                        package b;

                        import a.Base;

                        public class Sub extends Base {
                            public void m() {
                            }
                        }
                        """), "--release", "8");
        Assert.assertEquals(
                space.linker().resolve(space.linker().views().get(0), RenameFixtures.entry(space, "b/Sub"),
                        firstMethodReference(space, "b/Sub")).targets().size(), 1, "the precondition: the reference resolves");

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("b/Sub", "a/Sub").apply();

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.OVERRIDE_CHANGED), report.problems().toString());
        RenameProblem problem = report.problems().get(0);
        Assert.assertTrue(problem.location().startsWith("b/Sub@") && problem.location().contains("«m»"), problem.location());
        Assert.assertTrue(problem.message().contains("a/Base") && problem.message().contains("default access"), problem.message());
        Assert.assertNotNull(space.node("b/Sub"), "nothing was applied");
    }

    @Test
    public void testAMoveThatEndsAnOverrideRelationIsAnOverrideChanged() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Base.java", String.format(BASE, ""),
                "a/Sub.java", """
                        package a;

                        public class Sub extends Base {
                            public void m() {
                            }
                        }
                        """), "--release", "8");

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.OVERRIDE_CHANGED), report.problems().toString());
    }

    @Test
    public void testAMoveOfAPublicMethodKeepsItsOverrideRelation() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Base.java", String.format(BASE, "public"),
                "a/Sub.java", """
                        package a;

                        public class Sub extends Base {
                            public void m() {
                            }
                        }
                        """), "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Sub", "b/Sub").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
    }

    @Test
    public void testAPrefixForEveryPackageChangesNoRelation() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Base.java", String.format(BASE, ""),
                "a/Sub.java", """
                        package a;

                        public class Sub extends Base {
                            public void m() {
                            }
                        }
                        """,
                        "b/Other.java", """
                        package b;

                        public class Other extends a.Base {
                            public void m() {
                            }
                        }
                        """), "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults())
                .renamePackage("a", "moved/a").renamePackage("b", "moved/b").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Assert.assertEquals(report.renames().size(), 3);
    }

    // ---- (f) sealed classes ----

    static final Map<String, String> SEALED = Map.of(
            "a/Shape.java", """
                    package a;

                    public sealed class Shape permits Circle {
                    }
                    """,
                    "a/Circle.java", """
                    package a;

                    final class Circle extends Shape {
                    }
                    """,
                    "a/Permits.java", """
                    package a;

                    public sealed interface Permits permits Impl {
                    }
                    """,
                    "a/Impl.java", """
                    package a;

                    final class Impl implements Permits {
                    }
                    """);

    @Test
    public void testAClassWithDefaultAccessDoesNotLeaveThePackageOfTheSealedClassItExtends() throws Exception {
        ClassSpace space = RenameFixtures.space(SEALED, "--release", "17");

        RenameReport circle = new Renamer(space, RenameOptions.defaults()).renameClass("a/Circle", "b/Circle").apply();

        Assert.assertFalse(RenameFixtures.codes(circle).isEmpty(), circle.problems().toString());
        for (RenameProblem problem : circle.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.ACCESS_BROKEN, problem.toString());
            Assert.assertTrue(problem.message().contains("sealed") && problem.message().contains("a/Shape"), problem.message());
            Assert.assertTrue(problem.location().startsWith("a/Circle@"), problem.location());
        }
        Assert.assertNotNull(space.node("a/Circle"), "nothing was applied");

        RenameReport impl = new Renamer(space, RenameOptions.defaults()).renameClass("a/Impl", "b/Impl").apply();
        Assert.assertFalse(RenameFixtures.codes(impl).isEmpty(), "the same for a sealed interface: " + impl.problems());
        Assert.assertTrue(impl.problems().get(0).message().contains("a/Permits"), impl.problems().get(0).message());
    }

    @Test
    public void testASealedClassAndItsSubclassMoveTogetherAndLoad() throws Exception {
        ClassSpace space = RenameFixtures.space(SEALED, "--release", "17");
        RenameReport report = new Renamer(space, RenameOptions.defaults())
                .renameClass("a/Shape", "b/Shape").renameClass("a/Circle", "b/Circle").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> circle = Class.forName("b.Circle", true, loader);
            Assert.assertEquals(circle.getSuperclass().getName(), "b.Shape");
        }
    }

    @Test
    public void testAPublicSubclassOfASealedClassMovesOnItsOwn() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "a/Shape.java", SEALED.get("a/Shape.java"),
                "a/Circle.java", """
                        package a;

                        public final class Circle extends Shape {
                        }
                        """), "--release", "17");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("a/Circle", "b/Circle").apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class.forName("b.Circle", true, loader);
        }
    }

    // ---- (g) what the space can not see outside it ----

    @Test
    public void testAMemberOfTheNestOutsideTheSpaceIsAWarning() throws Exception {
        // the host of a nest in the space, its member left out of the space
        Path classes = ClassFileFixtures.compileDirectory(NEST, "--release", "17");
        ClassSpace space = RenameFixtures.spaceOf(List.of(JarFixtures.file("a/Outer.class", Files.readAllBytes(classes.resolve("a/Outer.class")))));
        Assert.assertNull(space.node("a/Outer$Inner"));

        Renamer lenient = new Renamer(space, RenameOptions.defaults());
        lenient.renameClass("a/Outer", "b/Outer");
        RenameReport report = lenient.apply();

        // the row of NestMembers and the class entry the host names its member through
        Assert.assertFalse(RenameFixtures.codes(report).isEmpty(), report.problems().toString());
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.EXTERNAL_UNKNOWN, problem.toString());
            Assert.assertFalse(problem.isError());
            Assert.assertTrue(problem.location().startsWith("a/Outer@"), problem.location());
            Assert.assertTrue(problem.message().contains("a/Outer$Inner"), problem.message());
        }
        Assert.assertTrue(report.problems().stream().anyMatch(problem -> problem.location().contains("attribute «NestMembers»")),
                report.problems().toString());
        Assert.assertNull(space.node("a/Outer"), "a warning does not block");
    }

    @Test
    public void testWhatTheSpaceCanNotSeeOutsideItIsAnErrorWithStrictExternal() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(NEST, "--release", "17");
        ClassSpace space = RenameFixtures.spaceOf(List.of(JarFixtures.file("a/Outer.class", Files.readAllBytes(classes.resolve("a/Outer.class")))));

        Renamer strict = new Renamer(space, RenameOptions.defaults().strictExternal(true));
        strict.renameClass("a/Outer", "b/Outer");
        RenameReport report = strict.apply();

        Assert.assertFalse(RenameFixtures.codes(report).isEmpty(), report.problems().toString());
        for (RenameProblem problem : report.problems()) {
            Assert.assertEquals(problem.code(), RenameProblem.EXTERNAL_UNKNOWN, problem.toString());
            Assert.assertTrue(problem.isError());
        }
        Assert.assertNotNull(space.node("a/Outer"), "the error blocks the renaming");
    }

    @Test
    public void testASuperclassOutsideTheSpaceIsAWarningForAClassWithDefaultAccessThatMoves() throws Exception {
        // Sub with default access extends q.Base, which is not in the space and not a class of the platform: whether
        // q.Base is sealed and permits Sub in another run-time package can not be told
        Path both = ClassFileFixtures.compileDirectory(Map.of(
                "q/Base.java", "package q; public class Base { }",
                "p/Sub.java", "package p; class Sub extends q.Base { }"), "--release", "8");
        ClassSpace space = RenameFixtures.spaceOf(List.of(JarFixtures.file("p/Sub.class", Files.readAllBytes(both.resolve("p/Sub.class")))));
        Assert.assertNull(space.node("q/Base"));

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/Sub", "moved/Sub");
        RenameReport report = renamer.apply();

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.EXTERNAL_UNKNOWN), report.problems().toString());
        Assert.assertTrue(report.problems().get(0).message().contains("q/Base"), report.problems().get(0).message());
        Assert.assertNull(space.node("p/Sub"));
    }

    // ---- the helpers ----

    private static String described(annotate4j.classfile.structure.ClassFile file, MethodHandleInfo handle) {
        ConstantPoolItem reference = file.getConstantPoolList().get((handle.getReferenceIndex() & 0xFFFF) - 1);
        if (reference instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo ref) {
            return described(file, ref) + "." + named(file, ref);
        }
        return "?";
    }

    private static String fieldDescriptor(annotate4j.classfile.structure.ClassFile file, String name) {
        for (var field : file.getFieldList()) {
            if (name.equals(EditPlan.text(file.getConstantPoolList(), field.getNameIndex() & 0xFFFF))) {
                return EditPlan.text(file.getConstantPoolList(), field.getDescriptorIndex() & 0xFFFF);
            }
        }
        throw new AssertionError("no field " + name);
    }

    /** The index of the first method reference of a class file. */
    private static int firstMethodReference(ClassSpace space, String ofClass) {
        annotate4j.classfile.structure.ClassFile file = RenameFixtures.entry(space, ofClass).classFile();
        for (int i = 0; i < file.getConstantPoolList().size(); i++) {
            if (file.getConstantPoolList().get(i) instanceof annotate4j.classfile.structure.constantpool.MethodRefInfo) {
                return i + 1;
            }
        }
        return -1;
    }

    /** The index in the pool of the class file of the method reference with the owner, the name and the descriptor. */
    private static int methodReference(ClassSpace space, String ofClass, String owner, String name, String descriptor) {
        annotate4j.classfile.structure.ClassFile file = RenameFixtures.entry(space, ofClass).classFile();
        for (int i = 0; i < file.getConstantPoolList().size(); i++) {
            if (file.getConstantPoolList().get(i) instanceof annotate4j.classfile.structure.constantpool.MethodRefInfo reference) {
                if (owner.equals(described(file, reference)) && (name + ":" + descriptor).equals(named(file, reference))) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    private static String described(annotate4j.classfile.structure.ClassFile file, annotate4j.classfile.structure.constantpool.CommonRefInfo ref) {
        return EditPlan.text(file.getConstantPoolList(),
                ((annotate4j.classfile.structure.constantpool.ClassInfo) file.getConstantPoolList().get((ref.getClassIndex() & 0xFFFF) - 1)).getNameIndex() & 0xFFFF);
    }

    private static String named(annotate4j.classfile.structure.ClassFile file, annotate4j.classfile.structure.constantpool.CommonRefInfo ref) {
        annotate4j.classfile.structure.constantpool.NameAndTypeInfo pair =
                (annotate4j.classfile.structure.constantpool.NameAndTypeInfo) file.getConstantPoolList().get((ref.getNameAndTypeIndex() & 0xFFFF) - 1);
        return EditPlan.text(file.getConstantPoolList(), pair.getNameIndex() & 0xFFFF) + ":" + EditPlan.text(file.getConstantPoolList(), pair.getDescriptorIndex() & 0xFFFF);
    }

    /** The first index of the bytes in the array, or -1. */
    private static int indexOf(byte[] array, byte[] bytes) {
        for (int i = 0; i + bytes.length <= array.length; i++) {
            int j = 0;
            while (j < bytes.length && array[i + j] == bytes[j]) {
                j++;
            }
            if (j == bytes.length) {
                return i;
            }
        }
        return -1;
    }

    /** Writes the space to a jar of a temporary directory. */
    private static Path write(ClassSpace space) throws Exception {
        Path jar = Files.createTempDirectory("rename-test").resolve("out.jar");
        space.write(jar);
        return jar;
    }

    /** A loader over a jar and nothing but the platform. */
    private static URLClassLoader loader(Path jar) throws Exception {
        return new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    /** Calls a public method without parameters of a class of the written space and returns what it returns. */
    private static Object invoke(ClassSpace space, String className, String method) throws Exception {
        Path jar = write(space);
        try (URLClassLoader loader = loader(jar)) {
            Class<?> type = Class.forName(className.replace('/', '.'), true, loader);
            Method call = type.getMethod(method);
            return call.invoke(call.getDeclaringClass().getDeclaredConstructor().newInstance());
        }
    }
}
