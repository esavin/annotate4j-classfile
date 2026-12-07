package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.ExceptionTable;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.LocalVariableTable;
import annotate4j.classfile.structure.LocalVariableTypeTable;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.annotation.Annotation;
import annotate4j.classfile.structure.annotation.AnnotationValue;
import annotate4j.classfile.structure.annotation.ArrayValue;
import annotate4j.classfile.structure.annotation.ClassInfoIndex;
import annotate4j.classfile.structure.annotation.ConstValueIndex;
import annotate4j.classfile.structure.annotation.ElementValue;
import annotate4j.classfile.structure.annotation.ElementValuePair;
import annotate4j.classfile.structure.annotation.EnumConstValue;
import annotate4j.classfile.structure.annotation.ParameterAnnotation;
import annotate4j.classfile.structure.annotation.TypeAnnotation;
import annotate4j.classfile.structure.attribute.AnnotationDefaultAttribute;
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
import annotate4j.classfile.structure.attribute.MethodParametersAttribute;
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
import annotate4j.classfile.structure.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleParameterAnnotationsAttribute;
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
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.operation.AnewarrayOperation;
import annotate4j.classfile.structure.operation.CheckcastOperation;
import annotate4j.classfile.structure.operation.GetfieldOperation;
import annotate4j.classfile.structure.operation.GetstaticOperation;
import annotate4j.classfile.structure.operation.InstanceofOperation;
import annotate4j.classfile.structure.operation.InvokeDynamicOperation;
import annotate4j.classfile.structure.operation.InvokeinterfaceOperation;
import annotate4j.classfile.structure.operation.InvokespecialOperation;
import annotate4j.classfile.structure.operation.InvokestaticOperation;
import annotate4j.classfile.structure.operation.InvokevirtualOperation;
import annotate4j.classfile.structure.operation.Ldc2WOperation;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.LdcWOperation;
import annotate4j.classfile.structure.operation.MultianewarrayOperation;
import annotate4j.classfile.structure.operation.NewOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.PutfieldOperation;
import annotate4j.classfile.structure.operation.PutstaticOperation;
import annotate4j.classfile.structure.stackmapframe.AppendFrame;
import annotate4j.classfile.structure.stackmapframe.FullFrame;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItem;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItemExtended;
import annotate4j.classfile.structure.stackmapframe.StackMapFrame;
import annotate4j.classfile.structure.stackmapframe.vti.ItemObject;
import annotate4j.classfile.structure.stackmapframe.vti.VerificationTypeInfo;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The index fields of a class file as an independent walk finds them (plan task 3.1,
 * item (g)): structure by structure, with the typed accessors of the model and a chain of
 * {@code instanceof} over every class — nothing of the linker, no reflection over the
 * fields, no table of kinds. The walk lists, for every structure and every instruction
 * that holds an index into the constant pool, the kind of the index and its unsigned
 * value. The test pairs the sites of the linker with this list one by one: a structure
 * the linker's generic walk skipped, a list it did not descend into, a kind its table
 * gets wrong, or a site the linker invents all show up as an entry left over or missing.
 * <p>
 * A field the site table calls {@code NOT_POOL} — a counter, a length, a flag, an
 * offset, a slot — holds no index and is not listed.
 *
 * @author Eugene Savin
 */
final class SiteOracle {

    private SiteOracle() {
    }

    /**
     * Every index into the constant pool of the class file, by the structure or the
     * instruction that holds it.
     *
     * @param file the model of a class file
     * @return for every owner, the indexes it holds as {@code <kind>:<unsigned value>}, in the order of the file
     */
    static IdentityHashMap<Object, List<String>> of(ClassFile file) {
        IdentityHashMap<Object, List<String>> sites = new IdentityHashMap<Object, List<String>>();
        classFile(file, sites);
        return sites;
    }

    private static void classFile(ClassFile file, Map<Object, List<String>> sites) {
        add(sites, file, SiteKind.CLASS_INDEX, file.getThisClassIndex());
        add(sites, file, SiteKind.CLASS_INDEX, file.getSuperClassIndex());
        addAll(sites, file, SiteKind.CLASS_INDEX, file.getInterfaceIndexList());
        for (ConstantPoolItem item : orEmpty(file.getConstantPoolList())) {
            if (item != null) {
                poolItem(item, sites);
            }
        }
        for (Field field : orEmpty(file.getFieldList())) {
            add(sites, field, SiteKind.MEMBER_NAME, field.getNameIndex());
            add(sites, field, SiteKind.DESCRIPTOR, field.getDescriptorIndex());
            attributes(field.getAttributeList(), sites);
        }
        for (Method method : orEmpty(file.getMethodList())) {
            add(sites, method, SiteKind.MEMBER_NAME, method.getNameIndex());
            add(sites, method, SiteKind.DESCRIPTOR, method.getDescriptorIndex());
            attributes(method.getAttributeList(), sites);
        }
        attributes(file.getAttributeList(), sites);
    }

    private static void poolItem(ConstantPoolItem item, Map<Object, List<String>> sites) {
        if (item instanceof ClassInfo classInfo) {
            add(sites, classInfo, SiteKind.CLASS_NAME, classInfo.getNameIndex());
        } else if (item instanceof StringInfo string) {
            add(sites, string, SiteKind.STRING, string.getStringIndex());
        } else if (item instanceof NameAndTypeInfo nameAndType) {
            add(sites, nameAndType, SiteKind.MEMBER_NAME, nameAndType.getNameIndex());
            add(sites, nameAndType, SiteKind.DESCRIPTOR, nameAndType.getDescriptorIndex());
        } else if (item instanceof MethodTypeInfo methodType) {
            add(sites, methodType, SiteKind.DESCRIPTOR, methodType.getDescriptorIndex());
        } else if (item instanceof ModuleInfo module) {
            add(sites, module, SiteKind.TEXT, module.getNameIndex());
        } else if (item instanceof PackageInfo pack) {
            add(sites, pack, SiteKind.TEXT, pack.getNameIndex());
        } else if (item instanceof CommonRefInfo reference) {
            add(sites, reference, SiteKind.CLASS_INDEX, reference.getClassIndex());
            add(sites, reference, SiteKind.NAT_INDEX, reference.getNameAndTypeIndex());
        } else if (item instanceof CommonDynamicInfo dynamic) {
            add(sites, dynamic, SiteKind.NAT_INDEX, dynamic.getNameAndTypeIndex());
        } else if (item instanceof MethodHandleInfo handle) {
            add(sites, handle, SiteKind.MEMBER_REF_INDEX, handle.getReferenceIndex());
        }
        // Utf8Info, the numeric constants: no index
    }

    private static void attributes(List<Attribute> attributes, Map<Object, List<String>> sites) {
        for (Attribute attribute : orEmpty(attributes)) {
            if (attribute == null) {
                continue;
            }
            add(sites, attribute, SiteKind.TEXT, attribute.getAttributeNameIndex());
            attribute(attribute, sites);
        }
    }

    private static void attribute(Attribute attribute, Map<Object, List<String>> sites) {
        if (attribute instanceof ConstantValueAttribute constant) {
            add(sites, constant, SiteKind.CONSTANT_INDEX, constant.getConstantValueIndex());
        } else if (attribute instanceof CodeAttribute code) {
            for (ExceptionTable row : orEmpty(code.getExceptionTableList())) {
                add(sites, row, SiteKind.CLASS_INDEX, row.getCatchType());
            }
            attributes(code.getAttributeList(), sites);
            instructions(code, sites);
        } else if (attribute instanceof StackMapTable table) {
            for (StackMapFrame frame : orEmpty(table.getStackMapFrameList())) {
                frame(frame, sites);
            }
        } else if (attribute instanceof ExceptionsAttribute exceptions) {
            short[] indexes = exceptions.getExceptionIndexTable();
            for (int i = 0; indexes != null && i < indexes.length; i++) {
                add(sites, exceptions, SiteKind.CLASS_INDEX, indexes[i]);
            }
        } else if (attribute instanceof InnerClassesAttribute innerClasses) {
            for (InnerClass row : orEmpty(innerClasses.getInnerClassList())) {
                add(sites, row, SiteKind.CLASS_INDEX, row.getInnerClassInfoIndex());
                add(sites, row, SiteKind.CLASS_INDEX, row.getOuterClassInfoIndex());
                add(sites, row, SiteKind.INNER_NAME, row.getInnerNameIndex());
            }
        } else if (attribute instanceof EnclosingMethodAttribute enclosing) {
            add(sites, enclosing, SiteKind.CLASS_INDEX, enclosing.getClassIndex());
            add(sites, enclosing, SiteKind.NAT_INDEX, enclosing.getMethodIndex());
        } else if (attribute instanceof SignatureAttribute signature) {
            add(sites, signature, SiteKind.SIGNATURE, signature.getSignatureIndex());
        } else if (attribute instanceof SourceFileAttribute sourceFile) {
            add(sites, sourceFile, SiteKind.TEXT, sourceFile.getSourceFileIndex());
        } else if (attribute instanceof LocalVariableTableAttribute table) {
            for (LocalVariableTable row : orEmpty(table.getLocalVariableTableList())) {
                add(sites, row, SiteKind.TEXT, row.getNameIndex());
                add(sites, row, SiteKind.DESCRIPTOR, row.getDescriptorIndex());
            }
        } else if (attribute instanceof LocalVariableTypeTableAttribute table) {
            for (LocalVariableTypeTable row : orEmpty(table.getLocalVariableTypeTableList())) {
                add(sites, row, SiteKind.TEXT, row.getNameIndex());
                add(sites, row, SiteKind.SIGNATURE, row.getSignatureIndex());
            }
        } else if (attribute instanceof BootstrapMethodsAttribute bootstraps) {
            for (BootstrapMethod bootstrap : orEmpty(bootstraps.getBootstrapMethods())) {
                add(sites, bootstrap, SiteKind.METHOD_HANDLE_INDEX, bootstrap.getBootstrapMethodRef());
                addAll(sites, bootstrap, SiteKind.CONSTANT_INDEX, bootstrap.getBootstrapArguments());
            }
        } else if (attribute instanceof MethodParametersAttribute parameters) {
            for (Parameter parameter : orEmpty(parameters.getParameters())) {
                add(sites, parameter, SiteKind.TEXT, parameter.getNameIndex());
            }
        } else if (attribute instanceof ModuleAttribute module) {
            add(sites, module, SiteKind.MODULE_INDEX, module.getModuleNameIndex());
            add(sites, module, SiteKind.TEXT, module.getModuleVersionIndex());
            addAll(sites, module, SiteKind.CLASS_INDEX, module.getUsesIndex());
            for (Requires requires : orEmpty(module.getRequires())) {
                add(sites, requires, SiteKind.MODULE_INDEX, requires.getRequiresIndex());
                add(sites, requires, SiteKind.TEXT, requires.getRequiresVersionIndex());
            }
            for (Exports exports : orEmpty(module.getExports())) {
                add(sites, exports, SiteKind.PACKAGE_INDEX, exports.getExportsIndex());
                addAll(sites, exports, SiteKind.MODULE_INDEX, exports.getExportsToIndex());
            }
            for (Opens opens : orEmpty(module.getOpens())) {
                add(sites, opens, SiteKind.PACKAGE_INDEX, opens.getOpensIndex());
                addAll(sites, opens, SiteKind.MODULE_INDEX, opens.getOpensToIndex());
            }
            for (Provides provides : orEmpty(module.getProvides())) {
                add(sites, provides, SiteKind.CLASS_INDEX, provides.getProvidesIndex());
                addAll(sites, provides, SiteKind.CLASS_INDEX, provides.getProvidesWithIndex());
            }
        } else if (attribute instanceof ModuleMainClassAttribute mainClass) {
            add(sites, mainClass, SiteKind.CLASS_INDEX, mainClass.getMainClassIndex());
        } else if (attribute instanceof ModulePackagesAttribute packages) {
            addAll(sites, packages, SiteKind.PACKAGE_INDEX, packages.getPackageIndex());
        } else if (attribute instanceof NestHostAttribute host) {
            add(sites, host, SiteKind.CLASS_INDEX, host.getHostClassIndex());
        } else if (attribute instanceof NestMembersAttribute members) {
            addAll(sites, members, SiteKind.CLASS_INDEX, members.getClasses());
        } else if (attribute instanceof PermittedSubclassesAttribute permitted) {
            addAll(sites, permitted, SiteKind.CLASS_INDEX, permitted.getClasses());
        } else if (attribute instanceof RecordAttribute record) {
            for (RecordComponentInfo component : orEmpty(record.getComponents())) {
                add(sites, component, SiteKind.MEMBER_NAME, component.getNameIndex());
                add(sites, component, SiteKind.DESCRIPTOR, component.getDescriptorIndex());
                attributes(component.getAttributes(), sites);
            }
        } else if (attribute instanceof RuntimeVisibleAnnotationsAttribute visible) {
            for (Annotation annotation : orEmpty(visible.getAnnotationList())) {
                annotation(annotation, sites);
            }
        } else if (attribute instanceof RuntimeInvisibleAnnotationsAttribute invisible) {
            for (Annotation annotation : orEmpty(invisible.getAnnotationList())) {
                annotation(annotation, sites);
            }
        } else if (attribute instanceof RuntimeVisibleTypeAnnotationsAttribute visible) {
            for (TypeAnnotation annotation : orEmpty(visible.getAnnotations())) {
                typeAnnotation(annotation, sites);
            }
        } else if (attribute instanceof RuntimeInvisibleTypeAnnotationsAttribute invisible) {
            for (TypeAnnotation annotation : orEmpty(invisible.getAnnotations())) {
                typeAnnotation(annotation, sites);
            }
        } else if (attribute instanceof RuntimeVisibleParameterAnnotationsAttribute visible) {
            parameterAnnotations(visible.getParameterAnnotationList(), sites);
        } else if (attribute instanceof RuntimeInvisibleParameterAnnotationsAttribute invisible) {
            parameterAnnotations(invisible.getParameterAnnotationList(), sites);
        } else if (attribute instanceof AnnotationDefaultAttribute defaults) {
            elementValue(defaults.getDefaultValue(), sites);
        } else if (attribute instanceof LineNumberTableAttribute
                || attribute instanceof annotate4j.classfile.structure.attribute.UnknownAttribute
                || attribute instanceof annotate4j.classfile.structure.attribute.SourceDebugExtensionAttribute
                || attribute instanceof annotate4j.classfile.structure.attribute.SyntheticAttribute
                || attribute instanceof annotate4j.classfile.structure.attribute.DeprecatedAttribute) {
            // no index into the constant pool beyond the name of the attribute
        } else {
            throw new AssertionError("the oracle does not know the attribute " + attribute.getClass().getName());
        }
    }

    private static void parameterAnnotations(List<ParameterAnnotation> parameters, Map<Object, List<String>> sites) {
        for (ParameterAnnotation parameter : orEmpty(parameters)) {
            for (Annotation annotation : orEmpty(parameter.getAnnotationList())) {
                annotation(annotation, sites);
            }
        }
    }

    private static void annotation(Annotation annotation, Map<Object, List<String>> sites) {
        add(sites, annotation, SiteKind.DESCRIPTOR, annotation.getTypeIndex());
        for (ElementValuePair pair : orEmpty(annotation.getElementValuePairList())) {
            add(sites, pair, SiteKind.ANNOTATION_ELEMENT, pair.getElementNameIndex());
            elementValue(pair.getElementValue(), sites);
        }
    }

    /** A type annotation: its type, its elements — and a target_info and a type_path that hold no index into the pool. */
    private static void typeAnnotation(TypeAnnotation annotation, Map<Object, List<String>> sites) {
        add(sites, annotation, SiteKind.DESCRIPTOR, annotation.getTypeIndex());
        for (ElementValuePair pair : orEmpty(annotation.getElementValuePairList())) {
            add(sites, pair, SiteKind.ANNOTATION_ELEMENT, pair.getElementNameIndex());
            elementValue(pair.getElementValue(), sites);
        }
    }

    private static void elementValue(ElementValue value, Map<Object, List<String>> sites) {
        if (value instanceof ConstValueIndex constant) {
            add(sites, constant, constant.getTag() == 's' ? SiteKind.ANNOTATION_STRING : SiteKind.CONSTANT_INDEX,
                    constant.getConstValueIndex());
        } else if (value instanceof EnumConstValue enumeration) {
            add(sites, enumeration, SiteKind.DESCRIPTOR, enumeration.getTypeNameIndex());
            add(sites, enumeration, SiteKind.ENUM_CONSTANT, enumeration.getConstNameIndex());
        } else if (value instanceof ClassInfoIndex classLiteral) {
            add(sites, classLiteral, SiteKind.DESCRIPTOR, classLiteral.getClassInfoIndex());
        } else if (value instanceof AnnotationValue nested) {
            annotation(nested.getAnnotationValue(), sites);
        } else if (value instanceof ArrayValue array) {
            for (ElementValue element : orEmpty(array.getValues())) {
                elementValue(element, sites);
            }
        } else {
            throw new AssertionError("the oracle does not know the element value " + value.getClass().getName());
        }
    }

    private static void frame(StackMapFrame frame, Map<Object, List<String>> sites) {
        if (frame instanceof AppendFrame append) {
            for (VerificationTypeInfo item : orEmpty(append.getLocals())) {
                item(item, sites);
            }
        } else if (frame instanceof FullFrame full) {
            for (VerificationTypeInfo item : orEmpty(full.getLocals())) {
                item(item, sites);
            }
            for (VerificationTypeInfo item : orEmpty(full.getStack())) {
                item(item, sites);
            }
        } else if (frame instanceof SameLocals1StackItem frame1) {
            item(frame1.getStackItem(), sites);
        } else if (frame instanceof SameLocals1StackItemExtended frame1) {
            item(frame1.getStackItem(), sites);
        }
        // SameFrame, SameFrameExtended, ChopFrame: offsets only
    }

    private static void item(VerificationTypeInfo item, Map<Object, List<String>> sites) {
        if (item instanceof ItemObject object) {
            add(sites, object, SiteKind.CLASS_INDEX, object.getConstantPoolIndex());
        }
        // the offset of an uninitialized instance is not an index into the pool
    }

    private static void instructions(CodeAttribute code, Map<Object, List<String>> sites) {
        if (code.getOperationList() == null) {
            return;     // an undecodable code[]: the linker must not invent operands for it either
        }
        for (Operation operation : orEmpty(code.getOperationList().getOperations())) {
            if (operation instanceof LdcOperation ldc) {
                addByte(sites, ldc, SiteKind.CONSTANT_INDEX, ldc.getIndex());
            } else if (operation instanceof LdcWOperation ldc) {
                add(sites, ldc, SiteKind.CONSTANT_INDEX, ldc.getIndex());
            } else if (operation instanceof Ldc2WOperation ldc) {
                add(sites, ldc, SiteKind.CONSTANT_INDEX, ldc.getIndex());
            } else if (operation instanceof GetstaticOperation get) {
                add(sites, get, SiteKind.MEMBER_REF_INDEX, get.getIndex());
            } else if (operation instanceof PutstaticOperation put) {
                add(sites, put, SiteKind.MEMBER_REF_INDEX, put.getIndex());
            } else if (operation instanceof GetfieldOperation get) {
                add(sites, get, SiteKind.MEMBER_REF_INDEX, get.getIndex());
            } else if (operation instanceof PutfieldOperation put) {
                add(sites, put, SiteKind.MEMBER_REF_INDEX, put.getIndex());
            } else if (operation instanceof InvokevirtualOperation invoke) {
                add(sites, invoke, SiteKind.MEMBER_REF_INDEX, invoke.getIndex());
            } else if (operation instanceof InvokespecialOperation invoke) {
                add(sites, invoke, SiteKind.MEMBER_REF_INDEX, invoke.getIndex());
            } else if (operation instanceof InvokestaticOperation invoke) {
                add(sites, invoke, SiteKind.MEMBER_REF_INDEX, invoke.getIndex());
            } else if (operation instanceof InvokeinterfaceOperation invoke) {
                add(sites, invoke, SiteKind.MEMBER_REF_INDEX, invoke.getIndex());
            } else if (operation instanceof InvokeDynamicOperation invoke) {
                add(sites, invoke, SiteKind.CONSTANT_INDEX, invoke.getIndex());
            } else if (operation instanceof NewOperation create) {
                add(sites, create, SiteKind.CLASS_INDEX, create.getIndex());
            } else if (operation instanceof AnewarrayOperation array) {
                add(sites, array, SiteKind.CLASS_INDEX, array.getIndex());
            } else if (operation instanceof CheckcastOperation cast) {
                add(sites, cast, SiteKind.CLASS_INDEX, cast.getIndex());
            } else if (operation instanceof InstanceofOperation instance) {
                add(sites, instance, SiteKind.CLASS_INDEX, instance.getIndex());
            } else if (operation instanceof MultianewarrayOperation array) {
                add(sites, array, SiteKind.CLASS_INDEX, array.getIndex());
            }
        }
    }

    // ---- the values ----

    private static void add(Map<Object, List<String>> sites, Object owner, SiteKind kind, short index) {
        sites.computeIfAbsent(owner, key -> new ArrayList<String>()).add(kind + ":" + (index & 0xFFFF));
    }

    private static void addByte(Map<Object, List<String>> sites, Object owner, SiteKind kind, byte index) {
        sites.computeIfAbsent(owner, key -> new ArrayList<String>()).add(kind + ":" + (index & 0xFF));
    }

    private static void addAll(Map<Object, List<String>> sites, Object owner, SiteKind kind, List<Short> indexes) {
        for (Short index : orEmpty(indexes)) {
            if (index != null) {
                add(sites, owner, kind, index);
            }
        }
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.<T>of() : list;
    }
}
