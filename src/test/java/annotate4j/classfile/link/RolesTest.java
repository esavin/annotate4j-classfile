package annotate4j.classfile.link;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.SharedPoolFixtures;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.ConstantValueAttribute;
import annotate4j.classfile.structure.attribute.UnknownAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.InvokeDynamicInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.JarFixtures;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The roles of the entries of the constant pool (plan task 3.2): for every
 * {@code CONSTANT_Utf8_info} entry, the kinds of every field that points at it. A name of
 * a class is read as a {@code CLASS_NAME}, a descriptor as a {@code DESCRIPTOR}, the name
 * of a field that a string constant spells as well as {@code MEMBER_NAME} and
 * {@code STRING}; a class literal of an annotation is a return descriptor, a string of an
 * element of an annotation is an {@code ANNOTATION_STRING}. An entry with a role that is
 * not a type role can not be edited in place — a string constant would change with it.
 * The consumers of a {@code NameAndType} entry are known — a member reference and a call
 * site can share one — and so are the uses of a {@code String} entry. An opaque attribute
 * hides whatever it holds: its bytes give no role, and in a file that has one the type
 * entries are copied rather than edited in place.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class RolesTest {

    /** A class whose field name a string constant spells, with an annotation of a class literal and of a string. */
    private static final Map<String, String> SOURCES = Map.of(
            "pkg/A.java", """
                    package pkg;

                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface A {
                        String s();

                        Class<?> c();
                    }
                    """,
            "pkg/B.java", """
                    package pkg;

                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;

                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface B {
                        Class<?> v();
                    }
                    """,
            "pkg/Point.java", """
                    package pkg;

                    @A(s = "text", c = Point.class)
                    public class Point {
                        public String name;
                        public static final String TEXT = "constant";
                        public static String nameText = "name";

                        void values() {
                        }

                        public static void main(String[] args) {
                        }
                    }
                    """,
            "pkg/Void.java", """
                    package pkg;

                    @B(v = void.class)
                    public class Void {
                    }
                    """);

    @Test
    public void testTheRolesOfTheTextsOfACompiledClass() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(SOURCES, "--release", "8");
        ClassSpace space = ClassSpace.load(classes);
        ClassFileEntry entry = space.entry("pkg/Point.class").map(e -> (ClassFileEntry) e).orElseThrow();
        ClassFile model = entry.classFile();
        FileSites file = space.linker().file(entry);

        // the name of the class itself
        ClassInfo own = (ClassInfo) pool(model).get((model.getThisClassIndex() & 0xFFFF) - 1);
        Assert.assertEquals(file.roles(own.getNameIndex() & 0xFFFF), Set.of(SiteKind.CLASS_NAME));

        // the descriptor of a method, and of one with a class in it
        Method values = method(model, "values");
        Assert.assertEquals(file.roles(values.getDescriptorIndex() & 0xFFFF), Set.of(SiteKind.DESCRIPTOR));
        Method main = method(model, "main");
        Assert.assertEquals(file.roles(main.getDescriptorIndex() & 0xFFFF), Set.of(SiteKind.DESCRIPTOR));
        Assert.assertEquals(text(model, main.getDescriptorIndex()), "([Ljava/lang/String;)V");

        // the name of a field that a string constant spells: both roles on one entry
        Field name = field(model, "name");
        StringInfo nameText = string(model, "name");
        Assert.assertEquals(name.getNameIndex() & 0xFFFF, nameText.getStringIndex() & 0xFFFF,
                "the fixture shares one Utf8 entry between the name of the field and the value of the string constant");
        Assert.assertEquals(file.roles(name.getNameIndex() & 0xFFFF), Set.of(SiteKind.MEMBER_NAME, SiteKind.STRING));
        Assert.assertEquals(file.roles(name.getNameIndex() & 0xFFFF).size(), 2);

        // a class literal of an annotation is a return descriptor, and so is the literal of void
        ConstantPoolIndex classLiteral = annotationConstant(model, "pkg/A", "c");
        Assert.assertEquals(classLiteral.kind(), SiteKind.DESCRIPTOR);
        Assert.assertEquals(text(model, (short) classLiteral.index()), "Lpkg/Point;");
        Assert.assertEquals(file.roles(classLiteral.index()), Set.of(SiteKind.DESCRIPTOR));
        FileSites voidFile = space.linker().file(space.entry("pkg/Void.class").map(e -> (ClassFileEntry) e).orElseThrow());
        ConstantPoolIndex voidLiteral = annotationConstant(voidFile.entry().classFile(), "pkg/B", "v");
        Assert.assertEquals(voidLiteral.kind(), SiteKind.DESCRIPTOR);
        Assert.assertEquals(text(voidFile.entry().classFile(), (short) voidLiteral.index()), "V");
        Assert.assertEquals(voidFile.roles(voidLiteral.index()), Set.of(SiteKind.DESCRIPTOR));

        // the string of an element of an annotation is a string value, not a string constant
        ConstantPoolIndex elementString = annotationConstant(model, "pkg/A", "s");
        Assert.assertEquals(elementString.kind(), SiteKind.ANNOTATION_STRING);
        Assert.assertEquals(text(model, (short) elementString.index()), "text");
        Assert.assertEquals(file.roles(elementString.index()), Set.of(SiteKind.ANNOTATION_STRING));

        // a string constant is a STRING, and nothing else here
        StringInfo constant = string(model, "constant");
        Assert.assertEquals(file.roles(constant.getStringIndex() & 0xFFFF), Set.of(SiteKind.STRING));
        // an entry nothing points at has no roles
        Assert.assertTrue(file.roles(pool(model).size() + 1).isEmpty());
        Assert.assertTrue(file.roles(0).isEmpty());
    }

    @Test
    public void testANameAndTypeSharedByAMemberReferenceAndACallSiteHasBothConsumers() throws Exception {
        ClassSpace space = space(SharedPoolFixtures.nameAndTypeOfMemberAndCallSite());
        ClassFileEntry entry = space.node(SharedPoolFixtures.NAME_AND_TYPE_CLASS).base().orElseThrow();
        ClassFile model = entry.classFile();
        FileSites file = space.linker().file(entry);
        InvokeDynamicInfo callSite = entry(model, InvokeDynamicInfo.class);
        CommonRefInfo reference = null;
        for (ConstantPoolItem item : pool(model)) {
            if (item instanceof CommonRefInfo candidate && (candidate.getNameAndTypeIndex() & 0xFFFF)
                    == (callSite.getNameAndTypeIndex() & 0xFFFF)) {
                reference = candidate;
            }
        }
        Assert.assertNotNull(reference, "the fixture shares one NameAndType entry between a method reference and a call site");
        int shared = callSite.getNameAndTypeIndex() & 0xFFFF;

        List<ReferenceSite> consumers = file.nameAndTypeConsumers(shared);
        Assert.assertEquals(consumers.size(), 2, "both consumers are known: " + consumers);
        CommonRefInfo theReference = reference;
        ReferenceSite ofReference = the(consumers, site -> site.owner() == theReference);
        ReferenceSite ofCallSite = the(consumers, site -> site.owner() == callSite);
        Assert.assertEquals(ofReference.kind(), SiteKind.NAT_INDEX);
        Assert.assertEquals(ofCallSite.kind(), SiteKind.NAT_INDEX);
        Assert.assertTrue(ofCallSite.location().endsWith(" / constant_pool #" + (pool(model).indexOf(callSite) + 1)),
                ofCallSite.location());
        Assert.assertTrue(ofReference.location().endsWith(" / constant_pool #" + (pool(model).indexOf(reference) + 1)),
                ofReference.location());
        // an entry nobody consumes, and no entry at all
        Assert.assertTrue(file.nameAndTypeConsumers(pool(model).size() + 1).isEmpty(), "an index past the pool has no consumers");
        Assert.assertTrue(file.nameAndTypeConsumers(0).isEmpty());
        Assert.assertTrue(file.nameAndTypeConsumers(1).isEmpty(), "an index of a Utf8 entry has no consumers");
    }

    @Test
    public void testTheUsesOfAStringConstantAreKnown() throws Exception {
        ClassSpace space = space(SharedPoolFixtures.stringOfLdcAndBootstrapArgument());
        ClassFileEntry entry = space.node(SharedPoolFixtures.STRING_CLASS).base().orElseThrow();
        ClassFile model = entry.classFile();
        FileSites file = space.linker().file(entry);
        int shared = pool(model).indexOf(string(model, SharedPoolFixtures.SHARED_STRING)) + 1;    // the CONSTANT_String_info

        // loaded by ldc in names(), and an argument of the bootstrap method of the record
        List<ReferenceSite> uses = file.stringUses(shared);
        ReferenceSite loaded = the(uses, ReferenceSite::isInstruction);
        Assert.assertEquals(loaded.kind(), SiteKind.CONSTANT_INDEX);
        Assert.assertTrue(loaded.owner() instanceof LdcOperation);
        Assert.assertTrue(loaded.location().endsWith("«names» () / attribute «Code» / code[0]"), loaded.location());
        // javac writes one bootstrap method for the equals, hashCode and toString of a record: it takes the string once
        List<ReferenceSite> arguments = uses.stream().filter(site -> !site.isInstruction()).toList();
        Assert.assertEquals(arguments.size(), 1, "the bootstrap method takes the string: " + arguments);
        for (ReferenceSite argument : arguments) {
            Assert.assertEquals(argument.kind(), SiteKind.CONSTANT_INDEX);
            Assert.assertEquals(argument.field(), "bootstrapArguments");
            Assert.assertEquals(argument.location().endsWith(" / class / attribute «BootstrapMethods» / bootstrap_methods[0]"
                    + " / bootstrap_arguments[1]"), Boolean.TRUE, argument.location());
        }
        Assert.assertEquals(uses.size(), 2, "the ldc and the bootstrap argument");

        // the value of a constant field is a use of its String entry too
        Path classes = ClassFileFixtures.compileDirectory(Map.of("pkg/Const.java",
                "package pkg;\n\npublic class Const {\n    public static final String VALUE = \"fixed\";\n}\n"), "--release", "8");
        ClassSpace constants = ClassSpace.load(classes);
        ClassFileEntry constant = constants.entry("pkg/Const.class").map(e -> (ClassFileEntry) e).orElseThrow();
        FileSites constantFile = constants.linker().file(constant);
        int value = pool(constant.classFile()).indexOf(string(constant.classFile(), "fixed")) + 1;
        Assert.assertEquals(constantFile.stringUses(value).size(), 1, "one use: the ConstantValue attribute");
        ReferenceSite use = constantFile.stringUses(value).get(0);
        Assert.assertEquals(use.owner().getClass(), ConstantValueAttribute.class);
        Assert.assertEquals(use.kind(), SiteKind.CONSTANT_INDEX);
        Assert.assertEquals(use.location(), "pkg/Const@base (" + classes + "!pkg/Const.class) / field #1 «VALUE»"
                + " / attribute «ConstantValue»");
        Assert.assertTrue(constantFile.stringUses(pool(constant.classFile()).size() + 1).isEmpty());
    }

    @Test
    public void testAUtf8SharedByAClassNameAndAStringHasBothRolesAndIsNotEditedInPlace() throws Exception {
        FileSites file = file(SharedPoolFixtures.CLASS_NAME_AND_STRING_CLASS, SharedPoolFixtures.classNameAndString());
        ClassFile model = file.entry().classFile();
        ClassInfo own = (ClassInfo) pool(model).get((model.getThisClassIndex() & 0xFFFF) - 1);
        int shared = own.getNameIndex() & 0xFFFF;
        StringInfo string = string(model, SharedPoolFixtures.CLASS_NAME_AND_STRING_CLASS);
        Assert.assertEquals(string.getStringIndex() & 0xFFFF, shared, "the fixture shares one Utf8 entry between the name"
                + " of the class and the value of a string constant");

        Assert.assertEquals(file.roles(shared), Set.of(SiteKind.CLASS_NAME, SiteKind.STRING));
        Assert.assertFalse(file.typeOnly(shared), "a role that is not a type role: a string constant");
        Assert.assertFalse(file.editableInPlace(shared), "editing the entry in place would change the string constant");
        // the roles are known with their sites: the type roles of the entry are what a copy is pointed at
        List<ReferenceSite> roleSites = file.roleSites(shared);
        Assert.assertEquals(roleSites.size(), 2, String.valueOf(roleSites));
        Assert.assertEquals(the(roleSites, site -> site.kind() == SiteKind.CLASS_NAME).owner(), own);
        Assert.assertEquals(the(roleSites, site -> site.kind() == SiteKind.STRING).owner(), string);
        // an entry with type roles only is edited in place
        Assert.assertTrue(file.typeOnly(utf8(model, "Ljava/lang/String;")));
    }

    @Test
    public void testAUtf8SharedByADescriptorAndAStringHasBothRolesAndIsNotEditedInPlace() throws Exception {
        FileSites file = file(SharedPoolFixtures.DESCRIPTOR_AND_STRING_CLASS, SharedPoolFixtures.descriptorAndString());
        ClassFile model = file.entry().classFile();
        int shared = utf8(model, SharedPoolFixtures.SHARED_DESCRIPTOR);
        Assert.assertEquals(file.roles(shared), Set.of(SiteKind.DESCRIPTOR, SiteKind.STRING));
        Assert.assertFalse(file.typeOnly(shared));
        Assert.assertFalse(file.editableInPlace(shared));
        // both fields of the fixture are a String: two descriptors and one string constant point at the entry
        Set<SiteKind> siteKinds = new java.util.TreeSet<SiteKind>();
        for (ReferenceSite site : file.roleSites(shared)) {
            siteKinds.add(site.kind());
        }
        Assert.assertEquals(siteKinds, Set.of(SiteKind.DESCRIPTOR, SiteKind.STRING));
        Assert.assertEquals(file.roleSites(shared).size(), 3);
    }

    @Test
    public void testAnOpaqueAttributeHidesItsRolesAndMakesTheFilePreferCopies() throws Exception {
        // a class with an attribute the specification does not define, whose bytes happen to hold the index of the
        // name of a class of the pool and the index of the descriptor of a field: the linker must not read a role
        // into them. The indexes are read from the class without the attribute; the builder numbers its entries the
        // same way both times.
        ClassFileBuilder plain = new ClassFileBuilder();
        plain.classEntry(plain.utf8("sample/Other"));
        plain.field(0x0001, "other", "Lsample/Other;");
        ClassFile without = ClassFileFixtures.load(plain.build(52, 0));
        int className = ((ClassInfo) pool(without).get((plainIndexOfClass(without, "sample/Other")) - 1)).getNameIndex() & 0xFFFF;
        int described = field(without, "other").getDescriptorIndex() & 0xFFFF;
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.classEntry(builder.utf8("sample/Other"));
        builder.field(0x0001, "other", "Lsample/Other;");
        builder.attribute("Custom", new byte[]{(byte) (described >>> 8), (byte) described, 0, 0, (byte) (className >>> 8),
                (byte) className});
        byte[] bytes = builder.build(52, 0);
        ClassFile space2 = ClassFileFixtures.load(bytes);
        Assert.assertEquals(field(space2, "other").getDescriptorIndex() & 0xFFFF, described, "the builder numbers its entries the same way twice");
        Assert.assertEquals(text(space2, (short) className), "sample/Other");
        ClassSpace space = new ClassSpace().addClass("sample/Sample", space2);
        ClassFileEntry entry = space.node("sample/Sample").base().orElseThrow();
        ClassFile model = entry.classFile();
        FileSites file = space.linker().file(entry);

        Assert.assertTrue(file.hasOpaqueAttributes());
        Assert.assertTrue(model.getAttributeList().stream().anyMatch(attribute -> attribute instanceof UnknownAttribute), "the fixture has an unknown attribute");
        // the bytes of the attribute give no role: the name of the class is a CLASS_NAME and nothing else
        Assert.assertEquals(text(model, (short) className), "sample/Other", "the fixture has the name of the class in its pool");
        Assert.assertEquals(text(model, (short) described), "Lsample/Other;");
        Assert.assertEquals(file.roles(className), Set.of(SiteKind.CLASS_NAME));
        Assert.assertEquals(file.roles(described), Set.of(SiteKind.DESCRIPTOR));

        // the linker says what it can not see, with the address of the attribute
        List<RenameProblem> problems = file.problems();
        Assert.assertEquals(problems.size(), 1, String.valueOf(problems));
        RenameProblem problem = problems.get(0);
        Assert.assertEquals(problem.code(), RenameProblem.OPAQUE_ATTRIBUTE);
        Assert.assertEquals(problem.severity(), RenameProblem.Severity.WARNING);
        Assert.assertEquals(problem.location(), "sample/Sample@base (added by hand) / class / attribute «Custom»");
        Assert.assertTrue(problem.message().contains("Custom"), problem.message());

        // a file with an opaque attribute prefers copies: the type entries are type-only, but not edited in place
        Assert.assertTrue(file.typeOnly(className));
        Assert.assertFalse(file.editableInPlace(className), "an opaque attribute may read the entry too: the entry is copied");
        Assert.assertFalse(file.editableInPlace(described));
        // a file without an opaque attribute has nothing to report and edits its type entries in place
        FileSites plainFile = file(SharedPoolFixtures.DESCRIPTOR_AND_STRING_CLASS, SharedPoolFixtures.descriptorAndString());
        Assert.assertFalse(plainFile.hasOpaqueAttributes());
        Assert.assertEquals(plainFile.problems(), List.of());
        Assert.assertFalse(plainFile.editableInPlace(utf8(plainFile.entry().classFile(), SharedPoolFixtures.SHARED_DESCRIPTOR)),
                "shared with a string constant: not in place");
        Assert.assertTrue(plainFile.editableInPlace(utf8(plainFile.entry().classFile(), "()V")), "a type-only entry: in place");
        Assert.assertFalse(plainFile.editableInPlace(pool(plainFile.entry().classFile()).size() + 1), "no entry, nothing to edit");
    }

    // ---- the fixtures ----

    private record ConstantPoolIndex(SiteKind kind, int index) {
    }

    private static FileSites file(String className, byte[] classFile) throws Exception {
        ClassSpace space = space(classFile);
        return space.linker().file(space.node(className).base().orElseThrow());
    }

    /** A space that holds one class file under a path of its own: the class is found by its name. */
    private static ClassSpace space(byte[] classFile) throws Exception {
        Path jar = JarFixtures.jar().add(JarFixtures.file("fixture/Fixture.class", classFile))
                .writeTo(Files.createTempDirectory("roles"));
        return ClassSpace.load(jar);
    }

    /** The constant an element of an annotation of the class is read through: its kind and its index. */
    private static ConstantPoolIndex annotationConstant(ClassFile model, String annotationType, String element) {
        for (Attribute attribute : model.getAttributeList()) {
            if (attribute instanceof annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute visible) {
                for (annotate4j.classfile.structure.annotation.Annotation annotation : visible.getAnnotationList()) {
                    if (text(model, annotation.getTypeIndex()).equals("L" + annotationType + ";")) {
                        for (annotate4j.classfile.structure.annotation.ElementValuePair pair : annotation.getElementValuePairList()) {
                            if (text(model, pair.getElementNameIndex()).equals(element)) {
                                Object value = pair.getElementValue();
                                if (value instanceof annotate4j.classfile.structure.annotation.ClassInfoIndex classLiteral) {
                                    return new ConstantPoolIndex(SiteKind.DESCRIPTOR, classLiteral.getClassInfoIndex() & 0xFFFF);
                                }
                                return new ConstantPoolIndex(SiteKind.ANNOTATION_STRING,
                                        ((annotate4j.classfile.structure.annotation.ConstValueIndex) value).getConstValueIndex() & 0xFFFF);
                            }
                        }
                    }
                }
            }
        }
        throw new AssertionError("no element " + element + " of " + annotationType);
    }

    private static List<ConstantPoolItem> pool(ClassFile model) {
        return model.getConstantPoolList();
    }

    private static Field field(ClassFile model, String name) {
        for (Field field : model.getFieldList()) {
            if (name.equals(text(model, field.getNameIndex()))) {
                return field;
            }
        }
        throw new AssertionError("no field " + name);
    }

    private static Method method(ClassFile model, String name) {
        for (Method method : model.getMethodList()) {
            if (name.equals(text(model, method.getNameIndex()))) {
                return method;
            }
        }
        throw new AssertionError("no method " + name);
    }

    private static StringInfo string(ClassFile model, String value) {
        for (ConstantPoolItem item : pool(model)) {
            if (item instanceof StringInfo string && value.equals(text(model, string.getStringIndex()))) {
                return string;
            }
        }
        throw new AssertionError("no string " + value);
    }

    private static int plainIndexOfClass(ClassFile model, String name) {
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof ClassInfo classInfo
                    && name.equals(text(model, classInfo.getNameIndex()))) {
                return i + 1;
            }
        }
        throw new AssertionError("no class " + name);
    }

    private static int utf8(ClassFile model, String text) {
        for (int i = 0; i < pool(model).size(); i++) {
            if (pool(model).get(i) instanceof Utf8Info utf8 && text.equals(utf8.getBytesStr())) {
                return i + 1;
            }
        }
        throw new AssertionError("no Utf8 " + text);
    }

    private static <T> T entry(ClassFile model, Class<T> type) {
        for (ConstantPoolItem item : pool(model)) {
            if (type.isInstance(item)) {
                return type.cast(item);
            }
        }
        throw new AssertionError("no entry " + type.getSimpleName());
    }

    private static String text(ClassFile model, short index) {
        return ((Utf8Info) pool(model).get((index & 0xFFFF) - 1)).getBytesStr();
    }

    private static ReferenceSite the(List<ReferenceSite> sites, java.util.function.Predicate<ReferenceSite> which) {
        List<ReferenceSite> found = sites.stream().filter(which::test).toList();
        Assert.assertEquals(found.size(), 1, "exactly one site: " + found);
        return found.get(0);
    }
}
