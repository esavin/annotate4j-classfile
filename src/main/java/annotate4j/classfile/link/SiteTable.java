package annotate4j.classfile.link;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.ExceptionTable;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.LineNumberTable;
import annotate4j.classfile.structure.LocalVariableTable;
import annotate4j.classfile.structure.LocalVariableTypeTable;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.annotation.Annotation;
import annotate4j.classfile.structure.annotation.ArrayValue;
import annotate4j.classfile.structure.annotation.ClassInfoIndex;
import annotate4j.classfile.structure.annotation.ConstValueIndex;
import annotate4j.classfile.structure.annotation.ElementValuePair;
import annotate4j.classfile.structure.annotation.EnumConstValue;
import annotate4j.classfile.structure.annotation.ParameterAnnotation;
import annotate4j.classfile.structure.annotation.TypeAnnotation;
import annotate4j.classfile.structure.annotation.target.CatchTarget;
import annotate4j.classfile.structure.annotation.target.LocalvarTarget;
import annotate4j.classfile.structure.annotation.target.OffsetTarget;
import annotate4j.classfile.structure.annotation.target.SupertypeTarget;
import annotate4j.classfile.structure.annotation.target.Table;
import annotate4j.classfile.structure.annotation.target.ThrowsTarget;
import annotate4j.classfile.structure.annotation.target.TypeArgumentTarget;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.ConstantValueAttribute;
import annotate4j.classfile.structure.attribute.EnclosingMethodAttribute;
import annotate4j.classfile.structure.attribute.ExceptionsAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.LineNumberTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTypeTableAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.ModuleMainClassAttribute;
import annotate4j.classfile.structure.attribute.ModulePackagesAttribute;
import annotate4j.classfile.structure.attribute.NestHostAttribute;
import annotate4j.classfile.structure.attribute.NestMembersAttribute;
import annotate4j.classfile.structure.attribute.Parameter;
import annotate4j.classfile.structure.attribute.PermittedSubclassesAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.SignatureAttribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import annotate4j.classfile.structure.attribute.StackMapTable;
import annotate4j.classfile.structure.attribute.module.Exports;
import annotate4j.classfile.structure.attribute.module.Opens;
import annotate4j.classfile.structure.attribute.module.Provides;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonDynamicInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.stackmapframe.AppendFrame;
import annotate4j.classfile.structure.stackmapframe.ChopFrame;
import annotate4j.classfile.structure.stackmapframe.FullFrame;
import annotate4j.classfile.structure.stackmapframe.SameFrameExtended;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItemExtended;
import annotate4j.classfile.structure.stackmapframe.vti.ItemObject;
import annotate4j.classfile.structure.stackmapframe.vti.ItemUninitialized;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.bin.utils.GenericTypeResolver;
import annotate4j.core.validation.TypeGraphWalker;
import annotate4j.core.validation.exceptions.ValidationException;

import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The classification of the index fields of the model (plan task 3.1): a row
 * {@code <declaring class>#<field>} → {@link SiteKind} for every ordered field of the
 * type {@code short}, {@code short[]} or {@code List<Short>} that is reachable from
 * {@code ClassFile}, and the fields the specification allows to be zero. The table is
 * checked against the type graph of the model — the {@code TypeGraphWalker} of core over
 * {@code ClassFile} — when the linker is created: a field of one of these types without a
 * row is an {@link IllegalStateException} that names the class and the field, so a
 * structure the model gains later without a row can not go unnoticed.
 * <p>
 * The rows are keyed by the class that declares the field, so a row of a base class —
 * {@code Attribute#attributeNameIndex}, {@code CommonRefInfo#classIndex} — covers every
 * subclass: an instance is classified by the declaring class of its field. The kind of
 * one field depends on the instance as well as on the table:
 * {@code ConstValueIndex#constValueIndex} is {@link SiteKind#ANNOTATION_STRING} when the
 * tag of the element value is {@code 's'} and {@link SiteKind#CONSTANT_INDEX} for every
 * other tag; the linker tells them apart when it walks the instance.
 * <p>
 * A field of the type {@code byte}, {@code int} or {@code long} has no row: an index into
 * the constant pool is a {@code u2}, and such a field can not hold one.
 *
 * @author Eugene Savin
 */
public final class SiteTable {

    /** The table, in the order of the structures of a class file. */
    private static final Map<String, SiteKind> ROWS = buildRows();

    /** A pool index the specification allows to be zero: zero means "there is none". */
    private static final Set<String> ZERO_ALLOWED = Set.of(
            row(ClassFile.class, "superClassIndex"),
            row(InnerClass.class, "outerClassInfoIndex"),
            row(InnerClass.class, "innerNameIndex"),
            row(EnclosingMethodAttribute.class, "methodIndex"),
            row(ModuleAttribute.class, "moduleVersionIndex"),
            row(Requires.class, "requiresVersionIndex"),
            row(ExceptionTable.class, "catchType"),
            row(Parameter.class, "nameIndex"));

    /** The scope of the self-check: the fields of the type graph of the model. */
    private static final Set<String> SCOPE = buildScope();

    private SiteTable() {
    }

    /**
     * The kind of an index field.
     *
     * @param row the field as {@code <declaring class>#<field>}
     * @return the kind, or {@code null} when the field has no row
     */
    public static SiteKind kind(String row) {
        return ROWS.get(row);
    }

    /**
     * The kind of an index field of a class of the model.
     *
     * @param owner the class that declares the field
     * @param field the name of the field
     * @return the kind, or {@code null} when the field has no row
     */
    public static SiteKind kind(Class<?> owner, String field) {
        return ROWS.get(row(owner, field));
    }

    /**
     * Whether the specification allows the index to be zero: zero means "there is none".
     *
     * @param row the field as {@code <declaring class>#<field>}
     * @return {@code true} when the field may be zero
     */
    public static boolean zeroAllowed(String row) {
        return ZERO_ALLOWED.contains(row);
    }

    /**
     * Whether the specification allows the index of a field of a class of the model to be zero.
     *
     * @param owner the class that declares the field
     * @param field the name of the field
     * @return {@code true} when the field may be zero
     */
    public static boolean zeroAllowed(Class<?> owner, String field) {
        return ZERO_ALLOWED.contains(row(owner, field));
    }

    /**
     * The table: every row with its kind — 143 fields in 71 classes.
     *
     * @return the rows by {@code <declaring class>#<field>}, an immutable map in a fixed order
     */
    public static Map<String, SiteKind> rows() {
        return ROWS;
    }

    /**
     * The scope of the self-check: every ordered field of the type {@code short},
     * {@code short[]} or {@code List<Short>} reachable from {@code ClassFile} through the
     * type graph of the model.
     *
     * @return the fields as {@code <declaring class>#<field>}, an immutable set in a fixed order
     */
    public static Set<String> scope() {
        return SCOPE;
    }

    /**
     * The self-check: every field of the scope has exactly one row. The linker runs it
     * when it is created.
     *
     * @throws IllegalStateException when a field of the scope has no row; the message names
     *                               the class and the field
     */
    public static void check() {
        check(ROWS);
    }

    /**
     * The self-check over the table without some of its rows — for the tests: removing a
     * row must be refused.
     *
     * @param without rows to leave out
     * @throws IllegalStateException naming the class and the field of a row that was left out
     */
    public static void checkWithout(String... without) {
        Map<String, SiteKind> reduced = new LinkedHashMap<String, SiteKind>(ROWS);
        for (String leftOut : without) {
            reduced.remove(leftOut);
        }
        check(Collections.unmodifiableMap(reduced));
    }

    /**
     * The self-check over a table: every field of the scope must have a row.
     *
     * @param table the rows by {@code <declaring class>#<field>}
     * @throws IllegalStateException naming the class and the field of the first field without a row
     */
    static void check(Map<String, SiteKind> table) {
        for (String field : SCOPE) {
            if (!table.containsKey(field)) {
                throw new IllegalStateException("no " + SiteKind.class.getSimpleName() + " for " + field
                        + ": every ordered field of the type short, short[] or List<Short> reachable from "
                        + ClassFile.class.getSimpleName() + " through the type graph of the model has a row in the"
                        + " site table (plan task 3.1)");
            }
        }
    }

    /** The row of a field: {@code <declaring class>#<field>}. */
    static String row(Class<?> owner, String field) {
        return owner.getName() + "#" + field;
    }

    // ---- the table, in the order of the structures of a class file ----

    private static Map<String, SiteKind> buildRows() {
        Map<String, SiteKind> rows = new LinkedHashMap<String, SiteKind>();
        // the ClassFile structure
        notPool(rows, ClassFile.class, "minorVersion", "majorVersion", "constantPoolCount", "accessFlag",
                "interfacesCount", "fieldsCount", "methodsCount", "attributesCount");
        kind(rows, SiteKind.CLASS_INDEX, ClassFile.class, "thisClassIndex", "superClassIndex", "interfaceIndexList");
        // field_info and method_info
        notPool(rows, Field.class, "accessFlags", "attributesCount");
        kind(rows, SiteKind.MEMBER_NAME, Field.class, "nameIndex");
        kind(rows, SiteKind.DESCRIPTOR, Field.class, "descriptorIndex");
        notPool(rows, Method.class, "accessFlags", "attributesCount");
        kind(rows, SiteKind.MEMBER_NAME, Method.class, "nameIndex");
        kind(rows, SiteKind.DESCRIPTOR, Method.class, "descriptorIndex");
        // the constant pool
        notPool(rows, Utf8Info.class, "length");
        kind(rows, SiteKind.CLASS_NAME, ClassInfo.class, "nameIndex");
        kind(rows, SiteKind.STRING, StringInfo.class, "stringIndex");
        kind(rows, SiteKind.MEMBER_NAME, NameAndTypeInfo.class, "nameIndex");
        kind(rows, SiteKind.DESCRIPTOR, NameAndTypeInfo.class, "descriptorIndex");
        kind(rows, SiteKind.DESCRIPTOR, MethodTypeInfo.class, "descriptorIndex");
        kind(rows, SiteKind.MEMBER_REF_INDEX, MethodHandleInfo.class, "referenceIndex");
        kind(rows, SiteKind.CLASS_INDEX, CommonRefInfo.class, "classIndex");
        kind(rows, SiteKind.NAT_INDEX, CommonRefInfo.class, "nameAndTypeIndex");
        notPool(rows, CommonDynamicInfo.class, "bootstrapMethodAttrIndex");    // an index of bootstrap_methods
        kind(rows, SiteKind.NAT_INDEX, CommonDynamicInfo.class, "nameAndTypeIndex");
        kind(rows, SiteKind.TEXT, ModuleInfo.class, "nameIndex");
        kind(rows, SiteKind.TEXT, PackageInfo.class, "nameIndex");
        // the attributes
        kind(rows, SiteKind.TEXT, Attribute.class, "attributeNameIndex");
        kind(rows, SiteKind.CONSTANT_INDEX, ConstantValueAttribute.class, "constantValueIndex");
        notPool(rows, CodeAttribute.class, "maxStack", "maxLocals", "exceptionTableLength", "attributesCount");
        notPool(rows, ExceptionTable.class, "startPc", "endPc", "handlerPc");
        kind(rows, SiteKind.CLASS_INDEX, ExceptionTable.class, "catchType");
        notPool(rows, StackMapTable.class, "entriesCount");
        notPool(rows, AppendFrame.class, "offsetDelta");
        notPool(rows, ChopFrame.class, "offsetDelta");
        notPool(rows, FullFrame.class, "offsetDelta", "localsCount", "stackItemsCount");
        notPool(rows, SameFrameExtended.class, "offsetDelta");
        notPool(rows, SameLocals1StackItemExtended.class, "offsetDelta");
        kind(rows, SiteKind.CLASS_INDEX, ItemObject.class, "constantPoolIndex");
        notPool(rows, ItemUninitialized.class, "offset");
        notPool(rows, ExceptionsAttribute.class, "exceptionsCount");
        kind(rows, SiteKind.CLASS_INDEX, ExceptionsAttribute.class, "exceptionIndexTable");
        notPool(rows, InnerClassesAttribute.class, "classesCount");
        kind(rows, SiteKind.CLASS_INDEX, InnerClass.class, "innerClassInfoIndex", "outerClassInfoIndex");
        kind(rows, SiteKind.INNER_NAME, InnerClass.class, "innerNameIndex");
        notPool(rows, InnerClass.class, "innerClassAccessFlags");
        kind(rows, SiteKind.CLASS_INDEX, EnclosingMethodAttribute.class, "classIndex");
        kind(rows, SiteKind.NAT_INDEX, EnclosingMethodAttribute.class, "methodIndex");
        kind(rows, SiteKind.SIGNATURE, SignatureAttribute.class, "signatureIndex");
        kind(rows, SiteKind.TEXT, SourceFileAttribute.class, "sourceFileIndex");
        notPool(rows, LineNumberTableAttribute.class, "lineNumberTableLength");
        notPool(rows, LineNumberTable.class, "startPc", "lineNumber");
        notPool(rows, LocalVariableTableAttribute.class, "localVariableTableLength");
        notPool(rows, LocalVariableTable.class, "startPc", "length", "index");
        kind(rows, SiteKind.TEXT, LocalVariableTable.class, "nameIndex");
        kind(rows, SiteKind.DESCRIPTOR, LocalVariableTable.class, "descriptorIndex");
        notPool(rows, LocalVariableTypeTableAttribute.class, "localVariableTypeTableLength");
        notPool(rows, LocalVariableTypeTable.class, "startPc", "length", "index");
        kind(rows, SiteKind.TEXT, LocalVariableTypeTable.class, "nameIndex");
        kind(rows, SiteKind.SIGNATURE, LocalVariableTypeTable.class, "signatureIndex");
        notPool(rows, BootstrapMethodsAttribute.class, "numBootstrapMethods");
        kind(rows, SiteKind.METHOD_HANDLE_INDEX, BootstrapMethod.class, "bootstrapMethodRef");
        notPool(rows, BootstrapMethod.class, "numBootstrapArguments");
        kind(rows, SiteKind.CONSTANT_INDEX, BootstrapMethod.class, "bootstrapArguments");
        kind(rows, SiteKind.TEXT, Parameter.class, "nameIndex");
        notPool(rows, Parameter.class, "accessFlags");
        notPool(rows, RuntimeVisibleAnnotationsAttribute.class, "annotationsCount");
        notPool(rows, RuntimeInvisibleAnnotationsAttribute.class, "annotationsCount");
        notPool(rows, RuntimeVisibleTypeAnnotationsAttribute.class, "numAnnotations");
        notPool(rows, RuntimeInvisibleTypeAnnotationsAttribute.class, "numAnnotations");
        notPool(rows, ParameterAnnotation.class, "annotationsCount");
        kind(rows, SiteKind.DESCRIPTOR, Annotation.class, "typeIndex");
        notPool(rows, Annotation.class, "elementValuePairsCount");
        kind(rows, SiteKind.DESCRIPTOR, TypeAnnotation.class, "typeIndex");
        notPool(rows, TypeAnnotation.class, "elementValuePairsCount");
        kind(rows, SiteKind.ANNOTATION_ELEMENT, ElementValuePair.class, "elementNameIndex");
        // a constant of an element of an annotation: ANNOTATION_STRING for the tag 's', CONSTANT_INDEX otherwise
        kind(rows, SiteKind.CONSTANT_INDEX, ConstValueIndex.class, "constValueIndex");
        kind(rows, SiteKind.DESCRIPTOR, EnumConstValue.class, "typeNameIndex");
        kind(rows, SiteKind.ENUM_CONSTANT, EnumConstValue.class, "constNameIndex");
        kind(rows, SiteKind.DESCRIPTOR, ClassInfoIndex.class, "classInfoIndex");
        notPool(rows, ArrayValue.class, "valuesCount");
        // the target_info of the type annotations
        notPool(rows, CatchTarget.class, "exceptionTableIndex");
        notPool(rows, SupertypeTarget.class, "supertypeIndex");
        notPool(rows, ThrowsTarget.class, "throwsTypeIndex");
        notPool(rows, OffsetTarget.class, "offset");
        notPool(rows, TypeArgumentTarget.class, "offset");
        notPool(rows, LocalvarTarget.class, "tableLength");
        notPool(rows, Table.class, "startPc", "length", "index");
        // the Module attribute and its directives
        kind(rows, SiteKind.MODULE_INDEX, ModuleAttribute.class, "moduleNameIndex");
        notPool(rows, ModuleAttribute.class, "moduleFlags", "requiresCount", "exportsCount", "opensCount",
                "usesCount", "providesCount");
        kind(rows, SiteKind.TEXT, ModuleAttribute.class, "moduleVersionIndex");
        kind(rows, SiteKind.CLASS_INDEX, ModuleAttribute.class, "usesIndex");
        kind(rows, SiteKind.MODULE_INDEX, Requires.class, "requiresIndex");
        notPool(rows, Requires.class, "requiresFlags");
        kind(rows, SiteKind.TEXT, Requires.class, "requiresVersionIndex");
        kind(rows, SiteKind.PACKAGE_INDEX, Exports.class, "exportsIndex");
        notPool(rows, Exports.class, "exportsFlags", "exportsToCount");
        kind(rows, SiteKind.MODULE_INDEX, Exports.class, "exportsToIndex");
        kind(rows, SiteKind.PACKAGE_INDEX, Opens.class, "opensIndex");
        notPool(rows, Opens.class, "opensFlags", "opensToCount");
        kind(rows, SiteKind.MODULE_INDEX, Opens.class, "opensToIndex");
        kind(rows, SiteKind.CLASS_INDEX, Provides.class, "providesIndex", "providesWithIndex");
        notPool(rows, Provides.class, "providesWithCount");
        kind(rows, SiteKind.CLASS_INDEX, ModuleMainClassAttribute.class, "mainClassIndex");
        notPool(rows, ModulePackagesAttribute.class, "packageCount");
        kind(rows, SiteKind.PACKAGE_INDEX, ModulePackagesAttribute.class, "packageIndex");
        kind(rows, SiteKind.CLASS_INDEX, NestHostAttribute.class, "hostClassIndex");
        notPool(rows, NestMembersAttribute.class, "numberOfClasses");
        kind(rows, SiteKind.CLASS_INDEX, NestMembersAttribute.class, "classes");
        notPool(rows, PermittedSubclassesAttribute.class, "numberOfClasses");
        kind(rows, SiteKind.CLASS_INDEX, PermittedSubclassesAttribute.class, "classes");
        notPool(rows, RecordAttribute.class, "componentsCount");
        kind(rows, SiteKind.MEMBER_NAME, RecordComponentInfo.class, "nameIndex");
        kind(rows, SiteKind.DESCRIPTOR, RecordComponentInfo.class, "descriptorIndex");
        notPool(rows, RecordComponentInfo.class, "attributesCount");
        return Collections.unmodifiableMap(rows);
    }

    private static void kind(Map<String, SiteKind> rows, SiteKind kind, Class<?> owner, String... fields) {
        for (String field : fields) {
            rows.put(row(owner, field), kind);
        }
    }

    private static void notPool(Map<String, SiteKind> rows, Class<?> owner, String... fields) {
        kind(rows, SiteKind.NOT_POOL, owner, fields);
    }

    // ---- the scope ----

    /**
     * Walks the type graph of the model from {@code ClassFile} with the
     * {@code TypeGraphWalker} of core — the fields with {@code @FieldOrder}, the types of
     * the fields, the arguments of the containers, the subclasses of the polymorphic
     * structures — and collects every ordered field of the type {@code short},
     * {@code short[]} or {@code List<Short>}.
     */
    private static Set<String> buildScope() {
        Set<String> scope = new LinkedHashSet<String>();
        try {
            new TypeGraphWalker(node -> {
                for (java.lang.reflect.Field field : node.getDeclaredFields()) {
                    if (isIndexField(field)) {
                        scope.add(row(node, field.getName()));
                    }
                }
                return true;
            }).walk(ClassFile.class);
        } catch (ValidationException e) {
            throw new IllegalStateException("the type graph of the model can not be walked", e);
        }
        return Collections.unmodifiableSet(scope);
    }

    /**
     * Whether a field is an ordered instance field whose type can hold a {@code u2}:
     * {@code short}, {@code short[]} or {@code List<Short>}. An index into the constant
     * pool is a {@code u2}; a field of the type {@code byte}, {@code int} or {@code long}
     * is never one.
     */
    static boolean isIndexField(java.lang.reflect.Field field) {
        if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()
                || field.getAnnotation(FieldOrder.class) == null) {
            return false;
        }
        Class<?> type = field.getType();
        if (type == short.class || type == short[].class) {
            return true;
        }
        return List.class.equals(type) && Short.class.equals(GenericTypeResolver.resolveClassArgument(field, 0));
    }
}
