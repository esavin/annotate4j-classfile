package annotate4j.classfile.version;

import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.AnnotationDefaultAttribute;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.ConstantValueAttribute;
import annotate4j.classfile.structure.attribute.DeprecatedAttribute;
import annotate4j.classfile.structure.attribute.EnclosingMethodAttribute;
import annotate4j.classfile.structure.attribute.ExceptionsAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.LineNumberTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTypeTableAttribute;
import annotate4j.classfile.structure.attribute.MethodParametersAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.ModuleMainClassAttribute;
import annotate4j.classfile.structure.attribute.ModulePackagesAttribute;
import annotate4j.classfile.structure.attribute.NestHostAttribute;
import annotate4j.classfile.structure.attribute.NestMembersAttribute;
import annotate4j.classfile.structure.attribute.PermittedSubclassesAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.SignatureAttribute;
import annotate4j.classfile.structure.attribute.SourceDebugExtensionAttribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import annotate4j.classfile.structure.attribute.StackMapTable;
import annotate4j.classfile.structure.attribute.SyntheticAttribute;
import annotate4j.classfile.structure.attribute.UnknownAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.DoubleInfo;
import annotate4j.classfile.structure.constantpool.DynamicInfo;
import annotate4j.classfile.structure.constantpool.FieldRefInfo;
import annotate4j.classfile.structure.constantpool.FloatInfo;
import annotate4j.classfile.structure.constantpool.IntegerInfo;
import annotate4j.classfile.structure.constantpool.InterfaceMethodRefInfo;
import annotate4j.classfile.structure.constantpool.InvokeDynamicInfo;
import annotate4j.classfile.structure.constantpool.LongInfo;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodRefInfo;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.InvokeDynamicOperation;
import annotate4j.classfile.structure.operation.Operation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The tables of JVMS 25 that give, for every constant, attribute and instruction, the version
 * of the class file format that first defined it: table 4.4-B (by tag) and table 4.7-B (by
 * attribute). The model writes the same fact as {@code @Since} on the class of each structure
 * that appeared after 45.3 (plan task 3.2, appendix A of the plan); the validator reads it
 * from there. This test pins the annotation to the tables: both are written out here, and
 * the test fails when a structure has no {@code @Since} although the table gives it a
 * version, when the version differs, when a class carries a {@code @Since} but no table
 * gives it one, and when the model dispatches to a class that is in neither — a structure
 * without an entry. When a new edition of the specification changes the tables, the tables
 * here are what is updated.
 *
 * @author Eugene Savin
 */
public class SinceTablesTest {

    /**
     * {@code annotate4j.classfile.version.Since}, addressed by name: the test was written
     * before the annotation existed and keeps compiling against the code without it.
     */
    private static final String SINCE = "annotate4j.classfile.version.Since";

    /** Table 4.4-B, constant pool tags (by tag), with the class the model dispatches the tag to. */
    private static final Tag[] CONSTANT_POOL = {
            new Tag("CONSTANT_Utf8", 1, Utf8Info.class, 45, 3),
            new Tag("CONSTANT_Integer", 3, IntegerInfo.class, 45, 3),
            new Tag("CONSTANT_Float", 4, FloatInfo.class, 45, 3),
            new Tag("CONSTANT_Long", 5, LongInfo.class, 45, 3),
            new Tag("CONSTANT_Double", 6, DoubleInfo.class, 45, 3),
            new Tag("CONSTANT_Class", 7, ClassInfo.class, 45, 3),
            new Tag("CONSTANT_String", 8, StringInfo.class, 45, 3),
            new Tag("CONSTANT_Fieldref", 9, FieldRefInfo.class, 45, 3),
            new Tag("CONSTANT_Methodref", 10, MethodRefInfo.class, 45, 3),
            new Tag("CONSTANT_InterfaceMethodref", 11, InterfaceMethodRefInfo.class, 45, 3),
            new Tag("CONSTANT_NameAndType", 12, NameAndTypeInfo.class, 45, 3),
            new Tag("CONSTANT_MethodHandle", 15, MethodHandleInfo.class, 51, 0),
            new Tag("CONSTANT_MethodType", 16, MethodTypeInfo.class, 51, 0),
            new Tag("CONSTANT_Dynamic", 17, DynamicInfo.class, 55, 0),
            new Tag("CONSTANT_InvokeDynamic", 18, InvokeDynamicInfo.class, 51, 0),
            new Tag("CONSTANT_Module", 19, ModuleInfo.class, 53, 0),
            new Tag("CONSTANT_Package", 20, PackageInfo.class, 53, 0),
    };

    /** Table 4.7-B, predefined class file attributes (by class file format), with the class the model reads the name into. */
    private static final AttributeRow[] ATTRIBUTES = {
            new AttributeRow("ConstantValue", ConstantValueAttribute.class, 45, 3),
            new AttributeRow("Code", CodeAttribute.class, 45, 3),
            new AttributeRow("Exceptions", ExceptionsAttribute.class, 45, 3),
            new AttributeRow("SourceFile", SourceFileAttribute.class, 45, 3),
            new AttributeRow("LineNumberTable", LineNumberTableAttribute.class, 45, 3),
            new AttributeRow("LocalVariableTable", LocalVariableTableAttribute.class, 45, 3),
            new AttributeRow("InnerClasses", InnerClassesAttribute.class, 45, 3),
            new AttributeRow("Synthetic", SyntheticAttribute.class, 45, 3),
            new AttributeRow("Deprecated", DeprecatedAttribute.class, 45, 3),
            new AttributeRow("EnclosingMethod", EnclosingMethodAttribute.class, 49, 0),
            new AttributeRow("Signature", SignatureAttribute.class, 49, 0),
            new AttributeRow("SourceDebugExtension", SourceDebugExtensionAttribute.class, 49, 0),
            new AttributeRow("LocalVariableTypeTable", LocalVariableTypeTableAttribute.class, 49, 0),
            new AttributeRow("RuntimeVisibleAnnotations", RuntimeVisibleAnnotationsAttribute.class, 49, 0),
            new AttributeRow("RuntimeInvisibleAnnotations", RuntimeInvisibleAnnotationsAttribute.class, 49, 0),
            new AttributeRow("RuntimeVisibleParameterAnnotations", RuntimeVisibleParameterAnnotationsAttribute.class, 49, 0),
            new AttributeRow("RuntimeInvisibleParameterAnnotations", RuntimeInvisibleParameterAnnotationsAttribute.class, 49, 0),
            new AttributeRow("AnnotationDefault", AnnotationDefaultAttribute.class, 49, 0),
            new AttributeRow("StackMapTable", StackMapTable.class, 50, 0),
            new AttributeRow("BootstrapMethods", BootstrapMethodsAttribute.class, 51, 0),
            new AttributeRow("RuntimeVisibleTypeAnnotations", RuntimeVisibleTypeAnnotationsAttribute.class, 52, 0),
            new AttributeRow("RuntimeInvisibleTypeAnnotations", RuntimeInvisibleTypeAnnotationsAttribute.class, 52, 0),
            new AttributeRow("MethodParameters", MethodParametersAttribute.class, 52, 0),
            new AttributeRow("Module", ModuleAttribute.class, 53, 0),
            new AttributeRow("ModulePackages", ModulePackagesAttribute.class, 53, 0),
            new AttributeRow("ModuleMainClass", ModuleMainClassAttribute.class, 53, 0),
            new AttributeRow("NestHost", NestHostAttribute.class, 55, 0),
            new AttributeRow("NestMembers", NestMembersAttribute.class, 55, 0),
            new AttributeRow("Record", RecordAttribute.class, 60, 0),
            new AttributeRow("PermittedSubclasses", PermittedSubclassesAttribute.class, 61, 0),
    };

    /**
     * The classes of the attribute dispatch table that are not a structure of the
     * specification: {@code UnknownAttribute} is what every attribute name outside table
     * 4.7-B is read into (section 4.7.1), so there is no version to compare it with.
     */
    private static final List<Class<?>> OUTSIDE_THE_TABLES = List.of(UnknownAttribute.class);

    /** The one instruction of the operation dispatch table that the specification gives a version: {@code invokedynamic}. */
    private static final OperationRow INVOKEDYNAMIC = new OperationRow(InvokeDynamicOperation.class, 51, 0);

    @Test
    public void testEveryTagSelectsTheClassOfItsRow() throws Exception {
        for (Tag row : CONSTANT_POOL) {
            ConstantPoolItem item = new ConstantPoolItem();
            item.setTag((byte) row.tag());
            Assert.assertEquals(item.getInheritor(), row.type(), "tag " + row.tag() + " (" + row.kind() + ") is read as");
        }
    }

    @Test
    public void testEveryAttributeNameSelectsTheClassOfItsRow() throws Exception {
        for (AttributeRow row : ATTRIBUTES) {
            Assert.assertEquals(attributeNamed(row.name()).getInheritor(), row.type(), "attribute " + row.name() + " is read as");
        }
    }

    @Test
    public void testTheConstantsAfter453CarryTheVersionOfTheTable() throws Exception {
        for (Tag row : CONSTANT_POOL) {
            if (row.since453()) {
                continue;
            }
            Assert.assertEquals(since(row.type()), row.version(),
                    row.kind() + " (tag " + row.tag() + ") is first defined in " + row + " by table 4.4-B, so "
                            + row.type().getSimpleName() + " carries @Since(" + row + ")");
        }
    }

    @Test
    public void testTheAttributesAfter453CarryTheVersionOfTheTable() throws Exception {
        for (AttributeRow row : ATTRIBUTES) {
            if (row.since453()) {
                continue;
            }
            Assert.assertEquals(since(row.type()), row.version(),
                    "attribute " + row.name() + " is first defined in " + row + " by table 4.7-B, so "
                            + row.type().getSimpleName() + " carries @Since(" + row + ")");
        }
    }

    @Test
    public void testTheStructuresOf453CarryNoSince() throws Exception {
        // everything the first version of the format has exists everywhere and is not marked
        for (Tag row : CONSTANT_POOL) {
            if (row.since453()) {
                Assert.assertNull(since(row.type()), row.kind() + " exists since 45.3 and carries no @Since");
            }
        }
        for (AttributeRow row : ATTRIBUTES) {
            if (row.since453()) {
                Assert.assertNull(since(row.type()), "attribute " + row.name() + " exists since 45.3 and carries no @Since");
            }
        }
        for (Class<?> type : OUTSIDE_THE_TABLES) {
            Assert.assertNull(since(type), type.getSimpleName() + " is no structure of the specification and carries no @Since");
        }
    }

    @Test
    public void testEveryConstantOfTheDispatchTableIsInTheTable() throws Exception {
        Set<Class<?>> rows = new HashSet<Class<?>>();
        for (Tag row : CONSTANT_POOL) {
            Assert.assertTrue(rows.add(row.type()), "table 4.4-B names " + row.type() + " twice");
        }
        Collection<Class<? extends ConstantPoolItem>> dispatched = new ConstantPoolItem().getInheritors();
        Assert.assertEquals(new HashSet<Class<?>>(dispatched).size(), CONSTANT_POOL.length, "the seventeen tags of table 4.4-A");
        for (Class<?> type : rows) {
            Assert.assertTrue(dispatched.contains(type), "table 4.4-B names " + type.getSimpleName()
                    + ", but the model dispatches no tag to it: a structure was renamed or removed, the table here is out of date");
        }
        for (Class<? extends ConstantPoolItem> type : dispatched) {
            Assert.assertTrue(rows.contains(type), "the model dispatches a tag to " + type.getSimpleName()
                    + ", which is in no list: a new structure needs its row of table 4.4-B here and its @Since");
        }
    }

    @Test
    public void testEveryAttributeOfTheDispatchTableIsInAList() throws Exception {
        Set<Class<?>> listed = new HashSet<Class<?>>();
        for (AttributeRow row : ATTRIBUTES) {
            Assert.assertTrue(listed.add(row.type()), "table 4.7-B names " + row.type() + " twice");
        }
        listed.addAll(OUTSIDE_THE_TABLES);
        Collection<Class<? extends Attribute>> dispatched = new Attribute().getInheritors();
        Assert.assertEquals(new HashSet<Class<?>>(dispatched).size(), ATTRIBUTES.length + OUTSIDE_THE_TABLES.size(),
                "the thirty predefined attributes and " + OUTSIDE_THE_TABLES);
        for (Class<?> type : listed) {
            Assert.assertTrue(dispatched.contains(type), type.getSimpleName() + " is listed here, but the model dispatches no attribute to it:"
                    + " a structure was renamed or removed, the table here is out of date");
        }
        for (Class<? extends Attribute> type : dispatched) {
            Assert.assertTrue(listed.contains(type), "the model dispatches an attribute name to " + type.getSimpleName()
                    + ", which is in neither list: a new structure needs its row of table 4.7-B here and its @Since");
        }
    }

    @Test
    public void testOnlyInvokedynamicCarryASinceAmongTheInstructions() throws Exception {
        Collection<Class<? extends Operation>> dispatched = new Operation().getInheritors();
        Set<Class<?>> annotated = new TreeSet<Class<?>>(Comparator.comparing(Class::getName));
        for (Class<? extends Operation> type : dispatched) {
            if (since(type) != null) {
                annotated.add(type);
            }
        }
        Assert.assertEquals(annotated, Set.of(INVOKEDYNAMIC.type()), "invokedynamic is the one instruction the specification gives a version for");
        Assert.assertEquals(since(INVOKEDYNAMIC.type()), INVOKEDYNAMIC.version(),
                "invokedynamic is first defined in " + INVOKEDYNAMIC + ", so " + INVOKEDYNAMIC.type().getSimpleName()
                        + " carries @Since(" + INVOKEDYNAMIC + ")");
    }

    @Test
    public void testNoOtherClassOfTheModelCarryASince() throws Exception {
        // the nested structures — Requires, RecordComponentInfo, Path and the others — never
        // occur without their parent and are not marked: appendix A of the plan is the whole list
        Set<Class<?>> expected = new TreeSet<Class<?>>(Comparator.comparing(Class::getName));
        for (Tag row : CONSTANT_POOL) {
            if (!row.since453()) {
                expected.add(row.type());
            }
        }
        for (AttributeRow row : ATTRIBUTES) {
            if (!row.since453()) {
                expected.add(row.type());
            }
        }
        expected.add(INVOKEDYNAMIC.type());
        Assert.assertEquals(expected.size(), 28, "six constants, twenty-one attributes and invokedynamic");
        Set<Class<?>> annotated = new TreeSet<Class<?>>(Comparator.comparing(Class::getName));
        for (Class<?> type : classesOfTheModel()) {
            if (since(type) != null) {
                annotated.add(type);
            }
        }
        Assert.assertEquals(annotated, expected, "the classes that carry a @Since are exactly those of the tables");
    }

    @Test
    public void testSinceIsKeptUntilRunTimeAndIsForClasses() throws Exception {
        Class<?> since = sinceType();
        Retention retention = since.getAnnotation(Retention.class);
        Assert.assertNotNull(retention, "@Since must say how long it is kept");
        Assert.assertEquals(retention.value(), RetentionPolicy.RUNTIME, "the validator reads @Since from a loaded class");
        Target target = since.getAnnotation(Target.class);
        Assert.assertNotNull(target, "@Since must say what it marks");
        Assert.assertEquals(target.value().length, 1, "@Since marks classes only");
        Assert.assertEquals(target.value()[0], java.lang.annotation.ElementType.TYPE);
        Assert.assertEquals(since.getDeclaredMethod("major").getReturnType(), int.class);
        Assert.assertEquals(since.getDeclaredMethod("minor").getReturnType(), int.class);
        Assert.assertEquals(since.getDeclaredMethod("minor").getDefaultValue(), 0, "a structure of a final version is @Since(major)");
    }

    /** One row of table 4.4-B. */
    private record Tag(String kind, int tag, Class<?> type, int major, int minor) {
        boolean since453() {
            return major == 45 && minor == 3;
        }

        int[] version() {
            return new int[]{major, minor};
        }

        @Override
        public String toString() {
            return major + "." + minor;
        }
    }

    /** One row of table 4.7-B. */
    private record AttributeRow(String name, Class<?> type, int major, int minor) {
        boolean since453() {
            return major == 45 && minor == 3;
        }

        int[] version() {
            return new int[]{major, minor};
        }

        @Override
        public String toString() {
            return major + "." + minor;
        }
    }

    /** The row of appendix A of the plan for the instructions. */
    private record OperationRow(Class<?> type, int major, int minor) {
        int[] version() {
            return new int[]{major, minor};
        }

        @Override
        public String toString() {
            return major + "." + minor;
        }
    }

    /** An {@code Attribute} whose name index leads to a UTF-8 constant with the given name. */
    private static Attribute attributeNamed(String name) {
        Utf8Info utf8 = new Utf8Info();
        utf8.setBytes(name.getBytes(StandardCharsets.ISO_8859_1));
        Attribute attribute = new Attribute();
        attribute.setConstantPoolList(List.of(utf8));
        attribute.setAttributeNameIndex((short) 1);
        return attribute;
    }

    /** The annotation type; fails the test when the project has none. */
    private static Class<?> sinceType() {
        try {
            return Class.forName(SINCE);
        } catch (ClassNotFoundException e) {
            Assert.fail("there is no @" + SINCE + " to mark the structures that appeared after 45.3 with their version (plan task 3.2)");
            return null;
        }
    }

    /** {@code {major, minor}} of the {@code @Since} of the class, or {@code null} when it carries none. */
    private static int[] since(Class<?> type) throws Exception {
        Class<?> sinceType = sinceType();
        Method major = sinceType.getDeclaredMethod("major");
        Method minor = sinceType.getDeclaredMethod("minor");
        for (Annotation annotation : type.getAnnotations()) {
            if (annotation.annotationType() == sinceType) {
                return new int[]{(Integer) major.invoke(annotation), (Integer) minor.invoke(annotation)};
            }
        }
        return null;
    }

    /** Every class of the model, under {@code annotate4j.classfile.structure}. */
    private static List<Class<?>> classesOfTheModel() throws Exception {
        URL root = Attribute.class.getProtectionDomain().getCodeSource().getLocation();
        String prefix = "annotate4j/classfile/structure/";
        List<Class<?>> classes = new ArrayList<Class<?>>();
        Path directory = Path.of(root.toURI());
        if (Files.isDirectory(directory)) {
            try (Stream<Path> files = Files.walk(directory.resolve(prefix))) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = directory.relativize(file).toString().replace('\\', '/');
                    if (name.startsWith(prefix) && name.endsWith(".class")) {
                        classes.add(Class.forName(name.substring(0, name.length() - ".class".length()).replace('/', '.'), false,
                                SinceTablesTest.class.getClassLoader()));
                    }
                }
            }
        } else {
            try (ZipInputStream zip = new ZipInputStream(root.openStream())) {
                for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    String name = entry.getName();
                    if (name.startsWith(prefix) && name.endsWith(".class")) {
                        classes.add(Class.forName(name.substring(0, name.length() - ".class".length()).replace('/', '.'), false,
                                SinceTablesTest.class.getClassLoader()));
                    }
                }
            }
        }
        Assert.assertTrue(classes.size() > 200, "the model of " + root + " has more than two hundred classes, found " + classes.size());
        return classes;
    }
}
