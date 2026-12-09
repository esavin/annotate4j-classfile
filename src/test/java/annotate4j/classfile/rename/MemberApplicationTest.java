package annotate4j.classfile.rename;

import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The application of the renaming of members (plan task 6.2, items (a) to (i) of the
 * stage file): the {@code NameAndType} entry a member reference is named by — changed in
 * place when it is the only consumer, copied when another reference or a call site reads
 * it —, the method handles of the bootstrap methods, the SAM of
 * {@code LambdaMetafactory}, and what finds a method by its name outside the class files.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class MemberApplicationTest {

    /** Whether the file of the class in the space holds this many {@code NameAndType} entries. */
    static int nameAndTypes(ClassFileEntry entry) {
        int found = 0;
        for (ConstantPoolItem item : entry.classFile().getConstantPoolList()) {
            if (item instanceof NameAndTypeInfo) {
                found++;
            }
        }
        return found;
    }

    /** The name a member reference of the class spells, when it is the only one of the member. */
    static List<String> spelledNames(ClassFileEntry entry) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        ClassFile file = entry.classFile();
        List<ConstantPoolItem> pool = file.getConstantPoolList();
        for (ConstantPoolItem item : pool) {
            if (item instanceof NameAndTypeInfo pair) {
                String name = EditPlan.text(pool, pair.getNameIndex() & 0xFFFF);
                if (name != null) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    // ---- (b) the NameAndType one reference reads alone ----

    /** Whether the reference of a method of the class names the member under the name. */
    static boolean referenceNames(ClassFileEntry entry, String method, String name) {
        return MemberRenameTest.methodBodyNames(entry.classFile(), method, name);
    }

    @Test
    public void testTheExclusiveNameAndTypeIsChangedWithoutANewNameAndType() throws IOException {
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

                            public int another(int x) {
                                return x * 2;
                            }
                        }
                        """), "--release", "8");
        ClassFileEntry entry = RenameFixtures.entry(space, "p/A");
        int before = nameAndTypes(entry);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/A", "helper", "(I)I", "adjusted");
        Assert.assertFalse(renamer.check().hasErrors(), "the report has errors: " + renamer.check().problems());
        renamer.apply();
        Assert.assertEquals(nameAndTypes(entry), before, "no new NameAndType entry");
        Assert.assertTrue(referenceNames(entry, "run", "adjusted"), "the reference names the new name");
    }

    // ---- (c) the NameAndType a member reference and a call site share ----

    @Test
    public void testTheNameAndTypeAMemberReferenceAndACallSiteShareIsCopied() throws IOException {
        byte[] site = SharedPoolFixtures.nameAndTypeOfMemberAndCallSite();
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                annotate4j.classfile.JarFixtures.file("pkg/Site.class", site)));
        ClassFileEntry entry = RenameFixtures.entry(space, "pkg/Site");
        int before = nameAndTypes(entry);
        // the static method m() is renamed; the call site of the lambda keeps its name
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("pkg/Site", "m", "()Lpkg/Site$F;", "wrapped");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        Assert.assertEquals(nameAndTypes(entry), before + 1, "a copy of the NameAndType for the renamed member");
        Assert.assertTrue(spelledNames(entry).contains("m"), "the call site keeps its name");
        Assert.assertTrue(spelledNames(entry).contains("wrapped"), "the member reference names the new name");
    }

    // ---- (d) the reference to the member the superclass declares ----

    @Test
    public void testTheReferenceThroughTheSubclassFollowsTheSuperclassMethod() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Base.java", """
                        package p;

                        public class Base {
                            public String m() {
                                return "base";
                            }
                        }
                        """,
                "p/Sub.java", """
                        package p;

                        public class Sub extends p.Base {
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public String go(p.Sub sub) {
                                return sub.m();
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Base", "m", "()Ljava/lang/String;", "named");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        Assert.assertTrue(referenceNames(RenameFixtures.entry(space, "p/Use"), "go", "named"),
                "the reference through the subclass names the new name");
        // and the invocation runs
        Path jar = Files.createTempDirectory("rename-member").resolve("out.jar");
        space.write(jar);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            Class<?> use = loader.loadClass("p.Use");
            Object instance = use.getDeclaredConstructor().newInstance();
            Class<?> sub = loader.loadClass("p.Sub");
            Object target = sub.getDeclaredConstructor().newInstance();
            Object said = use.getMethod("go", sub).invoke(instance, target);
            Assert.assertEquals(said, "base", "the invocation runs and says what it said");
        }
    }

    // ---- (e) the method handle of the bootstrap methods ----

    @Test
    public void testTheLambdaOfARenamedPrivateMethodRuns() throws Exception {
        // the implementation method of the lambda is private and synthetic; the bootstrap methods refer to it
        // by a method handle, and the lambda runs after the method is renamed
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Lambdas.java", """
                        package p;

                        import java.util.function.IntSupplier;

                        public class Lambdas {
                            public int read() {
                                IntSupplier supplier = () -> secret();
                                return supplier.getAsInt();
                            }

                            private int secret() {
                                return 41;
                            }
                        }
                        """), "--release", "8");
        ClassFileEntry entry = RenameFixtures.entry(space, "p/Lambdas");
        // the implementation method the bootstrap method handles
        String implMethod = implementationMethod(entry);
        Assert.assertNotNull(implMethod, "the bootstrap methods hold the method handle of the lambda");
        String descriptor = implMethod.substring(implMethod.indexOf(':') + 1);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Lambdas", implMethod.substring(0, implMethod.indexOf(':')), descriptor, "hidden");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        renamer.apply();
        // the lambda runs
        Path jar = Files.createTempDirectory("rename-member").resolve("out.jar");
        space.write(jar);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            Class<?> lambdas = loader.loadClass("p.Lambdas");
            Object instance = lambdas.getDeclaredConstructor().newInstance();
            Object said = lambdas.getMethod("read").invoke(instance);
            Assert.assertEquals(said, 41, "the lambda runs and says what it said");
        }
    }

    /** The member the {@code implMethod} of the bootstrap method of the lambda names, {@code name:descriptor}. */
    static String implementationMethod(ClassFileEntry entry) {
        ClassFile file = entry.classFile();
        List<ConstantPoolItem> pool = file.getConstantPoolList();
        for (Attribute attribute : file.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null) {
                for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                    if (bootstrap.getBootstrapArguments() == null || bootstrap.getBootstrapArguments().size() < 2) {
                        continue;
                    }
                    int handle = bootstrap.getBootstrapArguments().get(1) & 0xFFFF;
                    if (handle >= 1 && handle <= pool.size()
                            && pool.get(handle - 1) instanceof annotate4j.classfile.structure.constantpool.MethodHandleInfo methodHandle) {
                        int reference = methodHandle.getReferenceIndex() & 0xFFFF;
                        if (reference >= 1 && reference <= pool.size()
                                && pool.get(reference - 1) instanceof annotate4j.classfile.structure.constantpool.CommonRefInfo ref) {
                            int nat = ref.getNameAndTypeIndex() & 0xFFFF;
                            if (nat >= 1 && nat <= pool.size()
                                    && pool.get(nat - 1) instanceof NameAndTypeInfo pair) {
                                return EditPlan.text(pool, pair.getNameIndex() & 0xFFFF) + ":"
                                        + EditPlan.text(pool, pair.getDescriptorIndex() & 0xFFFF);
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    // ---- (f) the SAM the call site names ----

    @Test
    public void testTheCallSiteOfTheRenamedSamFollowsIt() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();

                            default int run(int times) {
                                return times;
                            }
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public String go() {
                                StringBuilder said = new StringBuilder();
                                Task task = () -> said.append("first");
                                task.run();
                                said.append(task.run(3));
                                return said.toString();
                            }
                        }
                        """), "--release", "17");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Task", "run", "()V", "execute");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertTrue(RenameFixtures.codes(report).contains("W-SAME-NAME-LEFT"),
                "the overload run(int) stays: " + report.problems());
        renamer.apply();
        // the call site of the lambda names the new SAM, and both lambdas run
        ClassFileEntry entry = RenameFixtures.entry(space, "p/Use");
        Assert.assertTrue(spelledNames(entry).contains("execute"), "the call site names the new SAM");
        Path jar = Files.createTempDirectory("rename-member").resolve("out.jar");
        space.write(jar);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            Class<?> use = loader.loadClass("p.Use");
            Object instance = use.getDeclaredConstructor().newInstance();
            Object said = use.getMethod("go").invoke(instance);
            Assert.assertEquals(said, "first3", "the lambdas run and say what they said");
        }
    }

    // ---- (g) what is found by its name outside the class files ----

    @Test
    public void testWhatIsFoundByItsNameOutsideTheClassFiles() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Special.java", """
                        package p;

                        import java.io.ObjectInputStream;
                        import java.io.ObjectOutputStream;
                        import java.io.Serializable;

                        public class Special implements Serializable {
                            public static void main(String[] args) {
                            }

                            public native void nativeWork();

                            private void writeObject(ObjectOutputStream out) {
                            }

                            private void readObject(ObjectInputStream in) {
                            }

                            private Object writeReplace() {
                                return this;
                            }

                            private Object readResolve() {
                                return this;
                            }
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Special", "main", "([Ljava/lang/String;)V", "entry")
                .renameMethod("p/Special", "nativeWork", "()V", "work")
                .renameMethod("p/Special", "writeObject", "(Ljava/io/ObjectOutputStream;)V", "save")
                .renameMethod("p/Special", "readObject", "(Ljava/io/ObjectInputStream;)V", "load")
                .renameMethod("p/Special", "writeReplace", "()Ljava/lang/Object;", "replacement")
                .renameMethod("p/Special", "readResolve", "()Ljava/lang/Object;", "resolution");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        List<String> warnings = RenameFixtures.problems(report, RenameProblem.LOOKED_UP_BY_NAME).stream()
                .map(problem -> problem.message()).toList();
        Assert.assertEquals(warnings.size(), 6, "main, the native method and the four methods of serialization: "
                + warnings);
        // and the implementation method of a serializable lambda
        ClassSpace lambdas = RenameFixtures.space(Map.of(
                "p/Serial.java", """
                        package p;

                        import java.io.Serializable;
                        import java.util.function.Supplier;

                        public class Serial implements Serializable {
                            public Supplier<Integer> make() {
                                return () -> 7;
                            }
                        }
                        """), "--release", "8");
        ClassFileEntry entry = RenameFixtures.entry(lambdas, "p/Serial");
        String implMethod = implementationMethod(entry);
        Assert.assertNotNull(implMethod, "the lambda has an implementation method");
        String name = implMethod.substring(0, implMethod.indexOf(':'));
        String descriptor = implMethod.substring(implMethod.indexOf(':') + 1);
        Renamer impl = new Renamer(lambdas, RenameOptions.defaults());
        impl.renameMethod("p/Serial", name, descriptor, "other");
        RenameReport theirs = impl.check();
        Assert.assertFalse(theirs.hasErrors(), "the report has errors: " + theirs.problems());
        Assert.assertEquals(RenameFixtures.problems(theirs, RenameProblem.LOOKED_UP_BY_NAME).size(), 1,
                "the implementation method of the serializable lambda: " + theirs.problems());
    }

    @Test
    public void testTheClassWithANativeMethodIsFoundByItsName() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Native.java", """
                        package p;

                        public class Native {
                            public native int work(int x);
                        }
                        """), "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/Native", "q/Moved");
        RenameReport report = renamer.check();
        Assert.assertFalse(report.hasErrors(), "the report has errors: " + report.problems());
        Assert.assertEquals(RenameFixtures.problems(report, RenameProblem.LOOKED_UP_BY_NAME).size(), 1,
                "the class declares a native method, which the loader binds by the binary name: " + report.problems());
    }

    // ---- (h) the set of requests, whatever their order ----

    @Test
    public void testTheSetOfRequestsDoesNotDependOnTheirOrder() throws IOException {
        Map<String, String> sources = Map.of(
                "p/A.java", """
                        package p;

                        public class A {
                            private int m(int x) {
                                return x;
                            }

                            public int use(int x) {
                                return m(x);
                            }
                        }
                        """,
                "p/B.java", """
                        package p;

                        public class B {
                            private int x(int y) {
                                return y;
                            }

                            public int use(int y) {
                                return x(y);
                            }
                        }
                        """);
        ClassSpace first = RenameFixtures.space(sources, "--release", "8");
        Renamer one = new Renamer(first, RenameOptions.defaults());
        one.renameMethod("p/A", "m", "(I)I", "q").renameMethod("p/B", "x", "(I)I", "r");
        Assert.assertFalse(one.check().hasErrors(), "the first order: " + one.check().problems());
        one.apply();

        ClassSpace second = RenameFixtures.space(sources, "--release", "8");
        Renamer other = new Renamer(second, RenameOptions.defaults());
        other.renameMethod("p/B", "x", "(I)I", "r").renameMethod("p/A", "m", "(I)I", "q");
        Assert.assertFalse(other.check().hasErrors(), "the second order: " + other.check().problems());
        other.apply();

        Assert.assertEquals(RenameFixtures.bytesOfEveryClass(first).keySet(),
                RenameFixtures.bytesOfEveryClass(second).keySet(), "the two orders rename the same classes");
        for (Map.Entry<String, byte[]> file : RenameFixtures.bytesOfEveryClass(first).entrySet()) {
            Assert.assertTrue(java.util.Arrays.equals(file.getValue(),
                            RenameFixtures.bytesOfEveryClass(second).get(file.getKey())),
                    "the two orders name the same bytes of " + file.getKey());
        }
        // the class of the descriptor and the method in one set: the copy of the NameAndType carries the final descriptor
        Map<String, String> combined = Map.of(
                "p/C.java", """
                        package p;

                        public class C {
                            public p.D make() {
                                return new p.D();
                            }

                            public p.D fetch(p.D d) {
                                return d;
                            }
                        }
                        """,
                "p/D.java", """
                        package p;

                        public class D {
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public p.D go(p.C c) {
                                return c.make();
                            }
                        }
                        """);
        ClassSpace both = RenameFixtures.space(combined, "--release", "8");
        Renamer together = new Renamer(both, RenameOptions.defaults());
        together.renameClass("p/D", "q/E").renameMethod("p/C", "make", "()Lp/D;", "produce");
        RenameReport theirs = together.check();
        Assert.assertFalse(theirs.hasErrors(), "the class and the method in one set: " + theirs.problems());
        together.apply();
        Assert.assertTrue(referenceNames(RenameFixtures.entry(both, "p/Use"), "go", "produce"),
                "the reference names the new method");
        Assert.assertFalse(spelledNames(RenameFixtures.entry(both, "p/Use")).toString().contains("Lp/D;"),
                "no descriptor spells the old class: " + spelledNames(RenameFixtures.entry(both, "p/Use")));
    }

    // ---- (i) the bootstrap the mechanism does not support ----

    @Test
    public void testTheBootstrapTheMechanismDoesNotSupportIsRefused() throws IOException {
        ClassSpace space = RenameFixtures.space(Map.of(
                "p/Task.java", """
                        package p;

                        public interface Task {
                            void run();
                        }
                        """,
                "p/Use.java", """
                        package p;

                        public class Use {
                            public String go() {
                                Task task = () -> System.out.print("");
                                task.run();
                                return "done";
                            }
                        }
                        """), "--release", "17");
        // the bootstrap method of the call site loses its samMethodType: the mechanism can not tell what the
        // SAM of the call site is, and the renaming of the method it would name is refused
        ClassFileEntry entry = RenameFixtures.entry(space, "p/Use");
        ClassFile file = entry.classFile();
        for (Attribute attribute : file.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null) {
                for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                    if (bootstrap.getBootstrapArguments() != null && !bootstrap.getBootstrapArguments().isEmpty()) {
                        bootstrap.getBootstrapArguments().remove(0);
                    }
                }
            }
        }
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameMethod("p/Task", "run", "()V", "execute");
        List<String> codes = RenameFixtures.codes(renamer.check());
        Assert.assertTrue(codes.contains("E-BOOTSTRAP-UNSUPPORTED"),
                "the bootstrap without its samMethodType: " + codes);
    }
}
