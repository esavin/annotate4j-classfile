package annotate4j.classfile.link;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The classification of the index fields of the model (plan task 3.1): every ordered field
 * of the type {@code short}, {@code short[]} or {@code List<Short>} that is reachable from
 * {@code ClassFile} has exactly one row in the site table — its {@link SiteKind} — and the
 * table is checked against the type graph of the model, so that a field the model gains
 * later without a row makes the linker refuse to start. The expected table is written out
 * here once, field by field, from the JVM specification: it is the independent second copy
 * of the table the linker is built on.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class SiteTableTest {

    private static final String MODEL = "annotate4j.classfile.structure.";

    /** The table of the plan, section 4.3.1: the simple name of the declaring class, then field → kind. */
    private static final Map<String, Map<String, SiteKind>> EXPECTED = expected();

    /** The fields the specification allows to be zero: zero means "there is none" there. */
    private static final Set<String> ZERO_ALLOWED = Set.of(
            key("ClassFile", "superClassIndex"),
            key("InnerClass", "outerClassInfoIndex"),
            key("InnerClass", "innerNameIndex"),
            key("attribute.EnclosingMethodAttribute", "methodIndex"),
            key("attribute.ModuleAttribute", "moduleVersionIndex"),
            key("attribute.module.Requires", "requiresVersionIndex"),
            key("ExceptionTable", "catchType"),
            key("attribute.Parameter", "nameIndex"));

    @Test
    public void testEveryOrderedIndexFieldOfTheModelHasExactlyOneKind() {
        Map<String, SiteKind> rows = SiteTable.rows();
        Map<String, SiteKind> expected = new TreeMap<String, SiteKind>();
        for (Map.Entry<String, Map<String, SiteKind>> owner : EXPECTED.entrySet()) {
            for (Map.Entry<String, SiteKind> field : owner.getValue().entrySet()) {
                expected.put(key(owner.getKey(), field.getKey()), field.getValue());
            }
        }
        Assert.assertEquals(new TreeMap<String, SiteKind>(rows), expected,
                "the site table is the table of plan task 3.1: every ordered short, short[] and List<Short> field"
                        + " of the model exactly once");
        Assert.assertEquals(rows.size(), 143, "143 ordered index fields");
        Set<String> classes = new TreeSet<String>();
        for (String row : rows.keySet()) {
            classes.add(row.substring(0, row.indexOf('#')));
        }
        Assert.assertEquals(classes.size(), 71, "in 71 classes of the model");
    }

    @Test
    public void testTheSelfCheckCoversEveryOrderedShortFieldReachableFromTheClassFile() {
        Set<String> scope = SiteTable.scope();
        Assert.assertEquals(scope, SiteTable.rows().keySet(),
                "the scope of the self-check — every ordered field of type short, short[] or List<Short> reachable"
                        + " from ClassFile through the type graph — is exactly the table");
        Assert.assertEquals(scope.size(), 143, "143 fields in the scope");
        // a field of the type byte, int or long can not hold a pool index — an index is a u2 — and is not in the scope
        for (String outOfScope : List.of("ClassFile#magic", "attribute.Attribute#attributeLength", "ElementValue#tag",
                "annotation.target.TargetTypeAndInfo#targetType", "constantpool.FourByteNumberInfo#bytes",
                "constantpool.EightByteNumberInfo#highBytes", "constantpool.Utf8Info#bytes", "attribute.CodeAttribute#code",
                "attribute.CodeAttribute#codeLength", "attribute.MethodHandleInfo#referenceKind")) {
            Assert.assertFalse(scope.contains(MODEL + outOfScope), "a field of the type byte, int or long is not in the scope: "
                    + outOfScope);
        }
        // and the check passes for the table as it is
        SiteTable.check();
    }

    @Test
    public void testATableWithoutOneRowIsRefusedNamingTheClassAndTheField() {
        IllegalStateException first = Assert.expectThrows(IllegalStateException.class,
                () -> SiteTable.checkWithout(MODEL + "attribute.NestMembersAttribute#classes"));
        Assert.assertTrue(first.getMessage().contains("NestMembersAttribute"), first.getMessage());
        Assert.assertTrue(first.getMessage().contains("classes"), first.getMessage());

        IllegalStateException second = Assert.expectThrows(IllegalStateException.class,
                () -> SiteTable.checkWithout(MODEL + "Field#nameIndex"));
        Assert.assertTrue(second.getMessage().contains("Field"), second.getMessage());
        Assert.assertTrue(second.getMessage().contains("nameIndex"), second.getMessage());
    }

    @Test
    public void testTheListsWhoseNameDoesNotSayIndexAreClassified() {
        // the heuristic of the validator's rule S-06 by the name "Index" missed the two class lists
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.NestMembersAttribute#classes"), SiteKind.CLASS_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.PermittedSubclassesAttribute#classes"), SiteKind.CLASS_INDEX);
        // the lists of the module descriptor
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.ModuleAttribute#usesIndex"), SiteKind.CLASS_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.module.Exports#exportsToIndex"), SiteKind.MODULE_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.module.Opens#opensToIndex"), SiteKind.MODULE_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.module.Provides#providesWithIndex"), SiteKind.CLASS_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.ModulePackagesAttribute#packageIndex"), SiteKind.PACKAGE_INDEX);
        // the bootstrap arguments and the tables of the class file
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.BootstrapMethod#bootstrapArguments"), SiteKind.CONSTANT_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "ClassFile#interfaceIndexList"), SiteKind.CLASS_INDEX);
        Assert.assertEquals(SiteTable.kind(MODEL + "attribute.ExceptionsAttribute#exceptionIndexTable"), SiteKind.CLASS_INDEX);
        // a field that is not an index field has no row
        Assert.assertNull(SiteTable.kind(MODEL + "attribute.Attribute#attributeLength"));
        Assert.assertNull(SiteTable.kind(MODEL + "ClassFile#magic"));
    }

    @Test
    public void testTheZeroIndexesTheSpecificationAllows() {
        for (String field : ZERO_ALLOWED) {
            Assert.assertTrue(SiteTable.zeroAllowed(field), "zero means \"there is none\": " + field);
        }
        for (String field : List.of("ClassFile#thisClassIndex", "Field#nameIndex", "attribute.NestHostAttribute#hostClassIndex",
                "ExceptionTable#startPc", "InnerClass#innerClassInfoIndex", "constantpool.StringInfo#stringIndex")) {
            Assert.assertFalse(SiteTable.zeroAllowed(MODEL + field), "a zero here is a broken index: " + field);
        }
    }

    @Test
    public void testTheSiteKindsKnowTheirRoles() {
        for (SiteKind kind : SiteKind.values()) {
            Assert.assertEquals(kind.isPoolIndex(), kind != SiteKind.NOT_POOL, kind.name());
        }
        for (SiteKind kind : SiteKind.values()) {
            boolean typeRole = kind == SiteKind.CLASS_NAME || kind == SiteKind.DESCRIPTOR || kind == SiteKind.SIGNATURE;
            Assert.assertEquals(kind.isTypeRole(), typeRole, "the type roles are CLASS_NAME, DESCRIPTOR and SIGNATURE: " + kind);
            boolean utf8Role = typeRole || kind == SiteKind.MEMBER_NAME || kind == SiteKind.ANNOTATION_ELEMENT
                    || kind == SiteKind.ENUM_CONSTANT || kind == SiteKind.INNER_NAME || kind == SiteKind.STRING
                    || kind == SiteKind.ANNOTATION_STRING || kind == SiteKind.TEXT;
            Assert.assertEquals(kind.isUtf8Role(), utf8Role, "the roles a CONSTANT_Utf8_info entry can have: " + kind);
        }
    }

    private static String key(String owner, String field) {
        return MODEL + owner + "#" + field;
    }

    private static Map<String, SiteKind> fields(Object... namesAndKinds) {
        Map<String, SiteKind> fields = new LinkedHashMap<String, SiteKind>();
        for (int i = 0; i < namesAndKinds.length; i += 2) {
            fields.put((String) namesAndKinds[i], (SiteKind) namesAndKinds[i + 1]);
        }
        return fields;
    }

    private static Map<String, Map<String, SiteKind>> expected() {
        Map<String, Map<String, SiteKind>> table = new LinkedHashMap<String, Map<String, SiteKind>>();
        table.put("ClassFile", fields(
                "minorVersion", SiteKind.NOT_POOL, "majorVersion", SiteKind.NOT_POOL, "constantPoolCount", SiteKind.NOT_POOL,
                "accessFlag", SiteKind.NOT_POOL, "thisClassIndex", SiteKind.CLASS_INDEX, "superClassIndex", SiteKind.CLASS_INDEX,
                "interfacesCount", SiteKind.NOT_POOL, "interfaceIndexList", SiteKind.CLASS_INDEX, "fieldsCount", SiteKind.NOT_POOL,
                "methodsCount", SiteKind.NOT_POOL, "attributesCount", SiteKind.NOT_POOL));
        table.put("Field", fields(
                "accessFlags", SiteKind.NOT_POOL, "nameIndex", SiteKind.MEMBER_NAME, "descriptorIndex", SiteKind.DESCRIPTOR,
                "attributesCount", SiteKind.NOT_POOL));
        table.put("Method", fields(
                "accessFlags", SiteKind.NOT_POOL, "nameIndex", SiteKind.MEMBER_NAME, "descriptorIndex", SiteKind.DESCRIPTOR,
                "attributesCount", SiteKind.NOT_POOL));
        table.put("InnerClass", fields(
                "innerClassInfoIndex", SiteKind.CLASS_INDEX, "outerClassInfoIndex", SiteKind.CLASS_INDEX,
                "innerNameIndex", SiteKind.INNER_NAME, "innerClassAccessFlags", SiteKind.NOT_POOL));
        table.put("ExceptionTable", fields(
                "startPc", SiteKind.NOT_POOL, "endPc", SiteKind.NOT_POOL, "handlerPc", SiteKind.NOT_POOL,
                "catchType", SiteKind.CLASS_INDEX));
        table.put("LineNumberTable", fields("startPc", SiteKind.NOT_POOL, "lineNumber", SiteKind.NOT_POOL));
        table.put("LocalVariableTable", fields(
                "startPc", SiteKind.NOT_POOL, "length", SiteKind.NOT_POOL, "nameIndex", SiteKind.TEXT,
                "descriptorIndex", SiteKind.DESCRIPTOR, "index", SiteKind.NOT_POOL));
        table.put("LocalVariableTypeTable", fields(
                "startPc", SiteKind.NOT_POOL, "length", SiteKind.NOT_POOL, "nameIndex", SiteKind.TEXT,
                "signatureIndex", SiteKind.SIGNATURE, "index", SiteKind.NOT_POOL));
        // the constant pool
        table.put("constantpool.ClassInfo", fields("nameIndex", SiteKind.CLASS_NAME));
        table.put("constantpool.CommonDynamicInfo", fields(
                "bootstrapMethodAttrIndex", SiteKind.NOT_POOL, "nameAndTypeIndex", SiteKind.NAT_INDEX));
        table.put("constantpool.CommonRefInfo", fields(
                "classIndex", SiteKind.CLASS_INDEX, "nameAndTypeIndex", SiteKind.NAT_INDEX));
        table.put("constantpool.MethodHandleInfo", fields("referenceIndex", SiteKind.MEMBER_REF_INDEX));
        table.put("constantpool.MethodTypeInfo", fields("descriptorIndex", SiteKind.DESCRIPTOR));
        table.put("constantpool.ModuleInfo", fields("nameIndex", SiteKind.TEXT));
        table.put("constantpool.NameAndTypeInfo", fields(
                "nameIndex", SiteKind.MEMBER_NAME, "descriptorIndex", SiteKind.DESCRIPTOR));
        table.put("constantpool.PackageInfo", fields("nameIndex", SiteKind.TEXT));
        table.put("constantpool.StringInfo", fields("stringIndex", SiteKind.STRING));
        table.put("constantpool.Utf8Info", fields("length", SiteKind.NOT_POOL));
        // the attributes
        table.put("attribute.Attribute", fields("attributeNameIndex", SiteKind.TEXT));
        table.put("attribute.BootstrapMethod", fields(
                "bootstrapMethodRef", SiteKind.METHOD_HANDLE_INDEX, "numBootstrapArguments", SiteKind.NOT_POOL,
                "bootstrapArguments", SiteKind.CONSTANT_INDEX));
        table.put("attribute.BootstrapMethodsAttribute", fields("numBootstrapMethods", SiteKind.NOT_POOL));
        table.put("attribute.CodeAttribute", fields(
                "maxStack", SiteKind.NOT_POOL, "maxLocals", SiteKind.NOT_POOL, "exceptionTableLength", SiteKind.NOT_POOL,
                "attributesCount", SiteKind.NOT_POOL));
        table.put("attribute.ConstantValueAttribute", fields("constantValueIndex", SiteKind.CONSTANT_INDEX));
        table.put("attribute.EnclosingMethodAttribute", fields(
                "classIndex", SiteKind.CLASS_INDEX, "methodIndex", SiteKind.NAT_INDEX));
        table.put("attribute.ExceptionsAttribute", fields(
                "exceptionsCount", SiteKind.NOT_POOL, "exceptionIndexTable", SiteKind.CLASS_INDEX));
        table.put("attribute.InnerClassesAttribute", fields("classesCount", SiteKind.NOT_POOL));
        table.put("attribute.LineNumberTableAttribute", fields("lineNumberTableLength", SiteKind.NOT_POOL));
        table.put("attribute.LocalVariableTableAttribute", fields("localVariableTableLength", SiteKind.NOT_POOL));
        table.put("attribute.LocalVariableTypeTableAttribute", fields("localVariableTypeTableLength", SiteKind.NOT_POOL));
        table.put("attribute.ModuleAttribute", fields(
                "moduleNameIndex", SiteKind.MODULE_INDEX, "moduleFlags", SiteKind.NOT_POOL, "moduleVersionIndex", SiteKind.TEXT,
                "requiresCount", SiteKind.NOT_POOL, "exportsCount", SiteKind.NOT_POOL, "opensCount", SiteKind.NOT_POOL,
                "usesCount", SiteKind.NOT_POOL, "usesIndex", SiteKind.CLASS_INDEX, "providesCount", SiteKind.NOT_POOL));
        table.put("attribute.ModuleMainClassAttribute", fields("mainClassIndex", SiteKind.CLASS_INDEX));
        table.put("attribute.ModulePackagesAttribute", fields(
                "packageCount", SiteKind.NOT_POOL, "packageIndex", SiteKind.PACKAGE_INDEX));
        table.put("attribute.NestHostAttribute", fields("hostClassIndex", SiteKind.CLASS_INDEX));
        table.put("attribute.NestMembersAttribute", fields(
                "numberOfClasses", SiteKind.NOT_POOL, "classes", SiteKind.CLASS_INDEX));
        table.put("attribute.Parameter", fields("nameIndex", SiteKind.TEXT, "accessFlags", SiteKind.NOT_POOL));
        table.put("attribute.PermittedSubclassesAttribute", fields(
                "numberOfClasses", SiteKind.NOT_POOL, "classes", SiteKind.CLASS_INDEX));
        table.put("attribute.RecordAttribute", fields("componentsCount", SiteKind.NOT_POOL));
        table.put("attribute.RecordComponentInfo", fields(
                "nameIndex", SiteKind.MEMBER_NAME, "descriptorIndex", SiteKind.DESCRIPTOR,
                "attributesCount", SiteKind.NOT_POOL));
        table.put("attribute.RuntimeInvisibleAnnotationsAttribute", fields("annotationsCount", SiteKind.NOT_POOL));
        table.put("attribute.RuntimeInvisibleTypeAnnotationsAttribute", fields("numAnnotations", SiteKind.NOT_POOL));
        table.put("attribute.RuntimeVisibleAnnotationsAttribute", fields("annotationsCount", SiteKind.NOT_POOL));
        table.put("attribute.RuntimeVisibleTypeAnnotationsAttribute", fields("numAnnotations", SiteKind.NOT_POOL));
        table.put("attribute.SignatureAttribute", fields("signatureIndex", SiteKind.SIGNATURE));
        table.put("attribute.SourceFileAttribute", fields("sourceFileIndex", SiteKind.TEXT));
        table.put("attribute.StackMapTable", fields("entriesCount", SiteKind.NOT_POOL));
        // the directives of the Module attribute
        table.put("attribute.module.Exports", fields(
                "exportsIndex", SiteKind.PACKAGE_INDEX, "exportsFlags", SiteKind.NOT_POOL, "exportsToCount", SiteKind.NOT_POOL,
                "exportsToIndex", SiteKind.MODULE_INDEX));
        table.put("attribute.module.Opens", fields(
                "opensIndex", SiteKind.PACKAGE_INDEX, "opensFlags", SiteKind.NOT_POOL, "opensToCount", SiteKind.NOT_POOL,
                "opensToIndex", SiteKind.MODULE_INDEX));
        table.put("attribute.module.Provides", fields(
                "providesIndex", SiteKind.CLASS_INDEX, "providesWithCount", SiteKind.NOT_POOL,
                "providesWithIndex", SiteKind.CLASS_INDEX));
        table.put("attribute.module.Requires", fields(
                "requiresIndex", SiteKind.MODULE_INDEX, "requiresFlags", SiteKind.NOT_POOL,
                "requiresVersionIndex", SiteKind.TEXT));
        // the annotations
        table.put("annotation.Annotation", fields("typeIndex", SiteKind.DESCRIPTOR, "elementValuePairsCount", SiteKind.NOT_POOL));
        table.put("annotation.ArrayValue", fields("valuesCount", SiteKind.NOT_POOL));
        table.put("annotation.ClassInfoIndex", fields("classInfoIndex", SiteKind.DESCRIPTOR));
        // a constant of an annotation element: ANNOTATION_STRING for the tag 's', CONSTANT_INDEX for every other tag
        table.put("annotation.ConstValueIndex", fields("constValueIndex", SiteKind.CONSTANT_INDEX));
        table.put("annotation.ElementValuePair", fields("elementNameIndex", SiteKind.ANNOTATION_ELEMENT));
        table.put("annotation.EnumConstValue", fields(
                "typeNameIndex", SiteKind.DESCRIPTOR, "constNameIndex", SiteKind.ENUM_CONSTANT));
        table.put("annotation.ParameterAnnotation", fields("annotationsCount", SiteKind.NOT_POOL));
        table.put("annotation.TypeAnnotation", fields(
                "typeIndex", SiteKind.DESCRIPTOR, "elementValuePairsCount", SiteKind.NOT_POOL));
        table.put("annotation.target.CatchTarget", fields("exceptionTableIndex", SiteKind.NOT_POOL));
        table.put("annotation.target.LocalvarTarget", fields("tableLength", SiteKind.NOT_POOL));
        table.put("annotation.target.OffsetTarget", fields("offset", SiteKind.NOT_POOL));
        table.put("annotation.target.SupertypeTarget", fields("supertypeIndex", SiteKind.NOT_POOL));
        table.put("annotation.target.Table", fields(
                "startPc", SiteKind.NOT_POOL, "length", SiteKind.NOT_POOL, "index", SiteKind.NOT_POOL));
        table.put("annotation.target.ThrowsTarget", fields("throwsTypeIndex", SiteKind.NOT_POOL));
        table.put("annotation.target.TypeArgumentTarget", fields("offset", SiteKind.NOT_POOL));
        // the stack map frames
        table.put("stackmapframe.AppendFrame", fields("offsetDelta", SiteKind.NOT_POOL));
        table.put("stackmapframe.ChopFrame", fields("offsetDelta", SiteKind.NOT_POOL));
        table.put("stackmapframe.FullFrame", fields(
                "offsetDelta", SiteKind.NOT_POOL, "localsCount", SiteKind.NOT_POOL, "stackItemsCount", SiteKind.NOT_POOL));
        table.put("stackmapframe.SameFrameExtended", fields("offsetDelta", SiteKind.NOT_POOL));
        table.put("stackmapframe.SameLocals1StackItemExtended", fields("offsetDelta", SiteKind.NOT_POOL));
        table.put("stackmapframe.vti.ItemObject", fields("constantPoolIndex", SiteKind.CLASS_INDEX));
        table.put("stackmapframe.vti.ItemUninitialized", fields("offset", SiteKind.NOT_POOL));
        return table;
    }
}
