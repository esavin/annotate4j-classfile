package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.LocalVariableTable;
import annotate4j.classfile.structure.LocalVariableTypeTable;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.annotation.Annotation;
import annotate4j.classfile.structure.annotation.AnnotationValue;
import annotate4j.classfile.structure.annotation.ArrayValue;
import annotate4j.classfile.structure.annotation.ClassInfoIndex;
import annotate4j.classfile.structure.annotation.ElementValue;
import annotate4j.classfile.structure.annotation.ElementValuePair;
import annotate4j.classfile.structure.annotation.EnumConstValue;
import annotate4j.classfile.structure.annotation.ParameterAnnotation;
import annotate4j.classfile.structure.annotation.TypeAnnotation;
import annotate4j.classfile.structure.attribute.AnnotationDefaultAttribute;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTypeTableAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.SignatureAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;

import java.util.List;

/**
 * Every text of a loaded class file that names classes by a grammar: the descriptors (the
 * JVM specification, SE 25, section 4.3) and the signatures (section 4.7.9.1). The walk is a
 * direct one over the model — it does not go through the utilities it helps to check — and
 * visits each site once: the field where a descriptor stands says which kind of site it is,
 * so that a test can count the kinds and know that every one of them was reached.
 * <p>
 * The descriptor sites are the ones the plan gives the role {@code DESCRIPTOR} (its section
 * 4.3.1): {@code descriptor_index} of a field, a method, a record component, a
 * {@code CONSTANT_NameAndType_info} and a {@code CONSTANT_MethodType_info};
 * {@code descriptor_index} of a local variable table row, {@code type_index} of an annotation
 * and of a type annotation; {@code type_name_index} of an enum constant value; and
 * {@code class_info_index} of a class literal. The signature sites are every {@code Signature}
 * attribute, wherever it stands, and {@code signature_index} of a local variable type table
 * row.
 *
 * @author Eugene Savin
 */
final class ClassFileTexts {

    /** Where a descriptor stands. */
    enum DescriptorSite {
        FIELD("field"),
        METHOD("method"),
        RECORD_COMPONENT("record component"),
        NAME_AND_TYPE("CONSTANT_NameAndType_info"),
        METHOD_TYPE("CONSTANT_MethodType_info"),
        LOCAL_VARIABLE("LocalVariableTable"),
        ANNOTATION_TYPE("annotation"),
        TYPE_ANNOTATION("type annotation"),
        ENUM_TYPE("enum constant value"),
        CLASS_LITERAL("class literal");

        private final String name;

        DescriptorSite(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** Where a signature stands. */
    enum SignatureSite {
        ATTRIBUTE("Signature attribute"),
        LOCAL_VARIABLE_TYPE("LocalVariableTypeTable");

        private final String name;

        SignatureSite(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** What the walk finds: one call per site, with the text as its {@code CONSTANT_Utf8_info} spells it. */
    interface Visitor {
        void descriptor(DescriptorSite site, String text);

        void signature(SignatureSite site, String text);
    }

    private ClassFileTexts() {
    }

    /** Walks the whole model of a class file once. */
    static void walk(ClassFile classFile, Visitor visitor) {
        List<ConstantPoolItem> pool = classFile.getConstantPoolList();
        for (ConstantPoolItem item : pool) {
            if (item instanceof NameAndTypeInfo nameAndType) {
                visitor.descriptor(DescriptorSite.NAME_AND_TYPE, utf8(pool, nameAndType.getDescriptorIndex()));
            }
            if (item instanceof MethodTypeInfo methodType) {
                visitor.descriptor(DescriptorSite.METHOD_TYPE, utf8(pool, methodType.getDescriptorIndex()));
            }
        }
        for (Field field : classFile.getFieldList()) {
            visitor.descriptor(DescriptorSite.FIELD, utf8(pool, field.getDescriptorIndex()));
            walkAttributes(field.getAttributeList(), pool, visitor);
        }
        for (Method method : classFile.getMethodList()) {
            visitor.descriptor(DescriptorSite.METHOD, utf8(pool, method.getDescriptorIndex()));
            walkAttributes(method.getAttributeList(), pool, visitor);
        }
        walkAttributes(classFile.getAttributeList(), pool, visitor);
    }

    private static void walkAttributes(List<Attribute> attributes, List<ConstantPoolItem> pool, Visitor visitor) {
        if (attributes == null) {
            return;
        }
        for (Attribute attribute : attributes) {
            if (attribute == null) {
                continue;
            }
            if (attribute instanceof SignatureAttribute signature) {
                visitor.signature(SignatureSite.ATTRIBUTE, utf8(pool, signature.getSignatureIndex()));
            }
            if (attribute instanceof RecordAttribute record) {
                for (RecordComponentInfo component : record.getComponents()) {
                    visitor.descriptor(DescriptorSite.RECORD_COMPONENT, utf8(pool, component.getDescriptorIndex()));
                    walkAttributes(component.getAttributes(), pool, visitor);
                }
            }
            if (attribute instanceof CodeAttribute code) {
                // the tables of the local variables are attributes of Code: their rows name the slots
                for (Attribute nested : code.getAttributeList()) {
                    if (nested instanceof LocalVariableTableAttribute table) {
                        for (LocalVariableTable row : table.getLocalVariableTableList()) {
                            visitor.descriptor(DescriptorSite.LOCAL_VARIABLE, utf8(pool, row.getDescriptorIndex()));
                        }
                    }
                    if (nested instanceof LocalVariableTypeTableAttribute table) {
                        for (LocalVariableTypeTable row : table.getLocalVariableTypeTableList()) {
                            visitor.signature(SignatureSite.LOCAL_VARIABLE_TYPE, utf8(pool, row.getSignatureIndex()));
                        }
                    }
                }
                // and Code holds attributes of its own: the type annotations of the code
                walkAttributes(code.getAttributeList(), pool, visitor);
            }
            if (attribute instanceof RuntimeVisibleAnnotationsAttribute annotations) {
                walkAnnotations(annotations.getAnnotationList(), pool, visitor);
            }
            if (attribute instanceof RuntimeInvisibleAnnotationsAttribute annotations) {
                walkAnnotations(annotations.getAnnotationList(), pool, visitor);
            }
            if (attribute instanceof RuntimeVisibleParameterAnnotationsAttribute parameters) {
                for (ParameterAnnotation parameter : parameters.getParameterAnnotationList()) {
                    walkAnnotations(parameter.getAnnotationList(), pool, visitor);
                }
            }
            if (attribute instanceof RuntimeInvisibleParameterAnnotationsAttribute parameters) {
                for (ParameterAnnotation parameter : parameters.getParameterAnnotationList()) {
                    walkAnnotations(parameter.getAnnotationList(), pool, visitor);
                }
            }
            if (attribute instanceof RuntimeVisibleTypeAnnotationsAttribute annotations) {
                walkTypeAnnotations(annotations.getAnnotations(), pool, visitor);
            }
            if (attribute instanceof RuntimeInvisibleTypeAnnotationsAttribute annotations) {
                walkTypeAnnotations(annotations.getAnnotations(), pool, visitor);
            }
            if (attribute instanceof AnnotationDefaultAttribute annotationDefault) {
                walkElementValue(annotationDefault.getDefaultValue(), pool, visitor);
            }
        }
    }

    private static void walkAnnotations(List<Annotation> annotations, List<ConstantPoolItem> pool, Visitor visitor) {
        for (Annotation annotation : annotations) {
            visitor.descriptor(DescriptorSite.ANNOTATION_TYPE, utf8(pool, annotation.getTypeIndex()));
            for (ElementValuePair pair : annotation.getElementValuePairList()) {
                walkElementValue(pair.getElementValue(), pool, visitor);
            }
        }
    }

    private static void walkTypeAnnotations(List<TypeAnnotation> annotations, List<ConstantPoolItem> pool, Visitor visitor) {
        for (TypeAnnotation annotation : annotations) {
            visitor.descriptor(DescriptorSite.TYPE_ANNOTATION, utf8(pool, annotation.getTypeIndex()));
            for (ElementValuePair pair : annotation.getElementValuePairList()) {
                walkElementValue(pair.getElementValue(), pool, visitor);
            }
        }
    }

    private static void walkElementValue(ElementValue value, List<ConstantPoolItem> pool, Visitor visitor) {
        if (value instanceof ClassInfoIndex literal) {
            visitor.descriptor(DescriptorSite.CLASS_LITERAL, utf8(pool, literal.getClassInfoIndex()));
        }
        if (value instanceof EnumConstValue constant) {
            visitor.descriptor(DescriptorSite.ENUM_TYPE, utf8(pool, constant.getTypeNameIndex()));
        }
        if (value instanceof AnnotationValue nested) {
            walkAnnotations(List.of(nested.getAnnotationValue()), pool, visitor);
        }
        if (value instanceof ArrayValue array) {
            for (ElementValue element : array.getValues()) {
                walkElementValue(element, pool, visitor);
            }
        }
    }

    /** The {@code CONSTANT_Utf8_info} at a {@code u2} index kept in a {@code short}. */
    private static String utf8(List<ConstantPoolItem> pool, short index) {
        return ((Utf8Info) pool.get((index & 0xFFFF) - 1)).getBytesStr();
    }
}
