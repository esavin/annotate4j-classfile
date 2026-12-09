package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.link.ExternalDeclarationProvider;
import annotate4j.classfile.link.FixedExternals;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The renaming of members (plan task 6.1, items (a) to (e) of the stage file): the frame
 * of the requests — a private method, a field —, the override family of an interface
 * method, the names a member may take, and what the mechanism refuses: a constructor, a
 * constant of an enumeration.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class MemberRenameTest {

    // ---- the frame: a private method and a field ----

    @Test
    public void testAPrivateMethodIsRenamedInItsDeclarationAndInItsReference() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int helper(int x) {
                                return x + 1;
                            }

                            public int run(int x) {
                                return helper(x);
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/A", "helper", "(I)I", "adjusted");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(report.renames().stream()
                        .filter(change -> change.kind().equals(RenameChange.METHOD))
                        .map(RenameChange::newKey).toList(),
                List.of("p/A#adjusted:(I)I"), "the renames of the report");
        Assert.assertEquals(report.renames().get(0).oldKey(), "p/A#helper:(I)I");
        Assert.assertTrue(hasMethodNamed(space, "p/A", "helper"), "the report changes nothing");
        Assert.assertEquals(renamer.apply().renames(), report.renames());
        Assert.assertTrue(hasMethodNamed(space, "p/A", "adjusted"), "the declaration has the new name");
        Assert.assertFalse(hasMethodNamed(space, "p/A", "helper"), "the declaration keeps the old name");
        // the reference of run() names the method by its new name
        ClassFile model = RenameFixtures.entry(space, "p/A").classFile();
        Assert.assertTrue(methodBodyNames(model, "run", "adjusted"), "the reference names the new name");
        Assert.assertFalse(methodBodyNames(model, "run", "helper"), "no place names the old name");
    }

    @Test
    public void testAFieldIsRenamedInItsDeclarationAndInItsReferences() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            public int count;

                            public int read() {
                                return count;
                            }
                        }
                        """,
                "p/B.java", """
                        package p;

                        public class B {
                            public int use(p.A a) {
                                return a.count;
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameField("p/A", "count", "I", "tally");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(report.renames().stream()
                        .filter(change -> change.kind().equals(RenameChange.FIELD))
                        .map(RenameChange::newKey).toList(),
                List.of("p/A#tally:I"), "the renames of the report");
        renamer.apply();
        Assert.assertTrue(hasFieldNamed(space, "p/A", "tally"), "the declaration has the new name");
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/A").classFile(), "read", "tally"),
                "the reference of read() names the new name");
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/B").classFile(), "use", "tally"),
                "the reference of B.use() names the new name");
    }

    // ---- (a) the override family of an interface method ----

    @Test
    public void testARequestForAnInterfaceMethodRenamesTheWholeFamily() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();
                        }
                        """,
                "p/One.java", """
                        package p;

                        public class One implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Two.java", """
                        package p;

                        public class Two implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public void go(p.Task task) {
                                task.run();
                            }
                        }
                        """), "--release", "8");
        // a request for the method of the interface: the family is the three
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Task", "run", "()V", "execute");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(renamesOf(report), List.of("p/One#execute:()V", "p/Task#execute:()V", "p/Two#execute:()V"),
                "the renames of the family, by their keys");
        renamer.apply();
        Assert.assertTrue(hasMethodNamed(space, "p/Task", "execute"), "the interface declares the new name");
        Assert.assertTrue(hasMethodNamed(space, "p/One", "execute"), "the first implementation declares the new name");
        Assert.assertTrue(hasMethodNamed(space, "p/Two", "execute"), "the second implementation declares the new name");
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/Use").classFile(), "go", "execute"),
                "the reference names the new name");

        // a request for the method of one implementation: the same family
        ClassSpace again = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();
                        }
                        """,
                "p/One.java", """
                        package p;

                        public class One implements Task {
                            public void run() {
                            }
                        }
                        """,
                "p/Two.java", """
                        package p;

                        public class Two implements Task {
                            public void run() {
                            }
                        }
                        """), "--release", "8");
        Renamer other = new Renamer(again, RenameOptions.defaults());
        other.renameMethod("p/One", "run", "()V", "execute");
        RenameReport theirs = other.check();
        Assert.assertFalse(theirs.hasErrors(), "the report has errors: " + theirs.problems());
        Assert.assertEquals(renamesOf(theirs), List.of("p/One#execute:()V", "p/Task#execute:()V", "p/Two#execute:()V"),
                "the same family from the implementation");
    }

    // ---- (g) the name a member may take ----

    @Test
    public void testTheNameOfAMemberOfTheSameClassAndDescriptorIsTaken() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int one(int x) {
                                return x;
                            }

                            private int two(int x) {
                                return x;
                            }

                            private long two(long x) {
                                return x;
                            }
                        }
                        """), "--release", "8");
        // the same descriptor in the same class: E-NAME-TAKEN
        Renamer taken = new Renamer(space, RenameOptions.defaults());
        taken.renameMethod("p/A", "one", "(I)I", "two");
        List<String> codes = RenameFixtures.codes(taken.check());
        Assert.assertTrue(codes.contains("E-NAME-TAKEN"), "the same name and descriptor in the class: " + codes);
        // the same name with another descriptor: methods of one name stay
        Renamer over = new Renamer(space, RenameOptions.defaults());
        over.renameMethod("p/A", "one", "(I)I", "second");
        Assert.assertFalse(over.check().hasErrors(), "a name another descriptor holds: " + over.check().problems());
        // the same descriptor in a descendant: E-NAME-TAKEN-IN-HIERARCHY
        ClassSpace family = RenameFixtures.space(Map.of(
                "p/Base.java", """
                        package p;

                        public class Base {
                            private int keep(int x) {
                                return x;
                            }
                        }
                        """,
                "p/Sub.java", """
                        package p;

                        public class Sub extends Base {
                            private int mine(int x) {
                                return x;
                            }
                        }
                        """), "--release", "8");
        Renamer below = new Renamer(family, RenameOptions.defaults());
        below.renameMethod("p/Base", "keep", "(I)I", "mine");
        Assert.assertTrue(RenameFixtures.codes(below.check()).contains("E-NAME-TAKEN-IN-HIERARCHY"),
                "the name a descendant declares: " + below.check().problems());
        Renamer above = new Renamer(family, RenameOptions.defaults());
        above.renameMethod("p/Sub", "mine", "(I)I", "keep");
        Assert.assertTrue(RenameFixtures.codes(above.check()).contains("E-NAME-TAKEN-IN-HIERARCHY"),
                "the name an ancestor declares: " + above.check().problems());
    }

    // ---- (e) a private method may share the name and the descriptor of a method outside ----

    @Test
    public void testAPrivateMethodMayShareTheNameAndDescriptorOfAnExternalMethod() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int size() {
                                return 1;
                            }

                            public int use() {
                                return size();
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/A", "size", "()I", "length");
        RenameReport report = renamer.check();
        // java/lang/Object declares no size(), but java/util/ArrayList does; and no class of the space extends it:
        // the private method overrides nothing, whatever the outside declares
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        Assert.assertTrue(hasMethodNamed(space, "p/A", "length"), "the private method is renamed");
    }

    // ---- (c) what the mechanism does not give ----

    @Test
    public void testWhatTheMechanismDoesNotGive() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            public A() {
                            }

                            public void run() {
                            }
                        }
                        """,
                "p/E.java", """
                        package p;

                        public enum E {
                            X, Y
                        }
                        """), "--release", "8");
        // a constructor is never renamed
        Renamer constructor = new Renamer(space, RenameOptions.defaults());
        constructor.renameMethod("p/A", "<init>", "()V", "make");
        Assert.assertTrue(RenameFixtures.codes(constructor.check()).contains("E-RESERVED-NAME"),
                "a constructor: " + constructor.check().problems());
        // the initializer is never renamed
        Renamer initializer = new Renamer(space, RenameOptions.defaults());
        initializer.renameMethod("p/A", "<clinit>", "()V", "wake");
        Assert.assertTrue(RenameFixtures.codes(initializer.check()).contains("E-RESERVED-NAME"),
                "the initializer: " + initializer.check().problems());
        // the values() of an enumeration is found by the JDK by its name
        Renamer values = new Renamer(space, RenameOptions.defaults());
        values.renameMethod("p/E", "values", "()[Lp/E;", "all");
        Assert.assertTrue(RenameFixtures.codes(values.check()).contains("E-RESERVED-NAME"),
                "the values() of an enumeration: " + values.check().problems());
        // the valueOf(String) of an enumeration as well
        Renamer valueOf = new Renamer(space, RenameOptions.defaults());
        valueOf.renameMethod("p/E", "valueOf", "(Ljava/lang/String;)Lp/E;", "named");
        Assert.assertTrue(RenameFixtures.codes(valueOf.check()).contains("E-RESERVED-NAME"),
                "the valueOf(String) of an enumeration: " + valueOf.check().problems());
        // a field with ACC_ENUM is the constant of an enumeration
        Renamer constant = new Renamer(space, RenameOptions.defaults());
        constant.renameField("p/E", "X", "Lp/E;", "FIRST");
        Assert.assertTrue(RenameFixtures.codes(constant.check()).contains("E-RESERVED-NAME"),
                "the field of a constant of an enumeration: " + constant.check().problems());
    }

    // ---- (b) the physical declarations of a multi-release class ----

    @Test
    public void testAPrivateMethodOfAMultiReleaseClassIsRenamedByItsFile() throws Exception {
        Path base = ClassFileFixtures.compileDirectory(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int helper(int x) {
                                return x + 1;
                            }

                            public int run(int x) {
                                return helper(x);
                            }
                        }
                        """), "--release", "8");
        Path nine = ClassFileFixtures.compileDirectory(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int helper(int x) {
                                return x + 2;
                            }

                            public int run(int x) {
                                return helper(x);
                            }
                        }
                        """), "--release", "9", "-cp", base.toString());
        Path jar = Files.write(Files.createTempDirectory("rename-mr").resolve("mr.jar"),
                JarFixtures.jar()
                        .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                        .addAll(JarFixtures.classFiles(base))
                        .addAll(JarFixtures.versionedClassFiles(nine, 9))
                        .bytes());
        ClassSpace space = RenameFixtures.load(jar);
        Assert.assertEquals(space.node("p/A").files().size(), 2, "the base file and the file of version 9");
        ClassFileEntry baseFile = space.node("p/A").files().get(0);
        ClassFileEntry versioned = space.node("p/A").files().get(1);
        Assert.assertEquals(baseFile.version(), 0, "the base file");
        Assert.assertEquals(versioned.version(), 9, "the file of version 9");
        // the request for one file renames the declaration of that file alone
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod(baseFile, "helper", "(I)I", "adjustedBase");
        renamer.renameMethod(versioned, "helper", "(I)I", "adjustedNine");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(renamesOf(report),
                List.of("p/A@base#adjustedBase:(I)I", "p/A@9#adjustedNine:(I)I"),
                "the two declarations, each named by its file");
        renamer.apply();
        Assert.assertTrue(hasMethodNamed(baseFile, "adjustedBase"), "the base file declares the first name");
        Assert.assertTrue(hasMethodNamed(versioned, "adjustedNine"), "the file of version 9 declares the second name");
        Assert.assertFalse(hasMethodNamed(baseFile, "helper") || hasMethodNamed(versioned, "helper"),
                "no file declares the old name");
        // the field is one member: the request for it renames it in every file
        ClassSpace fieldSpace = RenameFixtures.space(Map.of(
                "p/F.java", """
                        package p;

                        public class F {
                            private int count;
                        }
                        """), "--release", "8");
        Renamer fields = new Renamer(fieldSpace, RenameOptions.defaults());
        fields.renameField("p/F", "count", "I", "tally");
        Assert.assertFalse(fields.check().hasErrors(), "the field: " + fields.check().problems());
        fields.apply();
        Assert.assertTrue(hasFieldNamed(fieldSpace, "p/F", "tally"), "the field is renamed");
    }

    @Test
    public void testARequestThatNamesADivergingMemberWithoutItsFileIsRefused() throws Exception {
        Path base = ClassFileFixtures.compileDirectory(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int helper(int x) {
                                return x + 1;
                            }
                        }
                        """), "--release", "8");
        Path nine = ClassFileFixtures.compileDirectory(Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            public int helper(int x) {
                                return x + 1;
                            }
                        }
                        """), "--release", "9", "-cp", base.toString());
        Path jar = Files.write(Files.createTempDirectory("rename-mr").resolve("mr.jar"),
                JarFixtures.jar()
                        .add(JarFixtures.file("META-INF/MANIFEST.MF", JarFixtures.manifest("Multi-Release: true")))
                        .addAll(JarFixtures.classFiles(base))
                        .addAll(JarFixtures.versionedClassFiles(nine, 9))
                        .bytes());
        ClassSpace space = RenameFixtures.load(jar);
        // the files of the class declare the member differently: the unrefined request is refused (decision D15)
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/A", "helper", "(I)I", "adjusted");
        List<String> codes = RenameFixtures.codes(renamer.check());
        Assert.assertTrue(codes.contains("E-MR-DIVERGES"), "the member the files declare differently: " + codes);
        // the request for one file goes through
        Renamer refined = new Renamer(space, RenameOptions.defaults());
        refined.renameMethod(space.node("p/A").files().get(0), "helper", "(I)I", "adjustedBase");
        Assert.assertFalse(refined.check().hasErrors(), "the declaration of one file: " + refined.check().problems());
    }

    // ---- (d) the method of a class outside the space that the family overrides ----

    @Test
    public void testAFamilyThatOverridesAMethodOfThePlatformIsRefused() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/P.java", """
                        package p;

                        public class P implements Comparable<P> {
                            public int compareTo(P other) {
                                return 0;
                            }
                        }
                        """,
                "p/Q.java", """
                        package p;

                        public class Q extends P {
                            public int compareTo(P other) {
                                return -1;
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/P", "compareTo", "(Lp/P;)I", "order");
        List<String> codes = RenameFixtures.codes(renamer.check());
        Assert.assertTrue(codes.contains("E-EXTERNAL-OVERRIDE"),
                "the family overrides compareTo of java/lang/Comparable: " + codes);
        // a private method that shares the name and the descriptor of a method of the platform is alone
        ClassSpace alone = RenameFixtures.space(Map.of(
                "p/R.java", """
                        package p;

                        public class R {
                            private int compareTo(R other) {
                                return 0;
                            }

                            public int use(R other) {
                                return compareTo(other);
                            }
                        }
                        """), "--release", "8");
        Renamer private_ = new Renamer(alone, RenameOptions.defaults());
        private_.renameMethod("p/R", "compareTo", "(Lp/R;)I", "order");
        Assert.assertFalse(private_.check().hasErrors(),
                "a private method overrides nothing: " + private_.check().problems());
    }

    // ---- (h) what the provider does not know ----

    @Test
    public void testAnAncestorTheProviderDoesNotKnowIsReported() throws Exception {
        // the superclass of the class is a class the provider does not know: whether it declares the method
        // the family would override can not be told
        Path base = ClassFileFixtures.compileDirectory(Map.of(
                "outside/Base.java", """
                        package outside;

                        public class Base {
                            public int run(int x) {
                                return x;
                            }
                        }
                        """), "--release", "8");
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "p/S.java", """
                        package p;

                        public class S extends outside.Base {
                            public int run(int x) {
                                return x + 1;
                            }

                            public int call(int x) {
                                return run(x);
                            }
                        }
                        """), "--release", "8", "-cp", base.toString());
        // the space holds the class of the space alone: its superclass is outside and unknown
        Path jar = Files.write(Files.createTempDirectory("rename-unknown").resolve("u.jar"),
                JarFixtures.jar().addAll(JarFixtures.classFiles(classes)).bytes());
        ClassSpace space = RenameFixtures.load(jar);
        ExternalDeclarationProvider externals = FixedExternals.of();        // knows nothing
        Renamer renamer = new Renamer(space, RenameOptions.defaults(), externals);
        renamer.renameMethod("p/S", "run", "(I)I", "execute");
        List<String> codes = RenameFixtures.codes(renamer.check());
        Assert.assertTrue(codes.contains("W-EXTERNAL-UNKNOWN"),
                "the ancestor outside.Base is unknown to the provider: " + codes);
        Assert.assertFalse(renamer.check().hasErrors(), "a warning does not block: " + codes);
        // with strictExternal(true) the warning is an error
        Renamer strict = new Renamer(space, RenameOptions.defaults().strictExternal(true), externals);
        strict.renameMethod("p/S", "run", "(I)I", "execute");
        Assert.assertTrue(RenameFixtures.codes(strict.check()).contains("E-UNKNOWN-TARGET") == false
                && RenameFixtures.codes(strict.check()).stream().anyMatch(code -> code.equals("W-EXTERNAL-UNKNOWN"))
                && strict.check().hasErrors(), "strictExternal makes the unknown an error: " + strict.check().problems());
    }

    // ---- (i) the field that shadows, and the reference it retargets ----

    @Test
    public void testTheFieldTheRenamingRetargetsIsRefusedAndTheSafeShadowingIsAWarning() throws IOException {
        // Base.x and Sub.y: the reference Sub.x resolves to Base.x; renamed to y it resolves to Sub.y
        ClassSpace retargeted = RenameFixtures.space(Map.of(
                "p/Base.java", """
                        package p;

                        public class Base {
                            public int x;
                        }
                        """,
                "p/Sub.java", """
                        package p;

                        public class Sub extends p.Base {
                            public int y;
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public int read(p.Sub sub) {
                                return sub.x;
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(retargeted, RenameOptions.defaults());
        renamer.renameField("p/Base", "x", "I", "y");
        List<String> codes = RenameFixtures.codes(renamer.check());
        Assert.assertTrue(codes.contains("E-RESOLUTION-CHANGED"),
                "the reference Sub.x would resolve to Sub.y: " + codes);
        // a shadowing that retargets nothing is a warning
        ClassSpace shadowed = RenameFixtures.space(Map.of(
                "p/Base.java", """
                        package p;

                        public class Base {
                            public int x;
                        }
                        """,
                "p/Sub.java", """
                        package p;

                        public class Sub extends p.Base {
                            public int y;

                            public int read() {
                                return y;
                            }
                        }
                        """), "--release", "8");
        Renamer safe = new Renamer(shadowed, RenameOptions.defaults());
        safe.renameField("p/Sub", "y", "I", "x");
        RenameReport report = safe.check();
        Assert.assertFalse(report.hasErrors(), "the safe shadowing: " + report.problems());
        Assert.assertTrue(RenameFixtures.codes(report).contains("W-SHADOWED-FIELD"),
                "the field shadows the field of its ancestor: " + report.problems());
        safe.apply();
        // the reference of read() follows the field
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(shadowed, "p/Sub").classFile(), "read", "x"),
                "the reference names the new name");
        // the name and the descriptor of a field of the same class is taken
        ClassSpace sameClass = RenameFixtures.space(Map.of(
                "p/T.java", """
                        package p;

                        public class T {
                            public int one;
                            public int two;
                        }
                        """), "--release", "8");
        Renamer collision = new Renamer(sameClass, RenameOptions.defaults());
        collision.renameField("p/T", "one", "I", "two");
        Assert.assertTrue(RenameFixtures.codes(collision.check()).contains("E-NAME-TAKEN"),
                "the name and descriptor of a field of the same class: " + collision.check().problems());
    }

    // ---- (k) the selection and the candidates the renaming keeps, or refuses ----

    @Test
    public void testTheSelectionOfASuperclassMethodFollowsTheInterfaceMethod() throws IOException {
        // the invocation of I.m on a C selects Base.m: renaming Base.m brings I.m with it, and the selection is kept
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Base.java", """
                        package p;

                        public class Base {
                            public void m() {
                            }
                        }
                        """,
                "p/I.java", """
                        package p;

                        public interface I {
                            void m();
                        }
                        """,
                "p/C.java", """
                        package p;

                        public class C extends p.Base implements p.I {
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public void go(p.I i) {
                                i.m();
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Base", "m", "()V", "n");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the selection is kept: " + report.problems());
        Assert.assertEquals(new java.util.HashSet<String>(renamesOf(report)),
                new java.util.HashSet<String>(List.of("p/Base#n:()V", "p/I#n:()V")),
                "the superclass method and the interface method it is selected for");
        renamer.apply();
        // the reference of go() names the new name, and the invocation runs
        Assert.assertTrue(methodBodyNames(RenameFixtures.entry(space, "p/Use").classFile(), "go", "n"),
                "the reference names the new name");
        Assert.assertTrue(hasMethodNamed(space, "p/Base", "n") && hasMethodNamed(space, "p/I", "n"),
                "the declarations have the new name");
    }

    @Test
    public void testACandidateSetThatARefusalCanNotKeepIsRefused() throws IOException {
        // J.compareTo and the compareTo of java/lang/Comparable are the candidates of one reference:
        // renaming J.compareTo would leave the outside candidate under its name, and the set is not kept whole
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/J.java", """
                        package p;

                        public interface J {
                            int compareTo(Object other);
                        }
                        """,
                "p/I.java", """
                        package p;

                        public interface I extends p.J, Comparable<Object> {
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public int go(p.I i, Object other) {
                                return i.compareTo(other);
                            }
                        }
                        """), "--release", "8");
        // the reference of go() has both as its candidates: the linker says so
        ClassFileEntry use = RenameFixtures.entry(space, "p/Use");
        boolean candidates = space.linker().resolutions(use).stream()
                .anyMatch(resolution -> resolution.status() == annotate4j.classfile.link.Resolution.Status.CANDIDATES
                        && resolution.targets().size() == 2);
        Assert.assertTrue(candidates, "the reference has two candidates: one of the space and one outside it");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/J", "compareTo", "(Ljava/lang/Object;)I", "order");
        List<String> codes = RenameFixtures.codes(renamer.check());
        Assert.assertTrue(codes.contains("E-AMBIGUOUS-RESOLUTION"),
                "the candidate outside the space can not be renamed: " + codes);
    }

    // ---- helpers ----

    /** Whether the class declares a method under the name, whatever descriptor. */
    static boolean hasMethodNamed(ClassSpace space, String binaryName, String name) {
        return hasMethodNamed(RenameFixtures.entry(space, binaryName), name);
    }

    /** Whether the class file declares a method under the name, whatever descriptor. */
    static boolean hasMethodNamed(ClassFileEntry entry, String name) {
        for (Method method : entry.classFile().getMethodList()) {
            if (name.equals(EditPlan.text(entry.classFile().getConstantPoolList(), method.getNameIndex() & 0xFFFF))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the class declares a field under the name, whatever descriptor. */
    static boolean hasFieldNamed(ClassSpace space, String binaryName, String name) {
        for (Field field : members(space, binaryName).getFieldList()) {
            if (name.equals(fieldName(space, binaryName, field))) {
                return true;
            }
        }
        return false;
    }

    private static ClassFile members(ClassSpace space, String binaryName) {
        ClassFileEntry entry = RenameFixtures.entry(space, binaryName);
        return entry.classFile();
    }

    private static String methodName(ClassSpace space, String binaryName, Method method) {
        return text(space, binaryName, method.getNameIndex());
    }

    private static String fieldName(ClassSpace space, String binaryName, Field field) {
        return text(space, binaryName, field.getNameIndex());
    }

    private static String text(ClassSpace space, String binaryName, short index) {
        ClassFile model = RenameFixtures.entry(space, binaryName).classFile();
        return EditPlan.text(model.getConstantPoolList(), index & 0xFFFF);
    }

    /**
     * Whether the body of a method of a class holds a member reference that names the
     * member under the name: any reference — a field or a method — whose
     * {@code CONSTANT_NameAndType_info} entry spells the name.
     */
    static boolean methodBodyNames(ClassFile model, String method, String name) {
        annotate4j.classfile.structure.attribute.CodeAttribute code = null;
        for (Method member : model.getMethodList()) {
            String memberName = EditPlan.text(model.getConstantPoolList(), member.getNameIndex() & 0xFFFF);
            if (method.equals(memberName) && member.getAttributeList() != null) {
                for (annotate4j.classfile.structure.attribute.Attribute attribute : member.getAttributeList()) {
                    if (attribute instanceof annotate4j.classfile.structure.attribute.CodeAttribute found) {
                        code = found;
                    }
                }
            }
        }
        if (code == null || code.getOperationList() == null || code.getOperationList().getOperations() == null) {
            return false;
        }
        List<annotate4j.classfile.structure.constantpool.ConstantPoolItem> pool = model.getConstantPoolList();
        for (annotate4j.classfile.structure.operation.Operation operation : code.getOperationList().getOperations()) {
            Integer reference = operand(operation);
            if (reference == null || reference < 1 || reference > pool.size()
                    || !(pool.get(reference - 1) instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo ref)) {
                continue;
            }
            int nat = ref.getNameAndTypeIndex() & 0xFFFF;
            if (nat >= 1 && nat <= pool.size()
                    && pool.get(nat - 1) instanceof annotate4j.classfile.structure.constantpool.NameAndTypeInfo pair) {
                String spelled = EditPlan.text(pool, pair.getNameIndex() & 0xFFFF);
                if (name.equals(spelled)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The operand of the operations that address a member reference, or {@code null}. */
    private static Integer operand(annotate4j.classfile.structure.operation.Operation operation) {
        if (operation instanceof annotate4j.classfile.structure.operation.GetfieldOperation get) {
            return get.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.PutfieldOperation put) {
            return put.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.GetstaticOperation get) {
            return get.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.PutstaticOperation put) {
            return put.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokevirtualOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokespecialOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokestaticOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        if (operation instanceof annotate4j.classfile.structure.operation.InvokeinterfaceOperation invoke) {
            return invoke.getIndex() & 0xFFFF;
        }
        return null;
    }

    /** The new keys of the METHOD and FIELD renames of a report, in their order. */
    static List<String> renamesOf(RenameReport report) {
        List<String> keys = new java.util.ArrayList<String>();
        for (RenameChange change : report.renames()) {
            if (change.kind().equals(RenameChange.METHOD) || change.kind().equals(RenameChange.FIELD)) {
                keys.add(change.newKey());
            }
        }
        return keys;
    }
}
