package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.EnclosingMethodAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.NestMembersAttribute;
import annotate4j.classfile.structure.attribute.PermittedSubclassesAttribute;
import annotate4j.classfile.structure.attribute.RuntimeVisibleAnnotationsAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonDynamicInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.LongInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Rule S-06: every index into the constant pool — of the class file, a field, a method,
 * a constant pool entry, an attribute and what it holds, an instruction with a pool
 * operand — must be greater than zero, less than {@code constant_pool_count}, and must
 * not address the second position of a {@code CONSTANT_Long_info} or
 * {@code CONSTANT_Double_info} (the JVM specification, sections 4.1 and 4.4). An item
 * the specification allows to be zero — {@code super_class} of {@code java.lang.Object},
 * the outer class and the name of an anonymous class, the method of an
 * {@code EnclosingMethod} of a class not enclosed in a method, a version index, the
 * catch type of a catch-all handler, the name of an unnamed parameter — may be zero.
 * Not pool indexes: the slots of the local variables, the targets of the type
 * annotations, and {@code bootstrap_method_attr_index}, which addresses the
 * {@code bootstrap_methods} table.
 *
 * @author Eugene Savin
 */
public class PoolIndexRuleTest {

    private static final String RICH = ""
            + "import java.lang.annotation.ElementType;\n"
            + "import java.lang.annotation.Retention;\n"
            + "import java.lang.annotation.RetentionPolicy;\n"
            + "import java.lang.annotation.Target;\n"
            + "@Target({ElementType.TYPE_USE, ElementType.METHOD}) @Retention(RetentionPolicy.RUNTIME) @interface Marked { }\n"
            + "@Marked public class Rich<T extends Comparable<T>> {\n"
            + "    @Marked public static final long BIG = 123456789012345L;\n"
            + "    public enum Kind { ONE, TWO }\n"
            + "    @Marked public <@Marked U> U id(@Marked U u) throws IllegalStateException {\n"
            + "        try { return u; } catch (RuntimeException e) { throw e; } finally { }\n"
            + "    }\n"
            + "    public Runnable task() { return () -> { }; }\n"
            + "    public Kind pick(Kind kind) { switch (kind) { case ONE: return Kind.TWO; default: return Kind.ONE; } }\n"
            + "    public String name() { return \"rich\"; }\n"
            + "}\n";

    @Test
    public void testCompiledFilesAreNotReported() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of("Rich.java", RICH), "--release", "11");
        try (java.util.stream.Stream<Path> files = java.nio.file.Files.walk(classes)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (file.toString().endsWith(".class")) {
                    Assert.assertEquals(violationsFor(ClassFileFixtures.load(Files.readAllBytes(file))),
                            List.of(), file.toString());
                }
            }
        }
    }

    @Test
    public void testAnIndexOfZero() throws Exception {
        ClassFile model = rich();
        field(model).setNameIndex((short) 0);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.ruleId(), "S-06");
        Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
        Assert.assertEquals(violation.location(), "field #1", "the name is left out of the address: it is the broken index");
        Assert.assertTrue(violation.message().contains("name_index"), violation.message());
        Assert.assertTrue(violation.message().contains("0"), violation.message());
        Assert.assertTrue(violation.message().contains("4.1"), violation.message());
    }

    @Test
    public void testAnIndexPastTheEnd() throws Exception {
        ClassFile model = rich();
        Method pick = method(model, "pick");
        int position = model.getMethodList().indexOf(pick) + 1;
        pick.setDescriptorIndex((short) 400);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Violation violation = violations.get(0);
        Assert.assertEquals(violation.location(), "method #" + position + " «pick»",
                "the argument types are left out of the address: the descriptor index is the broken one");
        Assert.assertTrue(violation.message().contains("descriptor_index"), violation.message());
        Assert.assertTrue(violation.message().contains("400"), violation.message());
        Assert.assertTrue(violation.message().contains("constant_pool_count"), violation.message());
    }

    @Test
    public void testThePlaceholderOfALong() throws Exception {
        // the second position of the CONSTANT_Long_info of BIG is not a constant pool entry
        ClassFile model = rich();
        int longIndex = -1;
        ClassInfo lastClass = null;
        for (int i = 0; i < model.getConstantPoolList().size(); i++) {
            Object entry = model.getConstantPoolList().get(i);
            if (entry instanceof LongInfo && longIndex < 0) {
                longIndex = i + 1;
            }
            if (entry instanceof ClassInfo classInfo) {
                lastClass = classInfo;
            }
        }
        Assert.assertTrue(longIndex > 0, "the fixture has a CONSTANT_Long_info");
        Assert.assertNotNull(lastClass);
        lastClass.setNameIndex((short) (longIndex + 1));
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).location().startsWith("constant_pool #"), violations.get(0).location());
        Assert.assertTrue(violations.get(0).message().contains("CONSTANT_Long_info"), violations.get(0).message());
    }

    @Test
    public void testTheIndexesAnAttributeHolds() throws Exception {
        ClassFile model = rich();
        RuntimeVisibleAnnotationsAttribute annotations = null;
        for (Attribute attribute : model.getAttributeList()) {
            if (attribute instanceof RuntimeVisibleAnnotationsAttribute visible) {
                annotations = visible;
            }
        }
        Assert.assertNotNull(annotations, "the fixture class is annotated");
        annotations.getAnnotationList().get(0).setTypeIndex((short) 0);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "class / attribute «RuntimeVisibleAnnotations»");
        Assert.assertTrue(violations.get(0).message().contains("type_index"), violations.get(0).message());

        model = rich();
        BootstrapMethodsAttribute bootstrap = null;
        for (Attribute attribute : model.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute methods) {
                bootstrap = methods;
            }
        }
        Assert.assertNotNull(bootstrap, "the lambda has bootstrap methods");
        bootstrap.getBootstrapMethods().get(0).setBootstrapMethodRef((short) 400);
        violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "class / attribute «BootstrapMethods» / bootstrap_methods[0]");
    }

    @Test
    public void testThePoolOperandOfAnInstruction() throws Exception {
        ClassFile model = rich();
        LdcOperation ldc = null;
        for (Method method : model.getMethodList()) {
            for (Attribute attribute : method.getAttributeList()) {
                if (attribute instanceof CodeAttribute code && code.getOperationList() != null) {
                    for (Operation operation : code.getOperationList().getOperations()) {
                        if (operation instanceof LdcOperation ldc1 && ldc == null) {
                            ldc = ldc1;
                        }
                    }
                }
            }
        }
        Assert.assertNotNull(ldc, "the fixture has an ldc");
        ldc.setIndex((byte) 0);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).location().matches(
                "method #\\d+ «[\\w$<>]+» \\(.*\\) / attribute «Code» / code\\[\\d+\\]"), violations.get(0).location());
        Assert.assertTrue(violations.get(0).message().contains("0"), violations.get(0).message());
    }

    @Test
    public void testTheIndexesTheSpecificationAllowsToBeZero() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int inner = builder.classEntry(builder.utf8("sample/Outer$1"));
        int enclosing = builder.classEntry(builder.utf8("sample/Outer"));
        builder.attribute("EnclosingMethod", new byte[]{(byte) (enclosing >>> 8), (byte) enclosing, 0, 0});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeShort(1);                 // number_of_classes
        data.writeShort(inner);
        data.writeShort(0);                 // outer_class_info_index: an anonymous class has none
        data.writeShort(0);                 // inner_name_index: an anonymous class has no name
        data.writeShort(0);
        builder.attribute("InnerClasses", out.toByteArray());
        ClassFile model = ClassFileFixtures.load(builder.build(52, 0));
        Assert.assertEquals(violationsFor(model), List.of(),
                "method_index of EnclosingMethod, outer_class_info_index and inner_name_index may be zero");
        // and a zero where the specification demands an index is still an error
        EnclosingMethodAttribute enclosingMethod = null;
        InnerClassesAttribute innerClasses = null;
        for (Attribute attribute : model.getAttributeList()) {
            if (attribute instanceof EnclosingMethodAttribute e) {
                enclosingMethod = e;
            } else if (attribute instanceof InnerClassesAttribute i) {
                innerClasses = i;
            }
        }
        Assert.assertNotNull(enclosingMethod);
        Assert.assertNotNull(innerClasses);
        enclosingMethod.setClassIndex((short) 0);
        InnerClass entry = innerClasses.getInnerClassList().get(0);
        entry.setInnerClassInfoIndex((short) 0);
        List<Violation> violations = violationsFor(model);
        Assert.assertEquals(violations.size(), 2, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "class / attribute «EnclosingMethod»");
        Assert.assertEquals(violations.get(1).location(), "class / attribute «InnerClasses» / classes[0]");
    }

    @Test
    public void testWhatIsNoPoolIndex() throws Exception {
        // bootstrap_method_attr_index addresses the bootstrap_methods table, not the constant pool
        ClassFile model = rich();
        int dynamics = 0;
        for (int i = 0; i < model.getConstantPoolList().size(); i++) {
            if (model.getConstantPoolList().get(i) instanceof CommonDynamicInfo dynamic) {
                dynamic.setBootstrapMethodAttrIndex((short) 200);
                dynamics++;
            }
        }
        Assert.assertTrue(dynamics > 0, "the lambda has a CONSTANT_InvokeDynamic_info");
        Assert.assertEquals(violationsFor(model), List.of(), "bootstrap_method_attr_index is no pool index");
    }

    @Test
    public void testTheClassesOfANestAndOfASealedTypeArePoolIndexes() throws Exception {
        // the two lists of class indexes whose name does not say Index (plan task 3.1): the heuristic by the name
        // missed them, and an index that leads nowhere in them was not reported
        Path classes = ClassFileFixtures.compileDirectory(Map.of(
                "pkg/Host.java", "package pkg;\n\npublic class Host {\n"
                        + "    public static final long BIG = 123456789012345L;\n"
                        + "    static class Member {\n    }\n"
                        + "    public static int member() {\n        return new Member().hashCode();\n    }\n}\n",
                "pkg/Shape.java", "package pkg;\n\npublic sealed interface Shape permits pkg.Circle, pkg.Square {\n}\n",
                "pkg/Circle.java", "package pkg;\n\npublic final class Circle implements Shape {\n}\n",
                "pkg/Square.java", "package pkg;\n\npublic record Square(double side) implements Shape {\n}\n"),
                "--release", "17");
        ClassFile host = ClassFileFixtures.load(Files.readAllBytes(classes.resolve("pkg/Host.class")));
        ClassFile shape = ClassFileFixtures.load(Files.readAllBytes(classes.resolve("pkg/Shape.class")));
        NestMembersAttribute nest = attribute(host, NestMembersAttribute.class);
        PermittedSubclassesAttribute permitted = attribute(shape, PermittedSubclassesAttribute.class);
        Assert.assertEquals(nest.getClasses(), List.of((short) indexOfClass(host, "pkg/Host$Member")));
        Assert.assertEquals(permitted.getClasses().size(), 2, "Circle and Square");
        Assert.assertEquals(violationsFor(host), List.of(), "a correct nest is not reported");
        Assert.assertEquals(violationsFor(shape), List.of(), "a correct sealed type is not reported");

        // a zero in the classes of a nest
        nest.getClasses().set(0, (short) 0);
        List<Violation> violations = violationsFor(host);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).ruleId(), "S-06");
        Assert.assertEquals(violations.get(0).location(), "class / attribute «NestMembers»", violations.get(0).location());
        Assert.assertTrue(violations.get(0).message().contains("classes"), violations.get(0).message());

        // an index past the end of the pool, and the second position of a CONSTANT_Long_info, in the classes of a sealed type
        int longIndex = -1;
        for (int i = 0; i < host.getConstantPoolList().size(); i++) {
            if (longIndex < 0 && host.getConstantPoolList().get(i) instanceof LongInfo) {
                longIndex = i + 1;
            }
        }
        Assert.assertTrue(longIndex > 0, "the fixture has a CONSTANT_Long_info");
        nest.getClasses().set(0, (short) (longIndex + 1));
        violations = violationsFor(host);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertTrue(violations.get(0).message().contains("CONSTANT_Long_info"), violations.get(0).message());

        permitted.getClasses().set(1, (short) 400);
        violations = violationsFor(shape);
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "class / attribute «PermittedSubclasses»", violations.get(0).location());
        Assert.assertTrue(violations.get(0).message().contains("400"), violations.get(0).message());
        Assert.assertTrue(violations.get(0).message().contains("constant_pool_count"), violations.get(0).message());
    }

    @Test
    public void testTheRuleDoesNotLookThroughThePoolByTheReferenceOfAStructure() throws Exception {
        // Every structure that reads an index — the class file, an entry, a field, a method, an
        // attribute, an instruction — refers to the pool of its file to resolve it. A rule that
        // looked through that list for every such structure would read the whole pool once per
        // entry, per field, per method, per attribute and per instruction: the square of the
        // size of the pool, 160 seconds on a file whose pool is full (65 534 entries) — found
        // by the sweep of the class renaming (plan task 5.7). The walk delivers every entry of
        // the pool to the rule itself.
        ClassFile model = rich();
        CountingPool pool = new CountingPool(model.getConstantPoolList());
        int holders = 1;
        model.setConstantPoolList(pool);
        for (ConstantPoolItem entry : pool) {
            if (entry != null) {     // the second position of a CONSTANT_Long_info holds no entry
                entry.setConstantPoolList(pool);
                holders++;
            }
        }
        for (Field field : model.getFieldList()) {
            field.setConstantPoolList(pool);
            holders += 1 + watch(field.getAttributeList(), pool);
        }
        for (Method method : model.getMethodList()) {
            method.setConstantPoolList(pool);
            holders += 1 + watch(method.getAttributeList(), pool);
        }
        holders += watch(model.getAttributeList(), pool);
        Assert.assertTrue(holders > pool.size(), holders + " structures refer to a pool of " + pool.size() + " entries");

        List<Violation> violations = violationsFor(model);

        Assert.assertEquals(violations, List.of(), String.valueOf(violations));
        Assert.assertTrue(pool.iterations <= 2, "the pool was looked through " + pool.iterations + " times for " + holders
                + " structures that refer to it: once per structure is the square of the size of the pool");
    }

    /**
     * Gives every attribute of the table, the instructions of a {@code Code} attribute and its
     * own attributes included, the pool; says how many structures were given it.
     */
    private static int watch(List<Attribute> attributes, CountingPool pool) {
        int holders = 0;
        for (Attribute attribute : attributes) {
            attribute.setConstantPoolList(pool);
            holders++;
            if (attribute instanceof CodeAttribute code) {
                for (Operation operation : code.getOperationList().getOperations()) {
                    operation.setConstantPoolList(pool);
                    holders++;
                }
                holders += watch(code.getAttributeList(), pool);
            }
        }
        return holders;
    }

    /** The constant pool of a file that counts how many times a structure looks through it. */
    private static final class CountingPool extends ArrayList<ConstantPoolItem> {

        private int iterations;

        CountingPool(List<ConstantPoolItem> entries) {
            super(entries);
        }

        @Override
        public Iterator<ConstantPoolItem> iterator() {
            iterations++;
            return super.iterator();
        }
    }

    private static <A extends Attribute> A attribute(ClassFile model, Class<A> type) {
        for (Attribute attribute : model.getAttributeList()) {
            if (type.isInstance(attribute)) {
                return type.cast(attribute);
            }
        }
        throw new AssertionError("no attribute " + type.getSimpleName());
    }

    private static int indexOfClass(ClassFile model, String name) {
        for (int i = 0; i < model.getConstantPoolList().size(); i++) {
            if (model.getConstantPoolList().get(i) instanceof ClassInfo classInfo
                    && ((Utf8Info) model.getConstantPoolList().get((classInfo.getNameIndex() & 0xFFFF) - 1)).getBytesStr().equals(name)) {
                return i + 1;
            }
        }
        throw new AssertionError("no class " + name);
    }

    private static ClassFile rich() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(Map.of("Rich.java", RICH), "--release", "11");
        return ClassFileFixtures.load(Files.readAllBytes(classes.resolve("Rich.class")));
    }

    private static Field field(ClassFile model) {
        return model.getFieldList().get(0);
    }

    private static Method method(ClassFile model, String name) {
        for (Method method : model.getMethodList()) {
            if (name.equals(utf8(model, method.getNameIndex()))) {
                return method;
            }
        }
        throw new AssertionError("no method " + name);
    }

    private static String utf8(ClassFile model, short index) {
        return ((Utf8Info) model.getConstantPoolList().get((index & 0xFFFF) - 1)).getBytesStr();
    }

    private static List<Violation> violationsFor(ClassFile classFile) {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "S-06");
    }
}
