package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.annotation.Annotation;
import annotate4j.classfile.structure.annotation.AnnotationValue;
import annotate4j.classfile.structure.annotation.ArrayValue;
import annotate4j.classfile.structure.annotation.ElementValue;
import annotate4j.classfile.structure.annotation.ElementValuePair;
import annotate4j.classfile.structure.annotation.ParameterAnnotation;
import annotate4j.classfile.structure.annotation.TypeAnnotation;
import annotate4j.classfile.structure.attribute.AnnotationDefaultAttribute;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import annotate4j.classfile.structure.attribute.StackMapTable;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.stackmapframe.FullFrame;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItem;
import annotate4j.classfile.structure.stackmapframe.SameLocals1StackItemExtended;
import annotate4j.classfile.structure.stackmapframe.StackMapFrame;
import annotate4j.classfile.structure.stackmapframe.vti.VerificationTypeInfo;
import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The specification coverage of the corpus (plan task 4.2, {@code SpecCoverageTest}):
 * every construction of the tables of chapter 4 of the JVM specification, SE 25, counted
 * over the union of the corpus — the 17 constant pool tags of table 4.4-B, the 30
 * predefined attributes of table 4.7-B each in every location table 4.7-C allows it, the
 * 7 stack map frame kinds of table 4.7.4, the 9 verification type tags of table 4.7.4-B,
 * the 22 {@code target_type} values of table 4.7.20-A and the 13 {@code element_value}
 * tags of section 4.7.16.1. The report of the walk is the coverage matrix of the README.
 */
final class SpecCoverage {

    /** A construction and where it was seen first. */
    static final class Cell {
        private int count;
        private String example;

        synchronized void add(String file) {
            if (count == 0) {
                example = file;
            }
            count++;
        }

        synchronized int count() {
            return count;
        }

        synchronized String example() {
            return example;
        }
    }

    /** The constant pool tags of table 4.4-B; tag 2 is unassigned. */
    static final Set<Integer> CONSTANT_POOL_TAGS = new java.util.TreeSet<Integer>(
            Set.of(1, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 15, 16, 17, 18, 19, 20));

    /**
     * The predefined attributes of table 4.7-B and the locations table 4.7-C defines
     * them for: {@code "name @ location"}, location one of class, field, method, code
     * and record component.
     */
    static final Set<String> ATTRIBUTE_LOCATIONS = attributeLocations();

    private static Set<String> attributeLocations() {
        Map<String, String> locations = new LinkedHashMap<String, String>();
        locations.put("SourceFile", "class");
        locations.put("InnerClasses", "class");
        locations.put("EnclosingMethod", "class");
        locations.put("SourceDebugExtension", "class");
        locations.put("BootstrapMethods", "class");
        locations.put("Module", "class");
        locations.put("ModulePackages", "class");
        locations.put("ModuleMainClass", "class");
        locations.put("NestHost", "class");
        locations.put("NestMembers", "class");
        locations.put("Record", "class");
        locations.put("PermittedSubclasses", "class");
        locations.put("ConstantValue", "field");
        locations.put("Code", "method");
        locations.put("Exceptions", "method");
        locations.put("RuntimeVisibleParameterAnnotations", "method");
        locations.put("RuntimeInvisibleParameterAnnotations", "method");
        locations.put("AnnotationDefault", "method");
        locations.put("MethodParameters", "method");
        locations.put("Synthetic", "class;field;method");
        locations.put("Deprecated", "class;field;method");
        locations.put("Signature", "class;field;method;record component");
        locations.put("RuntimeVisibleAnnotations", "class;field;method;record component");
        locations.put("RuntimeInvisibleAnnotations", "class;field;method;record component");
        locations.put("LineNumberTable", "code");
        locations.put("LocalVariableTable", "code");
        locations.put("LocalVariableTypeTable", "code");
        locations.put("StackMapTable", "code");
        locations.put("RuntimeVisibleTypeAnnotations", "class;field;method;code;record component");
        locations.put("RuntimeInvisibleTypeAnnotations", "class;field;method;code;record component");
        Set<String> pairs = new java.util.TreeSet<String>();
        locations.forEach((name, sites) -> {
            for (String site : sites.split(";")) {
                pairs.add(name + " @ " + site);
            }
        });
        return pairs;
    }

    /** The seven frame kinds of table 4.7.4. */
    static final List<String> FRAME_KINDS = List.of("same_frame", "same_locals_1_stack_item_frame",
            "same_locals_1_stack_item_frame_extended", "chop_frame", "same_frame_extended",
            "append_frame", "full_frame");

    /** The nine verification type tags of table 4.7.4-B. */
    static final Set<Integer> VERIFICATION_TYPES = new java.util.TreeSet<Integer>(Set.of(0, 1, 2, 3, 4, 5, 6, 7, 8));

    /** The 22 {@code target_type} values of table 4.7.20-A. */
    static final Set<Integer> TARGET_TYPES = new java.util.TreeSet<Integer>(Set.of(0x00, 0x01, 0x10, 0x11, 0x12,
            0x13, 0x14, 0x15, 0x16, 0x17, 0x40, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4A, 0x4B));

    /** The 13 {@code element_value} tags of section 4.7.16.1. */
    static final Set<Character> ELEMENT_VALUE_TAGS = new java.util.LinkedHashSet<Character>(
            List.of('B', 'C', 'D', 'F', 'I', 'J', 'S', 'Z', 's', 'e', 'c', '[', '@'));

    private final Map<Integer, Cell> constantPoolTags = new java.util.concurrent.ConcurrentHashMap<Integer, Cell>();
    private final Map<String, Cell> attributes = new java.util.concurrent.ConcurrentHashMap<String, Cell>();
    private final Map<String, Cell> frameKinds = new java.util.concurrent.ConcurrentHashMap<String, Cell>();
    private final Map<Integer, Cell> verificationTypes = new java.util.concurrent.ConcurrentHashMap<Integer, Cell>();
    private final Map<Integer, Cell> targetTypes = new java.util.concurrent.ConcurrentHashMap<Integer, Cell>();
    private final Map<Character, Cell> elementValueTags = new java.util.concurrent.ConcurrentHashMap<Character, Cell>();

    /** Walks every file of the corpus and collects the coverage. */
    static SpecCoverage over(List<CorpusFile> files) throws IOException, FieldReadException {
        SpecCoverage coverage = new SpecCoverage();
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            // the loads run in parallel; the cells of the coverage are thread-safe
            files.parallelStream().forEach(file -> {
                try {
                    coverage.walk(ClassFileFixtures.load(file.bytes()), file.describe());
                } catch (FieldReadException e) {
                    throw new IllegalStateException("a corpus file must load: " + file.describe(), e);
                }
            });
        }
        return coverage;
    }

    private void walk(ClassFile classFile, String file) {
        List<ConstantPoolItem> pool = classFile.getConstantPoolList();
        for (ConstantPoolItem item : pool) {
            if (item != null) {
                cell(constantPoolTags, item.getTag() & 0xFF).add(file);
            }
        }
        walkAttributes(classFile.getAttributeList(), "class", pool, file);
        for (Field field : classFile.getFieldList()) {
            walkAttributes(field.getAttributeList(), "field", pool, file);
        }
        for (Method method : classFile.getMethodList()) {
            walkAttributes(method.getAttributeList(), "method", pool, file);
        }
    }

    private void walkAttributes(List<Attribute> attributeList, String site, List<ConstantPoolItem> pool,
                                String file) {
        for (Attribute attribute : attributeList) {
            String name = utf8(pool, attribute.getAttributeNameIndex() & 0xFFFF);
            cell(attributes, name + " @ " + site).add(file);
            if (attribute instanceof CodeAttribute code) {
                walkAttributes(code.getAttributeList(), "code", pool, file);
            }
            if (attribute instanceof RecordAttribute record) {
                for (RecordComponentInfo component : record.getComponents()) {
                    walkAttributes(component.getAttributes(), "record component", pool, file);
                }
            }
            if (attribute instanceof StackMapTable stackMapTable) {
                for (StackMapFrame frame : stackMapTable.getStackMapFrameList()) {
                    walkFrame(frame, file);
                }
            }
            if (attribute instanceof RuntimeVisibleAnnotationsAttribute annotations) {
                walkAnnotations(annotations.getAnnotationList(), file);
            }
            if (attribute instanceof RuntimeInvisibleAnnotationsAttribute annotations) {
                walkAnnotations(annotations.getAnnotationList(), file);
            }
            if (attribute instanceof RuntimeVisibleTypeAnnotationsAttribute annotations) {
                walkTypeAnnotations(annotations.getAnnotations(), file);
            }
            if (attribute instanceof RuntimeInvisibleTypeAnnotationsAttribute annotations) {
                walkTypeAnnotations(annotations.getAnnotations(), file);
            }
            if (attribute instanceof RuntimeVisibleParameterAnnotationsAttribute parameterAnnotations) {
                walkParameterAnnotations(parameterAnnotations.getParameterAnnotationList(), file);
            }
            if (attribute instanceof RuntimeInvisibleParameterAnnotationsAttribute parameterAnnotations) {
                walkParameterAnnotations(parameterAnnotations.getParameterAnnotationList(), file);
            }
            if (attribute instanceof AnnotationDefaultAttribute annotationDefault) {
                walkElementValue(annotationDefault.getDefaultValue(), file);
            }
        }
    }

    private void walkFrame(StackMapFrame frame, String file) {
        cell(frameKinds, frameKind(frame.getFrameType() & 0xFF)).add(file);
        if (frame instanceof SameLocals1StackItem sameLocals) {
            cell(verificationTypes, sameLocals.getStackItem().getTag() & 0xFF).add(file);
        }
        if (frame instanceof SameLocals1StackItemExtended sameLocals) {
            cell(verificationTypes, sameLocals.getStackItem().getTag() & 0xFF).add(file);
        }
        if (frame instanceof FullFrame fullFrame) {
            for (VerificationTypeInfo local : fullFrame.getLocals()) {
                cell(verificationTypes, local.getTag() & 0xFF).add(file);
            }
            for (VerificationTypeInfo stackItem : fullFrame.getStack()) {
                cell(verificationTypes, stackItem.getTag() & 0xFF).add(file);
            }
        }
    }

    private static String frameKind(int frameType) {
        if (frameType <= 63) {
            return "same_frame";
        }
        if (frameType <= 127) {
            return "same_locals_1_stack_item_frame";
        }
        if (frameType == 247) {
            return "same_locals_1_stack_item_frame_extended";
        }
        if (frameType <= 250) {
            return "chop_frame";
        }
        if (frameType == 251) {
            return "same_frame_extended";
        }
        if (frameType <= 254) {
            return "append_frame";
        }
        return "full_frame";
    }

    private void walkAnnotations(List<Annotation> annotations, String file) {
        for (Annotation annotation : annotations) {
            for (ElementValuePair pair : annotation.getElementValuePairList()) {
                walkElementValue(pair.getElementValue(), file);
            }
        }
    }

    private void walkParameterAnnotations(List<ParameterAnnotation> parameterAnnotations, String file) {
        for (ParameterAnnotation parameterAnnotation : parameterAnnotations) {
            walkAnnotations(parameterAnnotation.getAnnotationList(), file);
        }
    }

    private void walkTypeAnnotations(List<TypeAnnotation> annotations, String file) {
        for (TypeAnnotation annotation : annotations) {
            cell(targetTypes, annotation.getTargetTypeAndInfo().getTargetType() & 0xFF).add(file);
            for (ElementValuePair pair : annotation.getElementValuePairList()) {
                walkElementValue(pair.getElementValue(), file);
            }
        }
    }

    private void walkElementValue(ElementValue value, String file) {
        cell(elementValueTags, (char) (value.getTag() & 0xFF)).add(file);
        if (value instanceof AnnotationValue annotationValue) {
            walkAnnotations(List.of(annotationValue.getAnnotationValue()), file);
        }
        if (value instanceof ArrayValue arrayValue) {
            for (ElementValue element : arrayValue.getValues()) {
                walkElementValue(element, file);
            }
        }
    }

    private static String utf8(List<ConstantPoolItem> pool, int index) {
        return index > 0 && index <= pool.size() && pool.get(index - 1) instanceof Utf8Info utf8
                ? utf8.getBytesStr()
                : "?" + index;
    }

    private static <K> Cell cell(Map<K, Cell> cells, K key) {
        return cells.computeIfAbsent(key, k -> new Cell());
    }

    /** The constructions the corpus does not contain; empty when the coverage is full. */
    List<String> missing() {
        List<String> missing = new java.util.ArrayList<String>();
        for (int tag : CONSTANT_POOL_TAGS) {
            if (!constantPoolTags.containsKey(tag)) {
                missing.add("constant pool tag " + tag);
            }
        }
        for (String pair : ATTRIBUTE_LOCATIONS) {
            if (!attributes.containsKey(pair)) {
                missing.add("attribute " + pair);
            }
        }
        for (String kind : FRAME_KINDS) {
            if (!frameKinds.containsKey(kind)) {
                missing.add("stack map frame kind " + kind);
            }
        }
        for (int tag : VERIFICATION_TYPES) {
            if (!verificationTypes.containsKey(tag)) {
                missing.add("verification type tag " + tag);
            }
        }
        for (int targetType : TARGET_TYPES) {
            if (!targetTypes.containsKey(targetType)) {
                missing.add(String.format("target_type 0x%02X", targetType));
            }
        }
        for (char tag : ELEMENT_VALUE_TAGS) {
            if (!elementValueTags.containsKey(tag)) {
                missing.add("element_value tag '" + tag + "'");
            }
        }
        return missing;
    }

    /** The coverage matrix, one table per dimension of the specification. */
    String matrix() {
        StringBuilder matrix = new StringBuilder();
        matrix.append("# Specification coverage of the corpus\n\n");
        matrix.append("Every construction of the tables of chapter 4 of the JVM specification, SE 25,\n");
        matrix.append("counted over the union of the corpus; the example is the first corpus file the\n");
        matrix.append("construction was seen in.\n\n");
        matrix.append("## Constant pool tags (table 4.4-B)\n\n");
        matrix.append("| tag | count | example |\n|---|---|---|\n");
        for (int tag : CONSTANT_POOL_TAGS) {
            row(matrix, String.valueOf(tag), constantPoolTags.get(tag));
        }
        matrix.append("\n## Predefined attributes (tables 4.7-B and 4.7-C)\n\n");
        matrix.append("| attribute | location | count | example |\n|---|---|---|---|\n");
        for (String pair : ATTRIBUTE_LOCATIONS) {
            String[] parts = pair.split(" @ ");
            row(matrix, parts[0] + " | " + parts[1], attributes.get(pair));
        }
        matrix.append("\n## Stack map frame kinds (table 4.7.4)\n\n");
        matrix.append("| frame kind | count | example |\n|---|---|---|\n");
        for (String kind : FRAME_KINDS) {
            row(matrix, kind, frameKinds.get(kind));
        }
        matrix.append("\n## Verification type tags (table 4.7.4-B)\n\n");
        matrix.append("| tag | count | example |\n|---|---|---|\n");
        for (int tag : VERIFICATION_TYPES) {
            row(matrix, String.valueOf(tag), verificationTypes.get(tag));
        }
        matrix.append("\n## Type annotation targets (table 4.7.20-A)\n\n");
        matrix.append("| target_type | count | example |\n|---|---|---|\n");
        for (int targetType : TARGET_TYPES) {
            row(matrix, String.format("0x%02X", targetType), targetTypes.get(targetType));
        }
        matrix.append("\n## element_value tags (section 4.7.16.1)\n\n");
        matrix.append("| tag | count | example |\n|---|---|---|\n");
        for (char tag : ELEMENT_VALUE_TAGS) {
            row(matrix, "'" + tag + "'", elementValueTags.get(tag));
        }
        return matrix.toString();
    }

    private static void row(StringBuilder matrix, String construction, Cell cell) {
        if (cell == null) {
            matrix.append("| ").append(construction).append(" | 0 | — |\n");
        } else {
            matrix.append("| ").append(construction).append(" | ").append(cell.count()).append(" | ")
                    .append(cell.example()).append(" |\n");
        }
    }
}
