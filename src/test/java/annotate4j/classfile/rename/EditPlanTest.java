package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The plan of a set of requests over the texts of the class files (plan task 5.1): the
 * name of a class is rewritten inside every descriptor that has the class as its type,
 * in place when the entry is read as a type and as nothing else and by a copy the sites
 * are pointed at otherwise; the decision and the interning of the entries follow the
 * final state of the pool, not the order of the requests; a pool that can not hold the
 * entries the plan adds is {@code E-POOL-OVERFLOW} before anything changes; a text that
 * needs more than 65 535 bytes is {@code E-UTF8-TOO-LONG}, never an
 * {@code IllegalArgumentException}; the paths of the output are checked before anything
 * changes; and a failure in the middle of the application takes every change back — the
 * models, their bytes, the keys of the nodes, the flags of the entries and the stamp of
 * the space.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class EditPlanTest {

    /** A class whose field and methods have another class of the space as their type. */
    static final Map<String, String> TYPED = Map.of(
            "q/B.java", """
                    package q;

                    public class B {
                        public int n;
                    }
                    """,
            "p/A.java", """
                    package p;

                    import q.B;

                    public class A {
                        public B b;
                        public B[] many;
                        public static B make() {
                            return new B();
                        }
                        public B pick(B x, B y) {
                            return x.n > y.n ? x : y;
                        }
                    }
                    """);

    // ---- the texts: a class inside descriptors ----

    @Test
    public void testAClassIsRenamedInsideEveryDescriptorOfTheFilesThatNameIt() throws Exception {
        ClassSpace space = RenameFixtures.space(TYPED, "--release", "8");
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("q/B", "r/New");
        RenameReport report = renamer.apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());

        ClassFile a = RenameFixtures.entry(space, "p/A").classFile();
        Assert.assertEquals(descriptor(a, field(a, "b")), "Lr/New;");
        Assert.assertEquals(descriptor(a, field(a, "many")), "[Lr/New;");
        Assert.assertEquals(descriptor(a, method(a, "make")), "()Lr/New;");
        Assert.assertEquals(descriptor(a, method(a, "pick")), "(Lr/New;Lr/New;)Lr/New;");
        ClassFile b = RenameFixtures.entry(space, "r/New").classFile();
        Assert.assertEquals(descriptor(b, field(b, "n")), "I", "a descriptor without the class is left as it is");
        Assert.assertNull(space.node("q/B"));
        Assert.assertNotNull(space.node("r/New"));
    }

    @Test
    public void testATextIsChangedInPlaceWhenItIsReadAsATypeAndAsNothingElseAndCopiedOtherwise() throws Exception {
        // the class q/B spells its own binary name as a string constant: the entry of the name is read as a
        // class name and as a string, so the class entry is pointed at a copy; the descriptor Lq/B; of the
        // field of p/A is read as a type only and is changed in place
        ClassSpace space = RenameFixtures.space(Map.of(
                "q/B.java", """
                        package q;

                        public class B {
                            public static final String NAME = "q/B";
                        }
                        """,
                "p/A.java", """
                        package p;

                        import q.B;

                        public class A {
                            public B b;
                        }
                        """), "--release", "8");
        ClassFileEntry a = RenameFixtures.entry(space, "p/A");
        ClassFileEntry b = RenameFixtures.entry(space, "q/B");
        ClassFile modelA = a.classFile();
        int descriptor = field(modelA, "b").getDescriptorIndex() & 0xFFFF;
        int sizeA = modelA.getConstantPoolList().size();
        int sizeB = b.classFile().getConstantPoolList().size();

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("q/B", "r/New");
        RenameReport report = renamer.apply();
        Assert.assertFalse(report.hasErrors(), report.problems().toString());

        // in place: the field still points at the entry, which says the new descriptor; nothing was added
        Assert.assertEquals(field(modelA, "b").getDescriptorIndex() & 0xFFFF, descriptor);
        Assert.assertEquals(EditPlan.text(modelA.getConstantPoolList(), descriptor), "Lr/New;");
        Assert.assertEquals(modelA.getConstantPoolList().size(), sizeA, "the pool of p/A holds what it held");
        // by copy: the class entry of q/B is pointed at the entry of the new name; the string keeps its text
        ClassFile modelB = b.classFile();
        Assert.assertEquals(modelB.getConstantPoolList().size(), sizeB + 1, "one entry: the new name of the class");
        Assert.assertEquals(className(modelB, modelB.getThisClassIndex() & 0xFFFF), "r/New");
        Assert.assertEquals(stringConstants(modelB), Set.of("q/B"), "the string constant that shared the entry keeps its text");
    }

    @Test
    public void testADescriptorAStringConstantSharesIsCopiedForTheTypeAndLeftForTheString() throws Exception {
        // one entry is the descriptor of the field d and the string constant the method loads
        ClassFileBuilder builder = new ClassFileBuilder();
        int shared = builder.utf8("Lp/D;");
        int string = builder.string(shared);
        builder.field(0x0001, "d", "Ljava/lang/Object;");
        builder.method(0x0001, "name", "()Ljava/lang/String;").code(new byte[]{0x12, (byte) string, (byte) 0xb0});
        ClassFile built = ClassFileFixtures.load(builder.build(52, 0));
        for (Field field : built.getFieldList()) {
            field.setDescriptorIndex((short) shared);
        }
        byte[] sample = dump(built);
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("p/D.class", RenameFixtures.compiled("p/D", "package p; public class D { }", "--release", "8")),
                JarFixtures.file("sample/Sample.class", sample)));
        ClassFile model = RenameFixtures.entry(space, "sample/Sample").classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        int size = pool.size();
        Assert.assertEquals(stringConstants(model), Set.of("Lp/D;"), "the precondition: the string constant spells the descriptor");

        new Renamer(space, RenameOptions.defaults()).renameClass("p/D", "q/D").apply();

        Assert.assertEquals(pool.size(), size + 1, "the pool gains the entry of the new descriptor");
        Assert.assertEquals(descriptor(model, field(model, "d")), "Lq/D;");
        Assert.assertEquals(field(model, "d").getDescriptorIndex() & 0xFFFF, size + 1, "the field is pointed at the copy");
        Assert.assertEquals(EditPlan.text(pool, shared), "Lp/D;", "the shared entry is left as it is");
        Assert.assertEquals(stringConstants(model), Set.of("Lp/D;"), "the string constant keeps its text");
    }

    // ---- the decision and the interning follow the final state of the pool ----

    @Test
    public void testTheDecisionInPlaceOrByCopyDoesNotDependOnTheOrderOfTheRequests() throws Exception {
        Map<String, String> sources = Map.of(
                "q/B.java", """
                        package q;

                        public class B {
                            public static final String NAME = "q/B";
                        }
                        """,
                "r/C.java", """
                        package r;

                        public class C {
                            public static final String NAME = "r/C";
                        }
                        """,
                "p/A.java", """
                        package p;

                        import q.B;
                        import r.C;

                        public class A {
                            public B b;
                            public C c;
                            public static String names() {
                                return B.NAME + C.NAME;
                            }
                        }
                        """);
        Path jar = RenameFixtures.jar(sources, "--release", "8");
        ClassSpace first = RenameFixtures.load(jar);
        ClassSpace second = RenameFixtures.load(jar);
        assertSameBytes(RenameFixtures.bytesOfEveryClass(second), RenameFixtures.bytesOfEveryClass(first));

        new Renamer(first, RenameOptions.defaults()).renameClass("q/B", "x/B").renameClass("r/C", "y/C").apply();
        new Renamer(second, RenameOptions.defaults()).renameClass("r/C", "y/C").renameClass("q/B", "x/B").apply();

        assertSameBytes(RenameFixtures.bytesOfEveryClass(second), RenameFixtures.bytesOfEveryClass(first));
        Assert.assertEquals(RenameFixtures.bytesOfEveryClass(first).keySet().size(), 3);
    }

    @Test
    public void testASiteWantingATextIsPointedAtAnEntryWhoseFinalTextIsThatText() throws Exception {
        // two class entries of one pool name p/D: the first through an entry nothing else reads, the second
        // through an entry a string constant shares. The first entry is changed in place and the second class
        // entry is pointed at it: the pool gains nothing, and the string keeps the old name.
        ClassFileBuilder builder = new ClassFileBuilder();
        int alone = builder.utf8("p/D");
        int firstClass = builder.classEntry(alone);
        int shared = builder.utf8("p/D");
        int string = builder.string(shared);
        int secondClass = builder.classEntry(shared);
        builder.field(0x0001, "d", "Lp/D;");
        builder.method(0x0001, "name", "()Ljava/lang/String;").code(new byte[]{0x12, (byte) string, (byte) 0xb0});
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("p/D.class", RenameFixtures.compiled("p/D", "package p; public class D { }", "--release", "8")),
                JarFixtures.file("sample/Sample.class", builder.build(52, 0))));
        ClassFileEntry entry = RenameFixtures.entry(space, "sample/Sample");
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        int size = pool.size();
        Assert.assertEquals(((ClassInfo) pool.get(firstClass - 1)).getNameIndex() & 0xFFFF, alone);
        Assert.assertEquals(((ClassInfo) pool.get(secondClass - 1)).getNameIndex() & 0xFFFF, shared);

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/D", "q/D");
        Assert.assertEquals(planOf(renamer, entry).additions(), 0, "the plan adds nothing to the pool of the sample");
        renamer.apply();

        Assert.assertEquals(pool.size(), size, "the pool gains nothing: the entry changed in place is the copy");
        Assert.assertEquals(EditPlan.text(pool, alone), "q/D");
        Assert.assertEquals(EditPlan.text(pool, shared), "p/D", "the string keeps its text");
        Assert.assertEquals(((ClassInfo) pool.get(firstClass - 1)).getNameIndex() & 0xFFFF, alone);
        Assert.assertEquals(((ClassInfo) pool.get(secondClass - 1)).getNameIndex() & 0xFFFF, alone,
                "the second class entry is pointed at the entry changed in place, whose final text is the new name");
        Assert.assertEquals(descriptor(model, field(model, "d")), "Lq/D;");
        Assert.assertEquals(stringConstants(model), Set.of("p/D"));
        Assert.assertTrue(entry.isChanged());
    }

    // ---- nothing changes on an error ----

    @Test
    public void testAFullPoolThatCanNotHoldTheEntryTheLastFileNeedsIsAPoolOverflowAndNothingChanges() throws Exception {
        byte[] high = RenameFixtures.compiled("p/High", "package p; public interface High { }", "--release", "8");
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("p/High.class", high),
                JarFixtures.file("sample/Sample.class", FullPoolClass.bytes("p/High"))));
        ClassFileEntry sample = RenameFixtures.entry(space, "sample/Sample");
        Assert.assertEquals(sample.classFile().getConstantPoolList().size(), PoolEditor.MAX_POSITIONS, "the pool is full");
        Assert.assertEquals(RenameFixtures.entry(space, "sample/Sample").outputPath(), "sample/Sample.class");
        Assert.assertTrue(space.entries().indexOf(sample) > space.entries().indexOf(RenameFixtures.entry(space, "p/High")),
                "the full pool is in the last file of the space");
        long stamp = space.versionStamp();
        Map<String, byte[]> bytes = RenameFixtures.bytesOfEveryClass(space);

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/High", "p/Low");
        // apply() without a check: the plan is built, the last file can not take its entry, nothing is applied
        RenameReport report = renamer.apply();

        // the constant «p/High» the constructor loads is reported too (plan task 5.6): the errors are what blocks the set
        Assert.assertEquals(RenameFixtures.codes(report).stream().filter(code -> code.startsWith("E-")).toList(),
                List.of(RenameProblem.POOL_OVERFLOW), report.problems().toString());
        RenameProblem problem = RenameFixtures.problems(report, RenameProblem.POOL_OVERFLOW).get(0);
        Assert.assertTrue(problem.isError());
        Assert.assertTrue(problem.location().startsWith("sample/Sample@"), problem.location());
        Assert.assertTrue(problem.message().contains("65 534"), problem.message());
        Assert.assertEquals(space.versionStamp(), stamp);
        assertNothingChanged(space, bytes);
        Assert.assertNotNull(space.node("p/High"));
        Assert.assertNull(space.node("p/Low"));
        Assert.assertEquals(RenameFixtures.codes(renamer.check()).stream().filter(code -> code.startsWith("E-")).toList(),
                List.of(RenameProblem.POOL_OVERFLOW), "the requests stay for the analysis");
    }

    @Test
    public void testAFailureInTheMiddleOfTheApplicationTakesEveryChangeBack() throws Exception {
        ClassSpace space = RenameFixtures.space(RenamerTest.SOURCES);
        long stamp = space.versionStamp();
        Map<String, byte[]> bytes = RenameFixtures.bytesOfEveryClass(space);
        ClassFileEntry foo = RenameFixtures.entry(space, "pkg/Foo");
        ClassFileEntry bar = RenameFixtures.entry(space, "pkg/Bar");
        ClassFile modelFoo = foo.classFile();
        ClassFile modelBar = bar.classFile();
        List<ConstantPoolItem> poolBar = modelBar.getConstantPoolList();
        int[] applied = {0};

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Foo", "pkg/New");
        renamer.hook(new Renamer.Hook() {
            @Override
            public void afterFile(ClassFileEntry entry) {
                // the failure comes after the second file of the plan was applied
                if (++applied[0] == 2) {
                    throw new IllegalStateException("injected after " + entry.binaryName());
                }
            }
        });
        IllegalStateException injected = Assert.expectThrows(IllegalStateException.class, renamer::apply);
        // the files of the space in its order: pkg/Bar, then pkg/Foo, which says its new name once it is applied
        Assert.assertEquals(injected.getMessage(), "injected after pkg/New");

        Assert.assertEquals(applied[0], 2, "two files were changed before the failure");
        Assert.assertEquals(space.versionStamp(), stamp, "the stamp is what it was");
        Assert.assertNotNull(space.node("pkg/Foo"), "the node is still under its old name");
        Assert.assertSame(RenameFixtures.entry(space, "pkg/Foo"), foo);
        Assert.assertSame(RenameFixtures.entry(space, "pkg/Foo").classFile(), modelFoo, "the very model");
        Assert.assertSame(RenameFixtures.entry(space, "pkg/Bar").classFile(), modelBar);
        Assert.assertSame(modelBar.getConstantPoolList(), poolBar, "the very list of the pool");
        assertNothingChanged(space, bytes);
        Assert.assertFalse(renamer.check().hasErrors(), "the requests stay for the analysis");

        // without the failure the same requests go through
        Renamer again = new Renamer(space, RenameOptions.defaults());
        again.renameClass("pkg/Foo", "pkg/New");
        Assert.assertFalse(again.apply().hasErrors());
        Assert.assertNull(space.node("pkg/Foo"));
    }

    // ---- the limit of a text ----

    @Test
    public void testASignatureThatNeedsMoreThan65535BytesIsAUtf8TooLongProblem() throws Exception {
        ClassSpace space = RenameFixtures.space(Map.of(
                "x/Y.java", """
                        package x;

                        public interface Y<T> {
                            void accept(T value);
                        }
                        """,
                "p/C.java", """
                        package p;

                        import x.Y;

                        public class C implements Y<String> {
                            public void accept(String value) {
                            }
                        }
                        """), "--release", "8");
        long stamp = space.versionStamp();
        Map<String, byte[]> bytes = RenameFixtures.bytesOfEveryClass(space);
        // the name fits a Utf8 entry (65 500 bytes); the class signature of C, which names the class once more
        // behind java/lang/Object and with the argument of the interface, does not
        String longName = "n/" + "b".repeat(65498);
        Assert.assertTrue(longName.length() < 65535, "ASCII: as many bytes as characters");
        Assert.assertTrue(space.linker().file(RenameFixtures.entry(space, "p/C")).sites().stream()
                .anyMatch(site -> site.kind() == annotate4j.classfile.link.SiteKind.SIGNATURE), "the class has a signature");

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("x/Y", longName);
        RenameReport report;
        try {
            report = renamer.check();
        } catch (IllegalArgumentException escaped) {
            throw new AssertionError("the limit is a problem of the report, not an exception: " + escaped, escaped);
        }

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.UTF8_TOO_LONG), report.problems().toString());
        RenameProblem problem = report.problems().get(0);
        Assert.assertTrue(problem.isError());
        Assert.assertTrue(problem.location().startsWith("p/C@") && problem.location().endsWith("attribute «Signature»"),
                "the address of the signature: " + problem.location());
        Assert.assertTrue(problem.message().contains("65 535"), problem.message());
        Assert.assertEquals(space.versionStamp(), stamp);
        assertNothingChanged(space, bytes);
    }

    // ---- the paths of the output ----

    @Test
    public void testANewNameWhoseCanonicalPathIsTakenByAnUnchangedEntryIsANameTaken() throws Exception {
        // a class stored under a path that is not its own: odd/Stored lies in x/Foo.class
        byte[] stored = RenameFixtures.compiled("odd/Stored", "package odd; public class Stored { }", "--release", "8");
        byte[] baz = RenameFixtures.compiled("a/Baz", "package a; public class Baz { }", "--release", "8");
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("x/Foo.class", stored),
                JarFixtures.file("a/Baz.class", baz)));
        long stamp = space.versionStamp();

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("a/Baz", "x/Foo");
        RenameReport report = renamer.check();

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_TAKEN), report.problems().toString());
        RenameProblem problem = report.problems().get(0);
        Assert.assertTrue(problem.message().contains("x/Foo.class"), problem.message());
        Assert.assertTrue(problem.location().startsWith("odd/Stored@"), "the address of the entry that is there: "
                + problem.location());
        Assert.assertEquals(space.versionStamp(), stamp);
        Assert.assertNotNull(space.node("a/Baz"));
    }

    @Test
    public void testANewNameUnderMetaInfVersionsIsANameInvalid() throws Exception {
        ClassSpace space = RenameFixtures.space(RenamerTest.SOURCES);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("pkg/Other", "META-INF/versions/9/Other");
        RenameReport report = renamer.check();
        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.NAME_INVALID), report.problems().toString());
        Assert.assertTrue(report.problems().get(0).message().contains("META-INF/versions/"), report.problems().get(0).message());
    }

    // ---- the helpers ----

    private static String descriptor(ClassFile file, Field field) {
        return EditPlan.text(file.getConstantPoolList(), field.getDescriptorIndex() & 0xFFFF);
    }

    private static String descriptor(ClassFile file, Method method) {
        return EditPlan.text(file.getConstantPoolList(), method.getDescriptorIndex() & 0xFFFF);
    }

    private static Field field(ClassFile file, String name) {
        for (Field field : file.getFieldList()) {
            if (name.equals(EditPlan.text(file.getConstantPoolList(), field.getNameIndex() & 0xFFFF))) {
                return field;
            }
        }
        throw new AssertionError("no field " + name);
    }

    private static Method method(ClassFile file, String name) {
        for (Method method : file.getMethodList()) {
            if (name.equals(EditPlan.text(file.getConstantPoolList(), method.getNameIndex() & 0xFFFF))) {
                return method;
            }
        }
        throw new AssertionError("no method " + name);
    }

    /** The texts of the string constants of a class file: one for every {@code CONSTANT_String_info} entry of its pool. */
    private static Set<String> stringConstants(ClassFile file) {
        Set<String> texts = new LinkedHashSet<String>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof StringInfo string) {
                texts.add(EditPlan.text(file.getConstantPoolList(), string.getStringIndex() & 0xFFFF));
            }
        }
        return texts;
    }

    private static String className(ClassFile file, int classIndex) {
        ClassInfo classInfo = (ClassInfo) file.getConstantPoolList().get(classIndex - 1);
        return EditPlan.text(file.getConstantPoolList(), classInfo.getNameIndex() & 0xFFFF);
    }

    /** The plan of the renamer for one class file of its space. */
    private static FilePlan planOf(Renamer renamer, ClassFileEntry entry) {
        for (FilePlan file : renamer.plan().files()) {
            if (file.entry() == entry) {
                return file;
            }
        }
        throw new AssertionError("the plan does not change " + entry.binaryName());
    }

    private static byte[] dump(ClassFile model) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            new EntrySizeDumpBuilder(out).dump(model);
        } catch (FieldWriteException e) {
            throw new IllegalStateException("the model can not be written", e);
        }
        return out.toByteArray();
    }

    /** Two spaces write every class file under the same name to the same bytes. */
    private static void assertSameBytes(Map<String, byte[]> actual, Map<String, byte[]> expected) {
        Assert.assertEquals(actual.keySet(), expected.keySet());
        for (Map.Entry<String, byte[]> entry : expected.entrySet()) {
            Assert.assertTrue(Arrays.equals(actual.get(entry.getKey()), entry.getValue()),
                    entry.getKey() + " is written to the same bytes");
        }
    }

    private static void assertNothingChanged(ClassSpace space, Map<String, byte[]> bytes) {
        assertSameBytes(RenameFixtures.bytesOfEveryClass(space), bytes);
        for (var stored : space.entries()) {
            if (stored instanceof ClassFileEntry file) {
                Assert.assertFalse(file.isChanged(), file.binaryName() + " is not marked as changed");
            }
        }
    }

    /**
     * A class file whose constant pool is full — {@value PoolEditor#MAX_POSITIONS} entries
     * — for the test of the limit of a plan: {@code sample/Sample}, implementing the
     * interface twice through one class entry, and loading the binary name of the
     * interface as a string constant in its constructor, so that the entry of the name is
     * shared and a renaming of the interface needs an entry the pool can not hold.
     * Everywhere else a {@code Utf8} filler stands.
     */
    public static final class FullPoolClass {

        private static final int THIS_CLASS = 2;
        private static final int INTERFACE = 6;
        private static final int STRING = 7;
        private static final int CODE = 8;
        private static final int INIT = 9;
        private static final int NO_ARGS = 10;

        public static byte[] bytes(String interfaceName) throws IOException {
            List<byte[]> entries = new ArrayList<byte[]>(PoolEditor.MAX_POSITIONS);
            entries.add(utf8("sample/Sample"));
            entries.add(classInfo(1));
            entries.add(utf8("java/lang/Object"));
            entries.add(classInfo(3));
            entries.add(utf8(interfaceName));
            entries.add(classInfo(5));
            entries.add(stringInfo(5));
            entries.add(utf8("Code"));
            entries.add(utf8("<init>"));
            entries.add(utf8("()V"));
            while (entries.size() < PoolEditor.MAX_POSITIONS) {
                entries.add(utf8("f" + (entries.size() + 1)));
            }
            Assert.assertEquals(INTERFACE, 6);
            Assert.assertEquals(STRING, 7);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(out);
            data.writeInt(0xCAFEBABE);
            data.writeShort(0);                   // minor_version
            data.writeShort(52);                  // major_version
            data.writeShort(PoolEditor.MAX_POSITIONS + 1);
            for (byte[] entry : entries) {
                data.write(entry);
            }
            data.writeShort(0x0021);              // access_flags: public, super
            data.writeShort(THIS_CLASS);
            data.writeShort(4);                   // java/lang/Object
            data.writeShort(2);                   // interfaces_count
            data.writeShort(INTERFACE);
            data.writeShort(INTERFACE);
            data.writeShort(0);                   // fields_count
            data.writeShort(1);                   // methods_count
            data.writeShort(0x0001);              // public
            data.writeShort(INIT);
            data.writeShort(NO_ARGS);
            data.writeShort(1);                   // attributes_count
            byte[] code = {(byte) 0x12, (byte) STRING, (byte) 0x57, (byte) 0xb1};    // ldc, pop, return
            data.writeShort(CODE);
            data.writeInt(12 + code.length);
            data.writeShort(2);                   // max_stack
            data.writeShort(1);                   // max_locals
            data.writeInt(code.length);
            data.write(code);
            data.writeShort(0);                   // exception_table_length
            data.writeShort(0);                   // attributes_count of the Code attribute
            data.writeShort(0);                   // attributes_count of the class
            return out.toByteArray();
        }

        private static byte[] utf8(String text) throws IOException {
            return entry(data -> {
                data.writeByte(1);
                data.writeShort(text.length());
                data.write(text.getBytes("ISO-8859-1"));
            });
        }

        private static byte[] classInfo(int nameIndex) throws IOException {
            return entry(data -> {
                data.writeByte(7);
                data.writeShort(nameIndex);
            });
        }

        private static byte[] stringInfo(int stringIndex) throws IOException {
            return entry(data -> {
                data.writeByte(8);
                data.writeShort(stringIndex);
            });
        }

        private interface Writer {

            void write(DataOutputStream data) throws IOException;
        }

        private static byte[] entry(Writer writer) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writer.write(new DataOutputStream(out));
            return out.toByteArray();
        }
    }
}
