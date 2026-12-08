package annotate4j.classfile.rename;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.JarFixtures;
import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.annotation.ClassInfoIndex;
import annotate4j.classfile.structure.annotation.ConstValueIndex;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The application of a class renaming (plan task 5.2, items (a) to (e) of the stage
 * file): the rows of the {@code InnerClasses} attribute of every file that names a
 * renamed nested, local or anonymous class; the descriptor of an array of a class a
 * class entry is named by; the return descriptors of the class literals of an annotation,
 * the void descriptor among them; a string constant that spells the old name of a class;
 * the suffix form of a signature of a nested class; a file that names nothing renamed;
 * an attribute the specification does not define; and a text of a type site that the
 * grammar does not read.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ClassRenameTest {

    /** A class with a member class, a static member class, a local class and two anonymous classes, and a class that uses the member class. */
    static final Map<String, String> NESTED = Map.of(
            "pkg/Outer.java", """
                    package pkg;

                    public class Outer {
                        public class Inner {
                        }

                        public static class Static {
                        }

                        public void run() {
                            class Local {
                            }
                            Runnable first = new Runnable() {
                                public void run() {
                                }
                            };
                            Object second = new Object() {
                            };
                        }
                    }
                    """,
                    "pkg/Use.java", """
                    package pkg;

                    import pkg.Outer.Inner;

                    public class Use {
                        public Inner inner;
                        public Outer outer;
                    }
                    """);

    // ---- (a) the InnerClasses attribute ----

    @Test
    public void testTheSimpleNameOfARenamedNestedClass() {
        // a member class: the suffix after the last dollar of the new name
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$Inner", "Inner", "pkg/Inner2"), "Inner2");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$Inner", "Inner", "moved/Outer$Thing"), "Thing");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$Inner", "Inner", "pkg/Other$Inner"), "Inner");
        // the own name of the class did not change: the row keeps what it said
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$Inner", "Inner", "moved/Outer$Inner"), "Inner");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer", "Outer", "moved/pkg/Outer"), "Outer");
        // a name without a dollar
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer", "Outer", "pkg/Other"), "Other");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer", "Outer", "a/b/C"), "C");
        // a local class: javac writes Outer$1Local in the binary name and Local in the row; the leading number
        // of the new name is dropped the same way
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$1Local", "Local", "moved/Outer$1Local"), "Local");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$1Local", "Local", "pkg/Outer$7Local"), "Local");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$1Local", "Local", "pkg/Other$Local"), "Local");
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$1Local", "Local", "pkg/Other$2Thing"), "Thing");
        // a member class whose name starts with digits is no local class: the digits stay
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$2Times", "2Times", "pkg/Other$3Times"), "3Times");
        // a deeper nesting: the suffix after the last dollar
        Assert.assertEquals(InnerNames.simpleName("pkg/Outer$Inner$Leaf", "Leaf", "x/Y$Z$Green"), "Green");
    }

    @Test
    public void testTheInnerClassesRowsOfEveryFileNameTheNewSimpleNameOfARenamedNestedClass() throws Exception {
        ClassSpace space = RenameFixtures.space(NESTED, "--release", "8");
        Assert.assertNotNull(space.node("pkg/Outer$Inner"));
        Assert.assertNotNull(space.node("pkg/Outer$Static"));
        Assert.assertEquals(space.classes().size(), 7, "Outer, Inner, Static, Local, the two anonymous classes and Use");

        new Renamer(space, RenameOptions.defaults())
                .renameClass("pkg/Outer$Inner", "moved/Outer$Thing")
                .renameClass("pkg/Outer$Static", "moved/Static2")
                .renameClass("pkg/Outer", "pkg/Other")
                .apply();

        // the row of the member class in the file of the outer class and in the file that uses it
        Assert.assertEquals(innerName(space, "pkg/Other", "moved/Outer$Thing"), "Thing");
        Assert.assertEquals(innerName(space, "pkg/Use", "moved/Outer$Thing"), "Thing");
        Assert.assertEquals(innerName(space, "pkg/Other", "moved/Static2"), "Static2");
        // a top-level class has no row of its own: the row of a member class names it as the outer class, in the
        // file that uses the member class and in the file of the member class itself
        InnerClass row = row(space, "pkg/Use", "moved/Outer$Thing");
        Assert.assertEquals(className(space, "pkg/Use", row.getOuterClassInfoIndex() & 0xFFFF), "pkg/Other");
        Assert.assertEquals(row.getInnerClassAccessFlags(), (short) 0x0001);
        InnerClass own = row(space, "moved/Outer$Thing", "moved/Outer$Thing");
        Assert.assertEquals(className(space, "moved/Outer$Thing", own.getOuterClassInfoIndex() & 0xFFFF), "pkg/Other");
        Assert.assertEquals(innerName(space, "moved/Outer$Thing", "moved/Outer$Thing"), "Thing");
    }

    @Test
    public void testALocalClassKeepsItsNameWithoutTheNumberAndAnAnonymousClassKeepsZero() throws Exception {
        ClassSpace space = RenameFixtures.space(NESTED, "--release", "8");
        Assert.assertEquals(innerName(space, "pkg/Outer", "pkg/Outer$1Local"), "Local");
        Assert.assertEquals(innerName(space, "pkg/Outer", "pkg/Outer$1"), null, "an anonymous class has no inner name");
        Assert.assertEquals(innerName(space, "pkg/Outer", "pkg/Outer$2"), null);
        // inside the package: a class with default access can not leave the package of the class that uses it
        new Renamer(space, RenameOptions.defaults())
                .renameClass("pkg/Outer$1Local", "pkg/Outer$7Local")
                .renameClass("pkg/Outer$1", "pkg/First")
                .renameClass("pkg/Outer$2", "pkg/Other$2")
                .apply();
        ClassSpace again = RenameFixtures.space(NESTED, "--release", "8");
        new Renamer(again, RenameOptions.defaults()).renameClass("pkg/Outer$1Local", "pkg/Other$2Thing").apply();

        Assert.assertEquals(innerName(space, "pkg/Outer", "pkg/Outer$7Local"), "Local", "the number of the local class is dropped");
        Assert.assertEquals(innerName(again, "pkg/Outer", "pkg/Other$2Thing"), "Thing",
                "a local class renamed to another own name gets that name, without the number");
        Assert.assertNull(innerName(space, "pkg/Outer", "pkg/First"), "an anonymous class keeps 0");
        Assert.assertNull(innerName(space, "pkg/Outer", "pkg/Other$2"), "an anonymous class keeps 0");
        // the row of the anonymous class still names it
        Assert.assertNotNull(row(space, "pkg/Outer", "pkg/First"));
        Assert.assertNull(rowOrNull(space, "pkg/Outer", "pkg/Outer$1"));
    }

    // ---- (b) arrays and the class literals of an annotation ----

    static final Map<String, String> LITERALS = Map.of(
            "pkg/Foo.java", """
                    package pkg;

                    public class Foo {
                        public Foo[] array;
                        public static Class<?> arrayClass() {
                            return Foo[].class;
                        }
                        public static Class<?> selfClass() {
                            return Foo.class;
                        }
                        public int[][] primitiveClass() {
                            return new int[0][0];
                        }
                    }
                    """,
                    "pkg/A.java", """
                    package pkg;

                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface A {
                        Class<?> value();
                    }
                    """,
                    "pkg/UseFoo.java", """
                    package pkg;

                    @A(Foo.class)
                    class UseFoo {
                    }
                    """,
                    "pkg/UseArray.java", """
                    package pkg;

                    @A(Foo[].class)
                    class UseArray {
                    }
                    """,
                    "pkg/UseVoid.java", """
                    package pkg;

                    @A(void.class)
                    class UseVoid {
                    }
                    """);

    @Test
    public void testAnArrayClassAClassLiteralAndTheClassLiteralsOfAnAnnotationAreRewritten() throws Exception {
        ClassSpace space = RenameFixtures.space(LITERALS, "--release", "8");
        ClassFileEntry foo = RenameFixtures.entry(space, "pkg/Foo");
        ClassFileEntry useArray = RenameFixtures.entry(space, "pkg/UseArray");
        ClassFileEntry useVoid = RenameFixtures.entry(space, "pkg/UseVoid");
        // the precondition: Foo[] is one entry, the name of the array class and the descriptor of the field
        Linker linker = space.linker();
        int arrayEntry = -1;
        for (ReferenceSite site : linker.file(foo).sites()) {
            if (site.kind() == SiteKind.CLASS_NAME && "[Lpkg/Foo;".equals(EditPlan.text(foo.classFile().getConstantPoolList(), site.index()))) {
                arrayEntry = site.index();
            }
        }
        Assert.assertTrue(arrayEntry > 0, "the pool names the array class");
        Assert.assertEquals(linker.file(foo).roles(arrayEntry), Set.of(SiteKind.CLASS_NAME, SiteKind.DESCRIPTOR),
                "the descriptor of the field and the name of the array class are one entry");

        new Renamer(space, RenameOptions.defaults()).renameClass("pkg/Foo", "pkg/Bar").apply();

        ClassFile model = foo.classFile();
        Assert.assertEquals(fieldDescriptor(model, "array"), "[Lpkg/Bar;");
        Set<String> classes = classNames(model);
        Assert.assertTrue(classes.contains("[Lpkg/Bar;"), "the array class is named by its new descriptor: " + classes);
        Assert.assertFalse(classes.contains("[Lpkg/Foo;"));
        Assert.assertTrue(classes.contains("pkg/Bar"));
        Assert.assertFalse(classes.contains("pkg/Foo"));
        // the return descriptor of the class literal of the annotation
        Assert.assertEquals(classLiteral(useArray.classFile()), "[Lpkg/Bar;");
        Assert.assertEquals(classLiteral(RenameFixtures.entry(space, "pkg/UseFoo").classFile()), "Lpkg/Bar;");
        Assert.assertEquals(classLiteral(useVoid.classFile()), "V", "the void descriptor stays");
        Assert.assertFalse(useVoid.isChanged(), "a file that names nothing renamed is not changed");
    }

    // ---- (c) a string constant that spells the old name ----

    @Test
    public void testAStringConstantThatSpellsTheOldNameStaysWhileTheClassEntriesNameTheNewName() throws Exception {
        // one entry is the binary name of the class and the value of its constant NAME
        byte[] named = SharedPoolFixtures.classNameAndString();
        ClassSpace shared = RenameFixtures.spaceOf(List.of(JarFixtures.file("pkg/Named.class", named)));
        ClassSpace separate = RenameFixtures.space(Map.of(
                "pkg/Named.java", """
                        package pkg;

                        public class Named {
                            public static final String NAME = "pkg/Named";
                        }
                        """,
                        "pkg/Spelled.java", """
                        package pkg;

                        public class Spelled {
                            public static final String NAME = "pkg/Named";
                        }
                        """), "--release", "8");
        for (ClassSpace space : new ClassSpace[]{shared, separate}) {
            Assert.assertEquals(stringConstants(RenameFixtures.entry(space, "pkg/Named").classFile()), Set.of("pkg/Named"),
                    "the precondition: the constant spells the old name");
            new Renamer(space, RenameOptions.defaults()).renameClass("pkg/Named", "pkg/Renamed").apply();
            ClassFile model = RenameFixtures.entry(space, "pkg/Renamed").classFile();
            Assert.assertEquals(stringConstants(model), Set.of("pkg/Named"), "the string constant keeps its text");
            Assert.assertTrue(classNames(model).contains("pkg/Renamed"));
            Assert.assertFalse(classNames(model).contains("pkg/Named"), "no class entry names the old name: " + classNames(model));
        }
        // in the fixture with the shared entry the string is loaded by nothing: the constant has a ConstantValue
        ClassFile model = RenameFixtures.entry(shared, "pkg/Renamed").classFile();
        Assert.assertTrue(model.getFieldList().stream().anyMatch(field -> "NAME".equals(
                EditPlan.text(model.getConstantPoolList(), field.getNameIndex() & 0xFFFF))));
    }

    // ---- (d) the suffix form of a signature ----

    static final Map<String, String> SUFFIX = Map.of(
            "pkg/Outer.java", """
                    package pkg;

                    public class Outer<TT> {
                        public class Inner {
                        }
                    }
                    """,
                    "pkg/Sub.java", """
                    package pkg;

                    public class Sub<TT> extends Outer<TT> {
                        public Outer<TT>.Inner inner;
                        public Inner raw;
                    }
                    """);

    @Test
    public void testTheSuffixFormOfASignatureIsRewrittenInBinaryFormForTheFullInnerNameAndForTheOuterClassAlone() throws Exception {
        ClassSpace full = RenameFixtures.space(SUFFIX, "--release", "8");
        Assert.assertEquals(signatures(full), Set.of("<TT:Ljava/lang/Object;>Ljava/lang/Object;", "<TT:Ljava/lang/Object;>Lpkg/Outer<TTT;>;",
                "Lpkg/Outer<TTT;>.Inner;"), "the precondition: the field of the inner class has the suffix form");
        Assert.assertTrue(full.linker().mentions("pkg/Outer").stream().anyMatch(site -> site.kind() == SiteKind.SIGNATURE),
                "the outer class is named by the signature");

        // the whole inner class: the binary form of the new name, with no argument of the outer class left
        new Renamer(full, RenameOptions.defaults()).renameClass("pkg/Outer$Inner", "moved/In").apply();
        Assert.assertEquals(signatures(full), Set.of("<TT:Ljava/lang/Object;>Ljava/lang/Object;", "<TT:Ljava/lang/Object;>Lpkg/Outer<TTT;>;",
                "Lmoved/In;"), "the suffix form becomes the binary form of the new name");
        Assert.assertNull(full.node("pkg/Outer$Inner"));

        // the outer class alone: the inner class keeps its name and is written in the binary form of it
        ClassSpace outer = RenameFixtures.space(SUFFIX, "--release", "8");
        new Renamer(outer, RenameOptions.defaults()).renameClass("pkg/Outer", "moved/Outer").apply();
        Assert.assertEquals(signatures(outer), Set.of("<TT:Ljava/lang/Object;>Ljava/lang/Object;", "<TT:Ljava/lang/Object;>Lmoved/Outer<TTT;>;",
                "Lpkg/Outer$Inner;"), "the suffix form no longer names the old outer class");
        Assert.assertNotNull(outer.node("pkg/Outer$Inner"), "the inner class is not renamed with its outer class");
    }

    // ---- (e) a file that names nothing renamed ----

    @Test
    public void testAFileThatNamesNothingRenamedIsWrittenFromItsBytesAndAContentOnlyChangeKeepsItsPath() throws Exception {
        java.nio.file.Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "p/Foo.java", "package p; public class Foo { }",
                "p/User.java", "package p; public class User { Foo foo; }",
                "p/Other.java", "package p; public class Other { }"), "--release", "8");
        byte[] foo = java.nio.file.Files.readAllBytes(classes.resolve("p/Foo.class"));
        byte[] user = java.nio.file.Files.readAllBytes(classes.resolve("p/User.class"));
        byte[] other = java.nio.file.Files.readAllBytes(classes.resolve("p/Other.class"));
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("odd/Foo.class", foo),
                JarFixtures.file("p/User.class", user),
                JarFixtures.file("p/Other.class", other)));
        Assert.assertEquals(RenameFixtures.entry(space, "p/Foo").outputPath(), "odd/Foo.class", "the precondition: a path that is not the canonical one");

        new Renamer(space, RenameOptions.defaults()).renameClass("p/Foo", "p/Bar").apply();
        java.nio.file.Path jar = java.nio.file.Files.createTempDirectory("rename-test").resolve("out.jar");
        space.write(jar);

        Assert.assertFalse(RenameFixtures.entry(space, "p/Other").isChanged());
        Assert.assertEquals(RenameFixtures.entry(space, "p/User").outputPath(), "p/User.class", "a content-only change keeps its path");
        Assert.assertEquals(RenameFixtures.entry(space, "p/Bar").outputPath(), "p/Bar.class", "the renamed class gets its canonical path");
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            Assert.assertEquals(List.copyOf(java.util.Collections.list(zip.entries())).stream().map(java.util.zip.ZipEntry::getName).toList(),
                    List.of("p/Bar.class", "p/User.class", "p/Other.class"),
                    "in the order of the space: the renamed class takes the place of the old path, which is gone");
            Assert.assertTrue(java.util.Arrays.equals(zip.getInputStream(zip.getEntry("p/Other.class")).readAllBytes(), other),
                    "the file that names nothing renamed is written from its original bytes");
        }
    }

    // ---- (f) an attribute the specification does not define, and a text the grammar does not read ----

    @Test
    public void testAFileWithAnAttributeTheSpecificationDoesNotDefineIsWarnedAboutAndChangedByCopies() throws Exception {
        byte[] d = RenameFixtures.compiled("p/D", "package p; public class D { }", "--release", "8");
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.field(0x0001, "d", "Lp/D;");
        builder.attribute("Custom", new byte[]{0, 5});            // the index of a class entry, as a custom attribute may hold one
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("p/D.class", d),
                JarFixtures.file("sample/Sample.class", builder.build(52, 0))));
        ClassFileEntry sample = RenameFixtures.entry(space, "sample/Sample");
        ClassFile model = sample.classFile();
        int descriptor = fieldDescriptorIndex(model, "d");
        int size = model.getConstantPoolList().size();

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/D", "q/D");
        RenameReport report = renamer.apply();

        Assert.assertFalse(report.hasErrors(), report.problems().toString());
        List<RenameProblem> opaque = RenameFixtures.problems(report, RenameProblem.OPAQUE_ATTRIBUTE);
        Assert.assertEquals(opaque.size(), 1, report.problems().toString());
        Assert.assertFalse(opaque.get(0).isError());
        Assert.assertTrue(opaque.get(0).location().startsWith("sample/Sample@") && opaque.get(0).location().endsWith("attribute «Custom»"),
                opaque.get(0).location());
        Assert.assertTrue(opaque.get(0).message().contains("not defined by the JVM specification"), opaque.get(0).message());
        // by copy: the descriptor of the field is a new entry, the old one stays for whatever the attribute reads
        Assert.assertEquals(fieldDescriptor(model, "d"), "Lq/D;");
        Assert.assertEquals(fieldDescriptorIndex(model, "d"), size + 1);
        Assert.assertEquals(EditPlan.text(model.getConstantPoolList(), descriptor), "Lp/D;");
        Assert.assertTrue(model.getConstantPoolList().size() > size, "the pool grew by the copies");
    }

    @Test
    public void testAFileWithoutAnOpaqueAttributeIsNotWarnedAbout() throws Exception {
        ClassSpace space = RenameFixtures.space(EditPlanTest.TYPED, "--release", "8");
        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("q/B", "r/New").apply();
        Assert.assertTrue(RenameFixtures.problems(report, RenameProblem.OPAQUE_ATTRIBUTE).isEmpty());
    }

    @Test
    public void testATextOfATypeSiteThatTheGrammarDoesNotReadIsAnUnparsableTextWhenTheFileIsChanged() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int broken = builder.utf8("Lp/D");                      // a descriptor without its semicolon
        builder.field(0x0001, "broken", "Ljava/lang/Object;");
        builder.field(0x0001, "d", "Lp/D;");
        ClassFile built = ClassFileFixtures.load(builder.build(52, 0));
        for (Field field : built.getFieldList()) {
            if ("broken".equals(EditPlan.text(built.getConstantPoolList(), field.getNameIndex() & 0xFFFF))) {
                field.setDescriptorIndex((short) broken);
            }
        }
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("p/D.class", RenameFixtures.compiled("p/D", "package p; public class D { }", "--release", "8")),
                JarFixtures.file("sample/Sample.class", dump(built))));
        long stamp = space.versionStamp();

        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("p/D", "q/D");
        RenameReport report = renamer.apply();

        Assert.assertEquals(RenameFixtures.codes(report), List.of(RenameProblem.UNPARSABLE_TEXT), report.problems().toString());
        RenameProblem problem = report.problems().get(0);
        Assert.assertTrue(problem.isError());
        Assert.assertTrue(problem.location().startsWith("sample/Sample@") && problem.location().contains("«broken»"),
                "the address of the field: " + problem.location());
        Assert.assertTrue(problem.message().contains("Lp/D") && problem.message().contains("descriptor"), problem.message());
        Assert.assertEquals(space.versionStamp(), stamp, "nothing was applied");
        Assert.assertNotNull(space.node("p/D"));
    }

    @Test
    public void testATextOfATypeSiteThatTheGrammarDoesNotReadInAFileNothingChangesIsNotReported() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int broken = builder.utf8("Lp/D");
        builder.field(0x0001, "broken", "Ljava/lang/Object;");
        ClassFile built = ClassFileFixtures.load(builder.build(52, 0));
        built.getFieldList().get(0).setDescriptorIndex((short) broken);
        ClassSpace space = RenameFixtures.spaceOf(List.of(
                JarFixtures.file("p/D.class", RenameFixtures.compiled("p/D", "package p; public class D { }", "--release", "8")),
                JarFixtures.file("sample/Sample.class", dump(built)),
                JarFixtures.file("p/E.class", RenameFixtures.compiled("p/E", "package p; public class E { }", "--release", "8"))));

        RenameReport report = new Renamer(space, RenameOptions.defaults()).renameClass("p/E", "q/E").apply();

        Assert.assertTrue(report.problems().isEmpty(), report.problems().toString());
        Assert.assertFalse(RenameFixtures.entry(space, "sample/Sample").isChanged(), "the file is left as it was");
    }

    // ---- the helpers ----

    private static byte[] dump(ClassFile model) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            new annotate4j.classfile.dump.EntrySizeDumpBuilder(out).dump(model);
        } catch (annotate4j.core.bin.dump.exceptions.FieldWriteException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    private static String fieldDescriptor(ClassFile file, String name) {
        return EditPlan.text(file.getConstantPoolList(), fieldDescriptorIndex(file, name));
    }

    private static int fieldDescriptorIndex(ClassFile file, String name) {
        for (Field field : file.getFieldList()) {
            if (name.equals(EditPlan.text(file.getConstantPoolList(), field.getNameIndex() & 0xFFFF))) {
                return field.getDescriptorIndex() & 0xFFFF;
            }
        }
        throw new AssertionError("no field " + name);
    }

    /** The binary names of every class entry of a file, as the entries spell them. */
    private static Set<String> classNames(ClassFile file) {
        Set<String> names = new java.util.LinkedHashSet<String>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof ClassInfo classInfo) {
                names.add(EditPlan.text(file.getConstantPoolList(), classInfo.getNameIndex() & 0xFFFF));
            }
        }
        return names;
    }

    /** The texts of the string constants of a file. */
    private static Set<String> stringConstants(ClassFile file) {
        Set<String> texts = new java.util.LinkedHashSet<String>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof StringInfo string) {
                texts.add(EditPlan.text(file.getConstantPoolList(), string.getStringIndex() & 0xFFFF));
            }
        }
        return texts;
    }

    /** The texts of the signature attributes of a space, over every file. */
    private static Set<String> signatures(ClassSpace space) {
        Set<String> texts = new java.util.LinkedHashSet<String>();
        for (var stored : space.entries()) {
            if (!(stored instanceof ClassFileEntry file)) {
                continue;
            }
            Linker linker = space.linker();
            for (ReferenceSite site : linker.file(file).sites()) {
                if (site.kind() == SiteKind.SIGNATURE) {
                    texts.add(EditPlan.text(file.classFile().getConstantPoolList(), site.index()));
                }
            }
        }
        return texts;
    }

    /** The return descriptor of the class literal of the only annotation of the class. */
    private static String classLiteral(ClassFile file) {
        for (var attribute : file.getAttributeList()) {
            if (attribute instanceof annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute annotations) {
                for (var annotation : annotations.getAnnotationList()) {
                    for (var pair : annotation.getElementValuePairList()) {
                        if (pair.getElementValue() instanceof ClassInfoIndex literal) {
                            return EditPlan.text(file.getConstantPoolList(), literal.getClassInfoIndex() & 0xFFFF);
                        }
                        if (pair.getElementValue() instanceof ConstValueIndex constant) {
                            return EditPlan.text(file.getConstantPoolList(), constant.getConstValueIndex() & 0xFFFF);
                        }
                    }
                }
            }
        }
        return null;
    }

    /** The inner name of the row of the {@code InnerClasses} attribute of a file that names the class, or {@code null} for an anonymous class. */
    private static String innerName(ClassSpace space, String ofClass, String namedClass) {
        InnerClass row = row(space, ofClass, namedClass);
        int index = row.getInnerNameIndex() & 0xFFFF;
        return index == 0 ? null : EditPlan.text(RenameFixtures.entry(space, ofClass).classFile().getConstantPoolList(), index);
    }

    private static InnerClass row(ClassSpace space, String ofClass, String namedClass) {
        InnerClass row = rowOrNull(space, ofClass, namedClass);
        Assert.assertNotNull(row, "no InnerClasses row of " + ofClass + " names " + namedClass + ": " + rows(space, ofClass));
        return row;
    }

    private static InnerClass rowOrNull(ClassSpace space, String ofClass, String namedClass) {
        ClassFile file = RenameFixtures.entry(space, ofClass).classFile();
        for (var attribute : file.getAttributeList()) {
            if (attribute instanceof InnerClassesAttribute innerClasses) {
                for (InnerClass candidate : innerClasses.getInnerClassList()) {
                    int index = candidate.getInnerClassInfoIndex() & 0xFFFF;
                    if (index != 0 && namedClass.equals(EditPlan.text(file.getConstantPoolList(),
                            ((ClassInfo) file.getConstantPoolList().get(index - 1)).getNameIndex() & 0xFFFF))) {
                        return candidate;
                    }
                }
            }
        }
        return null;
    }

    private static Map<String, String> rows(ClassSpace space, String ofClass) {
        ClassFile file = RenameFixtures.entry(space, ofClass).classFile();
        Map<String, String> rows = new LinkedHashMap<String, String>();
        for (var attribute : file.getAttributeList()) {
            if (attribute instanceof InnerClassesAttribute innerClasses) {
                for (InnerClass row : innerClasses.getInnerClassList()) {
                    int index = row.getInnerClassInfoIndex() & 0xFFFF;
                    int name = row.getInnerNameIndex() & 0xFFFF;
                    rows.put(EditPlan.text(file.getConstantPoolList(), ((ClassInfo) file.getConstantPoolList().get(index - 1)).getNameIndex() & 0xFFFF),
                            name == 0 ? null : EditPlan.text(file.getConstantPoolList(), name));
                }
            }
        }
        return rows;
    }

    private static String className(ClassSpace space, String ofClass, int classIndex) {
        ClassFile file = RenameFixtures.entry(space, ofClass).classFile();
        return EditPlan.text(file.getConstantPoolList(), ((ClassInfo) file.getConstantPoolList().get(classIndex - 1)).getNameIndex() & 0xFFFF);
    }
}
