package annotate4j.classfile.validation.rule;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.ExceptionTable;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.EnclosingMethodAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.NestMembersAttribute;
import annotate4j.classfile.structure.attribute.PermittedSubclassesAttribute;
import annotate4j.classfile.structure.attribute.Parameter;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.module.Exports;
import annotate4j.classfile.structure.attribute.module.Opens;
import annotate4j.classfile.structure.attribute.module.Provides;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.structure.constantpool.CommonDynamicInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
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
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.PutfieldOperation;
import annotate4j.classfile.structure.operation.PutstaticOperation;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.ValidationRule;
import annotate4j.classfile.validation.Violation;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rule S-06 (error, structural): every index into the constant pool must be a valid
 * index — greater than zero, less than {@code constant_pool_count} (the JVM
 * specification, section 4.1), and not the second position of a
 * {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info}, which holds no entry
 * (section 4.4.5). The rule covers the index fields of every structure of the model —
 * the class file, the fields and methods, the constant pool entries, the attributes
 * with what they hold (the entries of the exception table, the annotations and their
 * values, the stack map frames, the tables of the local variables), the directives of
 * the {@code Module} attribute — and the pool operands of the instructions
 * ({@code ldc}, {@code getstatic} through {@code putfield}, the {@code invoke}
 * instructions, {@code new}, {@code anewarray}, {@code checkcast},
 * {@code instanceof}, {@code multianewarray}).
 * <p>
 * An item the specification allows to be zero is no violation when it is zero: the
 * {@code super_class} of {@code java.lang.Object}, {@code outer_class_info_index} and
 * {@code inner_name_index} of an {@code InnerClasses} entry, {@code method_index} of
 * {@code EnclosingMethod}, {@code module_version_index} and
 * {@code requires_version_index}, {@code catch_type} of a catch-all handler and
 * {@code name_index} of an unnamed parameter. Not pool indexes and not checked: the
 * slots of the local variables (the {@code index} of the local variable tables and of
 * the instructions), the indexes of the {@code target_info} of the type annotations,
 * and {@code bootstrap_method_attr_index}, which addresses the
 * {@code bootstrap_methods} table of the {@code BootstrapMethods} attribute. The rule
 * finds the index fields of the model by their names and by a short table of the fields
 * whose name does not say {@code Index} — {@code catch_type}, the reference and the
 * arguments of a bootstrap method, and the {@code classes} lists of {@code NestMembers}
 * and {@code PermittedSubclasses} — so a structure the project adds later is covered
 * without a change here as long as it names an index field accordingly; the rule does not
 * depend on the version of the file.
 *
 * @author Eugene Savin
 */
public class PoolIndexRule implements ValidationRule {

    /**
     * A field that holds an index into the constant pool although its name does not say so.
     * The two lists of class indexes — the {@code classes} of {@code NestMembers} and of
     * {@code PermittedSubclasses} — were missing here until the audit of the renaming
     * mechanism found that the heuristic by the name skipped them (plan task 3.1).
     */
    private static final Set<String> POOL_FIELDS_NOT_NAMED_INDEX = Set.of(
            ExceptionTable.class.getName() + ".catchType",
            BootstrapMethod.class.getName() + ".bootstrapMethodRef",
            BootstrapMethod.class.getName() + ".bootstrapArguments",
            NestMembersAttribute.class.getName() + ".classes",
            PermittedSubclassesAttribute.class.getName() + ".classes");

    /** A field whose name says index but which addresses something else than the constant pool. */
    private static final Set<String> NOT_POOL_FIELDS = Set.of(
            Method.class.getName() + ".thisClassIndex",                             // injected from the root of the model
            CommonDynamicInfo.class.getName() + ".bootstrapMethodAttrIndex",        // an index of bootstrap_methods
            "annotate4j.classfile.structure.annotation.target.ThrowsTarget.throwsTypeIndex",
            "annotate4j.classfile.structure.annotation.target.SupertypeTarget.supertypeIndex",
            "annotate4j.classfile.structure.annotation.target.CatchTarget.exceptionTableIndex",
            "annotate4j.classfile.structure.annotation.target.TypeArgumentTarget.typeArgumentIndex",
            "annotate4j.classfile.structure.annotation.target.TypeParameterTarget.typeParameterIndex",
            "annotate4j.classfile.structure.annotation.target.TypeParameterBoundTarget.typeParameterIndex",
            "annotate4j.classfile.structure.annotation.target.TypeParameterBoundTarget.boundIndex",
            "annotate4j.classfile.structure.annotation.target.FormalParameterTarget.formalParameterIndex");

    /** A pool index the specification allows to be zero: zero means "there is none". */
    private static final Set<String> ZERO_ALLOWED = Set.of(
            ClassFile.class.getName() + ".superClassIndex",
            InnerClass.class.getName() + ".outerClassInfoIndex",
            InnerClass.class.getName() + ".innerNameIndex",
            EnclosingMethodAttribute.class.getName() + ".methodIndex",
            ModuleAttribute.class.getName() + ".moduleVersionIndex",
            Requires.class.getName() + ".requiresVersionIndex",
            ExceptionTable.class.getName() + ".catchType",
            Parameter.class.getName() + ".nameIndex");

    /** The instructions whose operand addresses the constant pool. */
    private static final Set<Class<?>> POOL_OPERAND_INSTRUCTIONS = Set.of(
            LdcOperation.class, LdcWOperation.class, Ldc2WOperation.class,
            GetstaticOperation.class, PutstaticOperation.class, GetfieldOperation.class, PutfieldOperation.class,
            InvokevirtualOperation.class, InvokespecialOperation.class, InvokestaticOperation.class,
            InvokeinterfaceOperation.class, InvokeDynamicOperation.class,
            NewOperation.class, AnewarrayOperation.class, CheckcastOperation.class, InstanceofOperation.class,
            MultianewarrayOperation.class);

    /**
     * The types the walk of the validator delivers to the hooks itself: the recursion
     * of this rule does not descend into them, their own hook checks them.
     */
    private static final Set<Class<?>> DELIVERED_BY_THE_WALK = Set.of(
            ConstantPoolItem.class, Field.class, Method.class, Attribute.class, RecordComponentInfo.class,
            Requires.class, Exports.class, Opens.class, Provides.class, InnerClass.class, BootstrapMethod.class,
            Operation.class, OperationList.class);

    /** The instance fields of a class, computed once. */
    private static final Map<Class<?>, List<java.lang.reflect.Field>> FIELDS = new ConcurrentHashMap<Class<?>, List<java.lang.reflect.Field>>();

    /**
     * The list fields whose elements the walk delivers itself, computed once per field.
     */
    private static final Map<java.lang.reflect.Field, Boolean> DELIVERED_ELEMENTS = new ConcurrentHashMap<java.lang.reflect.Field, Boolean>();

    @Override
    public String id() {
        return "S-06";
    }

    @Override
    public Violation.Severity severity() {
        return Violation.Severity.ERROR;
    }

    @Override
    public void checkClassFile(ClassFile classFile, String location, ValidationContext context) {
        check(classFile, location, context);
    }

    @Override
    public void checkConstantPoolEntry(int index, ConstantPoolItem entry, String location, ValidationContext context) {
        check(entry, location, context);
    }

    @Override
    public void checkField(int index, Field field, String location, ValidationContext context) {
        check(field, location, context);
    }

    @Override
    public void checkMethod(int index, Method method, String location, ValidationContext context) {
        check(method, location, context);
    }

    @Override
    public void checkAttribute(annotate4j.classfile.validation.AttributeSite site, int index, Attribute attribute,
                               String location, ValidationContext context) {
        check(attribute, location, context);
    }

    @Override
    public void checkRecordComponent(annotate4j.classfile.structure.attribute.RecordAttribute record, int index,
                                     RecordComponentInfo component, String location, ValidationContext context) {
        check(component, location, context);
    }

    @Override
    public void checkRequires(ModuleAttribute module, int index, Requires requires, String location, ValidationContext context) {
        check(requires, location, context);
    }

    @Override
    public void checkExports(ModuleAttribute module, int index, Exports exports, String location, ValidationContext context) {
        check(exports, location, context);
    }

    @Override
    public void checkOpens(ModuleAttribute module, int index, Opens opens, String location, ValidationContext context) {
        check(opens, location, context);
    }

    @Override
    public void checkProvides(ModuleAttribute module, int index, Provides provides, String location, ValidationContext context) {
        check(provides, location, context);
    }

    @Override
    public void checkInnerClass(InnerClassesAttribute innerClasses, int index, InnerClass innerClass, String location,
                                ValidationContext context) {
        check(innerClass, location, context);
    }

    @Override
    public void checkBootstrapMethod(BootstrapMethodsAttribute bootstrapMethods, int index, BootstrapMethod bootstrapMethod,
                                     String location, ValidationContext context) {
        check(bootstrapMethod, location, context);
    }

    @Override
    public void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
        if (POOL_OPERAND_INSTRUCTIONS.contains(operation.getClass())) {
            check(operation, location, context);
        }
    }

    /**
     * Checks the pool indexes of an item and of what it holds, without descending into
     * an item the walk delivers to a hook of its own.
     */
    private void check(Object item, String location, ValidationContext context) {
        if (item == null) {
            return;
        }
        for (Class<?> type = item.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : fieldsOf(type)) {
                Object value;
                try {
                    value = field.get(item);
                } catch (IllegalAccessException e) {
                    continue;   // a field the rule can not read is not checked
                }
                String name = type.getName() + "." + field.getName();
                if (isPoolIndex(type, field, name)) {
                    checkValue(specName(field.getName()), value, ZERO_ALLOWED.contains(name), location, context);
                } else if (value instanceof List<?> list && !isPoolIndexList(field) && !deliversElements(field)) {
                    for (Object element : list) {
                        if (isWalked(element)) {
                            check(element, location, context);
                        }
                    }
                } else if (isWalked(value)) {
                    check(value, location, context);
                }
            }
        }
    }

    /**
     * Whether the walk delivers the elements of a list field itself, by the declared
     * type of the elements: {@code List<ConstantPoolItem>} is the constant pool of
     * the file, which every structure that reads an index refers to, and the lists of
     * the fields, the methods and the attributes are delivered the same way. The
     * recursion does not look through such a list: no element of it is walked, and
     * looking would read the whole pool once per structure that refers to it — the
     * square of the size of the pool, found by the sweep of the class renaming on a
     * file whose pool is full (plan task 5.7). A list declared without the type of
     * its elements is looked through as before.
     */
    private static boolean deliversElements(java.lang.reflect.Field field) {
        return DELIVERED_ELEMENTS.computeIfAbsent(field, PoolIndexRule::hasDeliveredElementType);
    }

    private static boolean hasDeliveredElementType(java.lang.reflect.Field field) {
        if (!(field.getGenericType() instanceof java.lang.reflect.ParameterizedType type) || type.getActualTypeArguments().length != 1
                || !(type.getActualTypeArguments()[0] instanceof Class<?> element)) {
            return false;
        }
        for (Class<?> delivered : DELIVERED_BY_THE_WALK) {
            if (delivered.isAssignableFrom(element)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the recursion descends into a value: a structure of the model the walk does not deliver itself. */
    private static boolean isWalked(Object value) {
        if (value == null || !value.getClass().getPackageName().startsWith("annotate4j.classfile.structure")) {
            return false;
        }
        for (Class<?> delivered : DELIVERED_BY_THE_WALK) {
            if (delivered.isInstance(value)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a field holds an index into the constant pool. */
    private static boolean isPoolIndex(Class<?> declaring, java.lang.reflect.Field field, String name) {
        if (NOT_POOL_FIELDS.contains(name)) {
            return false;
        }
        if (declaring == Operation.class || Operation.class.isAssignableFrom(declaring)) {
            return POOL_OPERAND_INSTRUCTIONS.contains(field.getDeclaringClass()) && field.getName().equals("index");
        }
        return POOL_FIELDS_NOT_NAMED_INDEX.contains(name) || field.getName().contains("Index");
    }

    /** Whether a field is a list of pool indexes, like {@code interfaces} of the class file. */
    private static boolean isPoolIndexList(java.lang.reflect.Field field) {
        return field.getName().contains("Index") || POOL_FIELDS_NOT_NAMED_INDEX.contains(
                field.getDeclaringClass().getName() + "." + field.getName());
    }

    /** Checks one value of a pool index field: a number, an array of shorts or a list of numbers. */
    private void checkValue(String item, Object value, boolean zeroAllowed, String location, ValidationContext context) {
        if (value instanceof Number number) {
            checkIndex(item, number.intValue() & (number instanceof Byte ? 0xFF : 0xFFFF), zeroAllowed, location, context);
        } else if (value instanceof short[] indexes) {
            for (short index : indexes) {
                checkIndex(item, index & 0xFFFF, zeroAllowed, location, context);
            }
        } else if (value instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Number number) {
                    checkIndex(item, number.intValue() & 0xFFFF, zeroAllowed, location, context);
                }
            }
        }
    }

    /** Checks one index: greater than zero unless zero is allowed, less than constant_pool_count, no placeholder. */
    private void checkIndex(String item, int index, boolean zeroAllowed, String location, ValidationContext context) {
        if (index == 0) {
            if (!zeroAllowed) {
                context.report(this, item + " is 0: a constant_pool index is greater than zero (the JVM"
                        + " specification, section 4.1)", location);
            }
            return;
        }
        if (index > context.constantPoolSize()) {
            context.report(this, item + " is " + index + ", but constant_pool_count is " + (context.constantPoolSize() + 1)
                    + ": a constant_pool index is less than constant_pool_count (the JVM specification, section 4.1)",
                    location);
            return;
        }
        if (context.poolEntry(index) == null) {
            context.report(this, item + " is " + index + ", the second position of a CONSTANT_Long_info or"
                    + " CONSTANT_Double_info, which is not a constant pool entry (the JVM specification, section 4.4.5)",
                    location);
        }
    }

    /** The instance fields of a class, accessible, computed once per class. */
    private static List<java.lang.reflect.Field> fieldsOf(Class<?> type) {
        return FIELDS.computeIfAbsent(type, t -> {
            List<java.lang.reflect.Field> fields = new java.util.ArrayList<java.lang.reflect.Field>();
            for (java.lang.reflect.Field field : t.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                    field.setAccessible(true);
                    fields.add(field);
                }
            }
            return fields;
        });
    }

    /** The name of a field as the specification writes it: {@code name_index} for {@code nameIndex}. */
    private static String specName(String fieldName) {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < fieldName.length(); i++) {
            char c = fieldName.charAt(i);
            if (Character.isUpperCase(c)) {
                name.append('_').append(Character.toLowerCase(c));
            } else {
                name.append(c);
            }
        }
        if (name.toString().endsWith("_list")) {
            name.setLength(name.length() - "_list".length());
        }
        return name.toString();
    }
}
