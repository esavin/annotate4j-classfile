package annotate4j.classfile.link;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.annotation.Annotation;
import annotate4j.classfile.structure.annotation.AnnotationValue;
import annotate4j.classfile.structure.annotation.ArrayValue;
import annotate4j.classfile.structure.annotation.ConstValueIndex;
import annotate4j.classfile.structure.annotation.ElementValuePair;
import annotate4j.classfile.structure.annotation.ParameterAnnotation;
import annotate4j.classfile.structure.annotation.TypeAnnotation;
import annotate4j.classfile.structure.annotation.TypePath;
import annotate4j.classfile.structure.annotation.target.LocalvarTarget;
import annotate4j.classfile.structure.attribute.AnnotationDefaultAttribute;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.LineNumberTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTableAttribute;
import annotate4j.classfile.structure.attribute.LocalVariableTypeTableAttribute;
import annotate4j.classfile.structure.attribute.MethodParametersAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.StackMapTable;
import annotate4j.classfile.structure.stackmapframe.AppendFrame;
import annotate4j.classfile.structure.stackmapframe.FullFrame;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItem;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItemExtended;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.bin.utils.GenericTypeResolver;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The walk over a loaded model (plan task 3.1): every structure of the class file in the
 * order of its ordered fields, down every nested structure and every list of structures,
 * and every index field of every structure as a {@link ReferenceSite}. The walk is driven
 * by the types of the model — the {@code @FieldOrder} fields of a class, the type of a
 * field, the argument of a list — and by the {@link SiteTable}, never by a name; it
 * keeps the context of a site as the path of the structures that hold it, so that a
 * visitor knows the annotation an element belongs to or the method of a code array.
 * <p>
 * The steps of a class — its ordered fields, superclass first — are computed once per
 * class of the model and shared by every instance. A field that can hold an index and has
 * no row in the table can not be met here: the table is checked against the type graph
 * before the walk; it is refused all the same, with the class and the field, rather than
 * skipped.
 *
 * @author Eugene Savin
 */
final class InstanceWalker {

    /** What the walk reports. */
    interface Visitor {

        /**
         * A structure is entered, before its fields are walked.
         *
         * @param structure the structure
         * @param address   its address
         */
        default void entering(Object structure, SiteAddress address) {
        }

        /**
         * One value of an index field of a structure.
         *
         * @param owner   the structure that holds the field
         * @param field   the field of the model
         * @param kind    the kind of the index in this structure
         * @param element the position of the value in its array or list, or {@link ReferenceSite#NO_ELEMENT}
         * @param index   the value as an unsigned number
         * @param address the address of the structure
         */
        void site(Object owner, java.lang.reflect.Field field, SiteKind kind, int element, int index, SiteAddress address);
    }

    /** What the walk does with the value of an ordered field. */
    private enum Shape {
        /** An index into the constant pool: the value is a site. */
        INDEX,
        /** A {@code u2} that is not an index: nothing to report. */
        NOT_POOL,
        /** One nested structure. */
        STRUCTURE,
        /** A list of nested structures. */
        STRUCTURES
    }

    /** An ordered field of a class of the model and what the walk does with its value. */
    private record Step(java.lang.reflect.Field field, SiteKind kind, Shape shape) {
    }

    /** The steps of every class of the model that was met, by class. */
    private static final Map<Class<?>, List<Step>> STEPS = new ConcurrentHashMap<Class<?>, List<Step>>();

    private InstanceWalker() {
    }

    /**
     * Walks a loaded class file: the class file itself, its constant pool, its fields,
     * its methods, its attributes — each with what it holds — in the order of the fields.
     *
     * @param file    the model of a class file
     * @param context the context the addresses are built with
     * @param visitor what receives the structures and the sites
     */
    static void walk(ClassFile file, ValidationContext context, Visitor visitor) {
        walk(file, new SiteAddress(file, "class", true, null), context, visitor);
    }

    private static void walk(Object structure, SiteAddress address, ValidationContext context, Visitor visitor) {
        visitor.entering(structure, address);
        for (Step step : steps(structure.getClass())) {
            Object value;
            try {
                value = step.field().get(structure);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("the field " + step.field() + " of the model can not be read", e);
            }
            switch (step.shape()) {
                case INDEX -> index(structure, value, step, address, visitor);
                case STRUCTURE -> {
                    if (value != null) {
                        walk(value, Labels.child(address, step.field(), ReferenceSite.NO_ELEMENT, value, context),
                                context, visitor);
                    }
                }
                case STRUCTURES -> {
                    if (value instanceof List<?> list) {
                        for (int i = 0; i < list.size(); i++) {
                            Object element = list.get(i);
                            if (element != null) {
                                walk(element, Labels.child(address, step.field(), i, element, context), context, visitor);
                            }
                        }
                    }
                }
                case NOT_POOL -> {
                }
            }
        }
    }

    /** Reports every value of an index field: a scalar, an array or a list. */
    private static void index(Object owner, Object value, Step step, SiteAddress address, Visitor visitor) {
        SiteKind kind = kindOf(owner, step.field(), step.kind());
        if (value instanceof Short scalar) {
            visitor.site(owner, step.field(), kind, ReferenceSite.NO_ELEMENT, scalar & 0xFFFF, address);
        } else if (value instanceof short[] scalars) {
            for (int i = 0; i < scalars.length; i++) {
                visitor.site(owner, step.field(), kind, i, scalars[i] & 0xFFFF, address);
            }
        } else if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) instanceof Short scalar) {
                    visitor.site(owner, step.field(), kind, i, scalar & 0xFFFF, address);
                }
            }
        }
    }

    /**
     * The kind of an index in a structure: the kind of the table, unless the instance says
     * otherwise — a constant of an element of an annotation is a string value when the tag
     * of the element is {@code 's'}.
     */
    static SiteKind kindOf(Object owner, java.lang.reflect.Field field, SiteKind kind) {
        if (kind == SiteKind.CONSTANT_INDEX && field.getName().equals("constValueIndex")
                && owner instanceof ConstValueIndex constant && constant.getTag() == 's') {
            return SiteKind.ANNOTATION_STRING;
        }
        return kind;
    }

    /**
     * The steps of a class: the steps of its superclass, then its own ordered fields by
     * their index. The steps are built through the superclass chain, so the map is not
     * updated inside a computation of its own.
     */
    private static List<Step> steps(Class<?> type) {
        List<Step> steps = STEPS.get(type);
        if (steps == null) {
            steps = buildSteps(type);
            steps = STEPS.putIfAbsent(type, steps) == null ? steps : STEPS.get(type);
        }
        return steps;
    }

    private static List<Step> buildSteps(Class<?> type) {
        List<Step> steps = new ArrayList<Step>();
        Class<?> superclass = type.getSuperclass();
        if (superclass != null && superclass != Object.class) {
            steps.addAll(steps(superclass));
        }
        List<java.lang.reflect.Field> ordered = new ArrayList<java.lang.reflect.Field>();
        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()
                    && field.getAnnotation(FieldOrder.class) != null) {
                field.setAccessible(true);
                ordered.add(field);
            }
        }
        ordered.sort(Comparator.comparingInt(field -> field.getAnnotation(FieldOrder.class).index()));
        for (java.lang.reflect.Field field : ordered) {
            Step step = step(type, field);
            if (step != null) {
                steps.add(step);
            }
        }
        return Collections.unmodifiableList(steps);
    }

    /**
     * What the walk does with the value of an ordered field; {@code null} for a value the
     * walk does not look into.
     */
    private static Step step(Class<?> owner, java.lang.reflect.Field field) {
        Class<?> type = field.getType();
        if (SiteTable.isIndexField(field)) {
            SiteKind kind = SiteTable.kind(owner, field.getName());
            if (kind == null) {
                throw new IllegalStateException("no " + SiteKind.class.getSimpleName() + " for "
                        + SiteTable.row(owner, field.getName()) + ": every ordered field of the type short, short[] or"
                        + " List<Short> has a row in the site table (plan task 3.1)");
            }
            return new Step(field, kind, kind == SiteKind.NOT_POOL ? Shape.NOT_POOL : Shape.INDEX);
        }
        if (type == byte.class || type == byte[].class || type == int.class || type == long.class
                || type == String.class || type.isEnum()) {
            return null;        // a tag, an array of bytes, a counter of four bytes, a decoded text: nothing to walk
        }
        if (List.class.equals(type)) {
            Class<?> element = GenericTypeResolver.resolveClassArgument(field, 0);
            if (element == null) {
                throw new IllegalStateException("the element type of the list " + SiteTable.row(owner, field.getName())
                        + " of the model can not be resolved");
            }
            return new Step(field, null, Shape.STRUCTURES);
        }
        return new Step(field, null, Shape.STRUCTURE);
    }

    /** The labels the walk gives to the structures it descends into. */
    private static final class Labels {

        private Labels() {
        }

        /**
         * The address of a structure a field of the addressed structure holds. The entries
         * of the constant pool, the fields and the methods have addresses of their own; an
         * attribute table extends the address of the structure that holds it; everything
         * else is a row or a part of what the structure holds.
         */
        static SiteAddress child(SiteAddress parent, java.lang.reflect.Field via, int position, Object child,
                                 ValidationContext context) {
            Object holder = parent.structure();
            String name = via.getName();
            if (name.equals("attributeList") || holder instanceof RecordComponentInfo && name.equals("attributes")) {
                // the attribute table of the class file, of a field, of a method, of a Code attribute or of a record component
                return parent.append(child, "attribute «" + context.attributeName((Attribute) child) + "»");
            }
            if (holder instanceof ClassFile) {
                return switch (name) {
                    case "constantPoolList" -> parent.replace(child, "constant_pool #" + (position + 1));
                    case "fieldList" -> parent.replace(child, context.fieldLocation(position + 1, (Field) child));
                    case "methodList" -> parent.replace(child, context.methodLocation(position + 1, (Method) child));
                    default -> throw unknown(holder, name);
                };
            }
            if (holder instanceof AnnotationValue && name.equals("annotationValue")) {
                return parent.through(child);      // the annotation is the value of the element: it takes the address of its wrapper
            }
            String label = labelOf(holder, name, position, child, context);
            if (label == null) {
                throw unknown(holder, name);
            }
            return parent.append(child, label);
        }

        /** The label of a structure that is neither held by the class file nor an attribute; {@code null} when unknown. */
        private static String labelOf(Object holder, String name, int position, Object child, ValidationContext context) {
            if (holder instanceof CodeAttribute) {
                return name.equals("exceptionTableList") ? "exception_table[" + position + "]" : null;
            }
            if (holder instanceof InnerClassesAttribute) {
                return name.equals("innerClassList") ? "classes[" + position + "]" : null;
            }
            if (holder instanceof BootstrapMethodsAttribute) {
                return name.equals("bootstrapMethods") ? "bootstrap_methods[" + position + "]" : null;
            }
            if (holder instanceof ModuleAttribute) {
                return List.of("requires", "exports", "opens", "provides").contains(name) ? name + "[" + position + "]" : null;
            }
            if (holder instanceof RecordAttribute) {
                if (!name.equals("components")) {
                    return null;
                }
                // the address the validator gives a component, without the address of its owner
                return context.recordComponentLocation("", position, (RecordComponentInfo) child).substring(3);
            }
            if (holder instanceof StackMapTable) {
                return name.equals("stackMapFrameList") ? "entries[" + position + "]" : null;
            }
            if (holder instanceof AppendFrame) {
                return name.equals("locals") ? "locals[" + position + "]" : null;
            }
            if (holder instanceof FullFrame) {
                return name.equals("locals") ? "locals[" + position + "]"
                        : name.equals("stack") ? "stack[" + position + "]" : null;
            }
            if (holder instanceof SameLocals1StackItem || holder instanceof SameLocals1StackItemExtended) {
                return name.equals("stackItem") ? "stack[0]" : null;
            }
            if (holder instanceof LineNumberTableAttribute) {
                return name.equals("lineNumberTableList") ? "line_number_table[" + position + "]" : null;
            }
            if (holder instanceof LocalVariableTableAttribute) {
                return name.equals("localVariableTableList") ? "local_variable_table[" + position + "]" : null;
            }
            if (holder instanceof LocalVariableTypeTableAttribute) {
                return name.equals("localVariableTypeTableList") ? "local_variable_type_table[" + position + "]" : null;
            }
            if (holder instanceof RuntimeVisibleAnnotationsAttribute || holder instanceof RuntimeInvisibleAnnotationsAttribute
                    || holder instanceof RuntimeVisibleTypeAnnotationsAttribute
                    || holder instanceof RuntimeInvisibleTypeAnnotationsAttribute
                    || holder instanceof ParameterAnnotation) {
                return name.equals("annotationList") || name.equals("annotations") ? "annotations[" + position + "]" : null;
            }
            if (holder instanceof RuntimeVisibleParameterAnnotationsAttribute
                    || holder instanceof RuntimeInvisibleParameterAnnotationsAttribute) {
                return name.equals("parameterAnnotationList") ? "parameter_annotations[" + position + "]" : null;
            }
            if (holder instanceof MethodParametersAttribute) {
                return name.equals("parameters") ? "parameters[" + position + "]" : null;
            }
            if (holder instanceof AnnotationDefaultAttribute) {
                return name.equals("defaultValue") ? "default_value" : null;
            }
            if (holder instanceof ElementValuePair) {
                return name.equals("elementValue") ? "value" : null;
            }
            if (holder instanceof ArrayValue) {
                return name.equals("values") ? "values[" + position + "]" : null;
            }
            if (holder instanceof TypePath) {
                return name.equals("pathList") ? "path[" + position + "]" : null;
            }
            if (holder instanceof LocalvarTarget) {
                return name.equals("tables") ? "table[" + position + "]" : null;
            }
            if (holder instanceof TypeAnnotation) {
                return switch (name) {
                    case "elementValuePairList" -> elementValuePair(position, child, context);
                    case "targetTypeAndInfo" -> "target";
                    case "typePath" -> "type_path";
                    default -> null;
                };
            }
            if (holder instanceof Annotation) {
                return name.equals("elementValuePairList") ? elementValuePair(position, child, context) : null;
            }
            return null;
        }

        /** {@code element_value_pairs[<i>j</i>] «<i>name</i>»}: the element the pair stands for. */
        private static String elementValuePair(int position, Object child, ValidationContext context) {
            String element = context.utf8(((ElementValuePair) child).getElementNameIndex());
            return "element_value_pairs[" + position + "]" + (element == null ? "" : " «" + element + "»");
        }

        private static IllegalStateException unknown(Object holder, String field) {
            return new IllegalStateException("the walk does not know how to address the field " + field + " of "
                    + holder.getClass().getName() + ": a structure the model gains needs a label (plan task 3.1)");
        }
    }
}
