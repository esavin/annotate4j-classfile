package annotate4j.classfile.link;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.InvokestaticOperation;
import annotate4j.classfile.validation.RuleBasedClassFileValidator;
import annotate4j.classfile.validation.ValidationContext;
import annotate4j.classfile.validation.Violation;
import annotate4j.classfile.JarFixtures;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The reference sites of one class file (plan task 3.1): the linker walks the loaded model
 * and finds every field that holds an index into the constant pool, with the kind the site
 * table gives it, the structure that holds it, and the address the validator would give
 * that structure. The instance walk keeps the context — the annotation an element belongs
 * to, the method of a code array — so that one field can have two kinds: a constant of an
 * element of an annotation is a string value when the tag of the element is {@code 's'}.
 * An index the specification allows to be zero is seen and is no reference; an index that
 * may not be zero does not break the linker.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ReferenceSiteTest {

    private static final String MODEL = "annotate4j.classfile.structure.";

    /** The annotation types of the fixture: every kind of a default value of an element. */
    private static final String MARKED = """
            package pkg;

            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;

            @Retention(RetentionPolicy.RUNTIME)
            @Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD})
            public @interface Marked {
                String name() default "pkg/Sample";
                Class<?> type() default Object.class;
                RetentionPolicy policy() default RetentionPolicy.RUNTIME;
                int count() default 1;
                Nested nested() default @Nested(2);
                String[] names() default {"a", "b"};
            }
            """;
    private static final String NESTED = """
            package pkg;

            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;

            @Retention(RetentionPolicy.RUNTIME)
            public @interface Nested {
                int value();
            }
            """;
    private static final String COLOR = """
            package pkg;

            public enum Color {
                RED, GREEN
            }
            """;
    /** An interface with a default method, for the class to implement. */
    private static final String NAMED = """
            package pkg;

            public interface Named {
                String name();

                default int defaultSize() {
                    return 0;
                }
            }
            """;
    private static final String BASE = """
            package pkg;

            public class Base implements java.io.Serializable {
                public int base() {
                    return 1;
                }
            }
            """;
    /** A class with an annotation of every kind of element, a generic superclass, a code array with an exception table, local variable tables, a stack map table and a call site. */
    private static final String SAMPLE = """
            package pkg;

            import java.lang.annotation.RetentionPolicy;
            import java.util.List;
            import java.util.function.Supplier;

            @Marked(name = "other", type = Sample.class, policy = RetentionPolicy.CLASS, count = 7,
                    nested = @Nested(3), names = {"x", "y"})
            public class Sample<T extends List<String>> extends Base implements Named {
                static final Runnable STATIC = new Runnable() {
                    @Override
                    public void run() {
                    }
                };
                public static final String NAME = "pkg/Sample";
                public static int counter;
                private final Color color;

                public Sample(Color color) {
                    this.color = color;
                }

                @Marked
                public Color color() {
                    return color;
                }

                public int pick(String key, List<String> values) {
                    int result = 0;
                    for (String value : values) {
                        result += value.length();
                    }
                    Supplier<String> supplier = () -> key;
                    Object instance = new Sample(Color.RED);
                    Sample<?> sample = (Sample<?>) instance;
                    if (instance instanceof Sample<?> other) {
                        result += other.base();
                    }
                    String[] array = values.toArray(new String[0]);
                    try {
                        result = result / values.size();
                    } catch (ArithmeticException e) {
                        result = -1;
                    } catch (RuntimeException e) {
                        result = -2;
                    } finally {
                        result += 0;
                    }
                    return result + supplier.get().length() + array.length + sampleStatic() + sample.toString().length();
                }

                public String name() {
                    return NAME;
                }

                public static int sampleStatic() {
                    return counter;
                }

                static Runnable anonymous() {
                    return new Runnable() {
                        @Override
                        public void run() {
                        }
                    };
                }

                static class Inner {
                }
            }
            """;

    /** A module descriptor with every directive: the indexes the specification allows to be zero are zero in it. */
    private static final Map<String, String> MODULE = Map.of(
            "module-info.java", """
                    module zero.sample {
                        requires java.base;
                        exports zero to java.logging;
                        opens zero.internal;
                        uses zero.Svc;
                        provides zero.Svc with zero.Impl;
                    }
                    """,
            "zero/Svc.java", "package zero;\n\npublic interface Svc {\n    int call(int value);\n}\n",
            "zero/Impl.java", "package zero;\n\npublic class Impl implements Svc {\n"
                    + "    public int call(int value) {\n        return value;\n    }\n}\n",
            "zero/internal/Helper.java", "package zero.internal;\n\npublic class Helper {\n}\n");

    @Test
    public void testASiteNamesItsFileItsKindItsOwnerItsIndexAndItsAddress() throws Exception {
        ClassSpace space = ClassSpace.load(sample());
        Linker linker = space.linker();
        Assert.assertSame(linker.space(), space);
        Assert.assertEquals(linker.versionStamp(), space.versionStamp());
        ClassFileEntry entry = entry(space, "pkg/Sample.class");
        FileSites file = linker.file(entry);
        Assert.assertSame(file.entry(), entry);
        ClassFile model = entry.classFile();
        ValidationContext context = ValidationContext.of(model);

        // the name of the field «color»: a scalar site of the field_info structure
        Field color = field(model, "color");
        ReferenceSite name = the(file.sites(), site -> site.owner() == color && site.field().equals("nameIndex"));
        Assert.assertEquals(name.kind(), SiteKind.MEMBER_NAME);
        Assert.assertEquals(name.element(), ReferenceSite.NO_ELEMENT);
        Assert.assertEquals(name.instructionOffset(), ReferenceSite.NO_INSTRUCTION);
        Assert.assertFalse(name.isInstruction());
        Assert.assertEquals(name.index(), color.getNameIndex() & 0xFFFF);
        String fieldAddress = context.fieldLocation(model.getFieldList().indexOf(color) + 1, color);
        Assert.assertEquals(name.location(), where(entry) + " / " + fieldAddress);
        Assert.assertSame(name.enclosing(Field.class), color);

        // the descriptor of the method «pick»
        Method pick = method(model, "pick");
        ReferenceSite descriptor = the(file.sites(), site -> site.owner() == pick && site.field().equals("descriptorIndex"));
        Assert.assertEquals(descriptor.kind(), SiteKind.DESCRIPTOR);
        String methodAddress = context.methodLocation(model.getMethodList().indexOf(pick) + 1, pick);
        Assert.assertEquals(descriptor.location(), where(entry) + " / " + methodAddress);
        Assert.assertSame(descriptor.enclosing(Method.class), pick);

        // the site of an instruction stands under the Code attribute of its method
        ReferenceSite invoke = the(file.sites(), site -> site.owner() instanceof InvokestaticOperation);
        Assert.assertTrue(invoke.isInstruction());
        Assert.assertEquals(invoke.kind(), SiteKind.MEMBER_REF_INDEX);
        Assert.assertEquals(invoke.index(), ((InvokestaticOperation) invoke.owner()).getIndex() & 0xFFFF);
        Assert.assertEquals(invoke.location(), where(entry) + " / " + context.instructionLocation(
                context.attributeLocation(methodAddress, codeOf(pick)), invoke.instructionOffset()));
        Assert.assertSame(invoke.enclosing(CodeAttribute.class), codeOf(pick));
        Assert.assertSame(invoke.enclosing(Method.class), pick);
    }

    @Test
    public void testTheConstantPoolAndTheAttributesAreAddressedThroughTheStructuresThatHoldThem() throws Exception {
        ClassSpace space = ClassSpace.load(sample());
        ClassFileEntry entry = entry(space, "pkg/Sample.class");
        FileSites file = space.linker().file(entry);
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();

        // every entry of the pool that holds an index is a site at its own address
        for (int i = 0; i < pool.size(); i++) {
            ConstantPoolItem item = pool.get(i);
            if (item instanceof Utf8Info) {
                Assert.assertTrue(at(file, "constant_pool #" + (i + 1)).isEmpty(), "a Utf8 entry holds no index: #" + (i + 1));
            }
        }
        List<ReferenceSite> classInfoNames = file.sites().stream()
                .filter(site -> site.kind() == SiteKind.CLASS_NAME).toList();
        Assert.assertEquals(classInfoNames.size(), pool.stream().filter(item -> item instanceof annotate4j.classfile.structure.constantpool.ClassInfo).count());
        for (ReferenceSite site : classInfoNames) {
            Assert.assertEquals(site.location(), where(entry) + " / constant_pool #" + (pool.indexOf(site.owner()) + 1));
            Assert.assertEquals(site.field(), "nameIndex");
        }

        // the attributes of the class file
        // every attribute carries the index of its name: a TEXT site at the address of the attribute
        Assert.assertEquals(kinds(at(file, "class / attribute «SourceFile»")), Set.of(SiteKind.TEXT));
        Assert.assertEquals(at(file, "class / attribute «SourceFile»").size(), 2);
        Assert.assertEquals(kinds(at(file, "class / attribute «Signature»")), Set.of(SiteKind.TEXT, SiteKind.SIGNATURE));
        // the class is the host of its nest: it lists the members and has no host of its own
        Assert.assertEquals(kinds(at(file, "class / attribute «NestMembers»")), Set.of(SiteKind.TEXT));
        Assert.assertEquals(kinds(at(file, "class / attribute «NestMembers» / classes[0]")), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kinds(at(file, "class / attribute «NestMembers» / classes[1]")), Set.of(SiteKind.CLASS_INDEX));
        // the annotation: its type, its elements, and the values of the elements
        String annotation = "class / attribute «RuntimeVisibleAnnotations» / annotations[0]";
        Assert.assertEquals(kinds(at(file, annotation)), Set.of(SiteKind.DESCRIPTOR));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[0] «name»")), Set.of(SiteKind.ANNOTATION_ELEMENT));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[0] «name» / value")), Set.of(SiteKind.ANNOTATION_STRING));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[1] «type» / value")), Set.of(SiteKind.DESCRIPTOR));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[2] «policy» / value")),
                Set.of(SiteKind.DESCRIPTOR, SiteKind.ENUM_CONSTANT));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[3] «count» / value")), Set.of(SiteKind.CONSTANT_INDEX));
        // a nested annotation is the value of its element: it takes the address of the value
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[4] «nested» / value")), Set.of(SiteKind.DESCRIPTOR));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[4] «nested» / value / element_value_pairs[0] «value»")),
                Set.of(SiteKind.ANNOTATION_ELEMENT));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[4] «nested» / value / element_value_pairs[0] «value» / value")),
                Set.of(SiteKind.CONSTANT_INDEX));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[5] «names» / value / values[0]")),
                Set.of(SiteKind.ANNOTATION_STRING));
        Assert.assertEquals(kinds(at(file, annotation + " / element_value_pairs[5] «names» / value / values[1]")),
                Set.of(SiteKind.ANNOTATION_STRING));

        // the defaults of the annotation type are element values of its methods
        FileSites marked = space.linker().file(entry(space, "pkg/Marked.class"));
        Assert.assertEquals(kinds(at(marked, "method #1 «name» () / attribute «AnnotationDefault» / default_value")),
                Set.of(SiteKind.ANNOTATION_STRING));
        Assert.assertEquals(kinds(at(marked, "method #2 «type» () / attribute «AnnotationDefault» / default_value")),
                Set.of(SiteKind.DESCRIPTOR));
        Assert.assertEquals(kinds(at(marked, "method #3 «policy» () / attribute «AnnotationDefault» / default_value")),
                Set.of(SiteKind.DESCRIPTOR, SiteKind.ENUM_CONSTANT));
        Assert.assertEquals(kinds(at(marked, "method #4 «count» () / attribute «AnnotationDefault» / default_value")),
                Set.of(SiteKind.CONSTANT_INDEX));

        // the interfaces of the class file, the table of the inner classes and the bootstrap methods with its arguments
        Assert.assertEquals(kinds(at(file, "class / interface_index[0]")), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kinds(at(file, "class / attribute «InnerClasses» / classes[0]")),
                Set.of(SiteKind.CLASS_INDEX, SiteKind.INNER_NAME));
        Assert.assertEquals(kinds(at(file, "class / attribute «BootstrapMethods» / bootstrap_methods[0]")),
                Set.of(SiteKind.METHOD_HANDLE_INDEX));
        Assert.assertEquals(kinds(at(file, "class / attribute «BootstrapMethods» / bootstrap_methods[0] / bootstrap_arguments[0]")),
                Set.of(SiteKind.CONSTANT_INDEX));
        Assert.assertEquals(kinds(at(file, "class / attribute «BootstrapMethods» / bootstrap_methods[0] / bootstrap_arguments[1]")),
                Set.of(SiteKind.CONSTANT_INDEX));
        Assert.assertEquals(at(file, "class / attribute «BootstrapMethods» / bootstrap_methods[0] / bootstrap_arguments[0]").get(0).element(), 0);

        // the code attribute, its exception table, and its own attributes
        String code = "method #3 «pick» (Ljava/lang/String;Ljava/util/List;) / attribute «Code»";
        Assert.assertEquals(at(file, code + " / exception_table[0]").size(), 1, "the code attribute has an exception table");
        Assert.assertEquals(kinds(at(file, code + " / exception_table[0]")), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kinds(at(file, code + " / attribute «LocalVariableTable» / local_variable_table[0]")),
                Set.of(SiteKind.TEXT, SiteKind.DESCRIPTOR));
        Assert.assertEquals(kinds(at(file, code + " / attribute «LocalVariableTypeTable» / local_variable_type_table[0]")),
                Set.of(SiteKind.TEXT, SiteKind.SIGNATURE));
        Assert.assertTrue(at(file, code + " / attribute «LineNumberTable» / line_number_table[0]").isEmpty(), "a line number holds no index");
        Assert.assertFalse(file.sites().stream().filter(site -> site.kind() == SiteKind.CLASS_INDEX
                && site.owner() instanceof annotate4j.classfile.structure.stackmapframe.vti.ItemObject).toList().isEmpty(),
                "the stack map table names classes");
        Assert.assertEquals(file.sites().stream()
                        .filter(site -> site.owner() instanceof annotate4j.classfile.structure.stackmapframe.vti.ItemObject)
                        .map(site -> site.field()).distinct().toList(),
                List.of("constantPoolIndex"));
    }

    @Test
    public void testTheOperandsOfTheInstructionsAreSitesOfTheirKind() throws Exception {
        ClassSpace space = ClassSpace.load(sample());
        FileSites file = space.linker().file(entry(space, "pkg/Sample.class"));
        List<ReferenceSite> operands = file.sites().stream().filter(ReferenceSite::isInstruction).toList();
        Assert.assertEquals(kindsOf(operands, "getstatic"), Set.of(SiteKind.MEMBER_REF_INDEX));
        Assert.assertEquals(kindsOf(operands, "invokevirtual"), Set.of(SiteKind.MEMBER_REF_INDEX));
        Assert.assertEquals(kindsOf(operands, "invokespecial"), Set.of(SiteKind.MEMBER_REF_INDEX));
        Assert.assertEquals(kindsOf(operands, "invokestatic"), Set.of(SiteKind.MEMBER_REF_INDEX));
        Assert.assertEquals(kindsOf(operands, "invokeinterface"), Set.of(SiteKind.MEMBER_REF_INDEX));
        Assert.assertEquals(kindsOf(operands, "new"), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kindsOf(operands, "checkcast"), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kindsOf(operands, "instanceof"), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kindsOf(operands, "invokedynamic"), Set.of(SiteKind.CONSTANT_INDEX));
        for (ReferenceSite operand : operands) {
            Operation operation = (Operation) operand.owner();
            Assert.assertEquals(operand.instructionOffset(), operation.getOpcodeOffset());
            Assert.assertEquals(operand.location().endsWith(" / code[" + operation.getOpcodeOffset() + "]"), Boolean.TRUE,
                    "the address of an instruction is its offset in code[]: " + operand.location());
        }
        // every instruction that addresses the pool is a site: the instructions of the file the model decoded
        int withOperand = 0;
        for (Method method : entry(space, "pkg/Sample.class").classFile().getMethodList()) {
            for (annotate4j.classfile.structure.attribute.Attribute attribute : method.getAttributeList()) {
                if (attribute instanceof CodeAttribute code && code.getOperationList() != null) {
                    for (Operation operation : code.getOperationList().getOperations()) {
                        if (operation.getOpcodeOffset() >= 0 && poolOperand(operation)) {
                            withOperand++;
                        }
                    }
                }
            }
        }
        Assert.assertEquals(operands.size(), withOperand);
    }

    @Test
    public void testAnIndexTheSpecificationAllowsToBeZeroIsSeenAndIsNoReference() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(MODULE, "--release", "17");
        ClassSpace space = ClassSpace.load(classes);
        Linker linker = space.linker();
        FileSites descriptor = linker.file(space.node("zero.sample").base().orElseThrow());
        ClassFile model = descriptor.entry().classFile();
        Assert.assertEquals(the(descriptor.sites(), site -> site.owner() == model && site.field().equals("superClassIndex")).index(), 0);
        // javac writes the version of the release into its own requires java.base; the descriptor of the corpus, which the
        // jar tool writes, has none: the zero of requires_version_index is made here the way the corpus has it
        for (annotate4j.classfile.structure.attribute.Attribute attribute : model.getAttributeList()) {
            if (attribute instanceof annotate4j.classfile.structure.attribute.ModuleAttribute module) {
                module.getRequires().get(0).setRequiresVersionIndex((short) 0);
            }
        }
        space.markChanged(descriptor.entry());
        descriptor = space.linker().file(descriptor.entry());
        List<ReferenceSite> zeros = descriptor.sites().stream().filter(site -> site.index() == 0).toList();
        Assert.assertEquals(zeros.stream().map(site -> site.field()).sorted().toList(),
                List.of("moduleVersionIndex", "requiresVersionIndex", "superClassIndex"), "the zero indexes of a module descriptor");
        // the directives of the module attribute are sites of their kinds
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / requires[0]")), Set.of(SiteKind.MODULE_INDEX, SiteKind.TEXT));
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / exports[0]")), Set.of(SiteKind.PACKAGE_INDEX));
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / exports[0] / exports_to_index[0]")),
                Set.of(SiteKind.MODULE_INDEX));
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / opens[0]")), Set.of(SiteKind.PACKAGE_INDEX));
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / uses_index[0]")), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / provides[0]")), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kinds(at(descriptor, "class / attribute «Module» / provides[0] / provides_with_index[0]")),
                Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(kinds(at(descriptor, "class")), Set.of(SiteKind.CLASS_INDEX));
        Assert.assertEquals(at(descriptor, "class").size(), 2, "this_class and super_class");

        // the anonymous class of a field initializer: an outer class and a name it has none of, and no method it is
        // enclosed in; the anonymous class of a method body is enclosed in that method
        ClassSpace withAnonymous = ClassSpace.load(sample());
        FileSites anonymous = withAnonymous.linker().file(entry(withAnonymous, "pkg/Sample$1.class"));
        List<String> anonymousZeros = anonymous.sites().stream().filter(site -> site.index() == 0)
                .map(site -> site.field()).sorted().toList();
        Assert.assertEquals(anonymousZeros, List.of("innerNameIndex", "methodIndex", "outerClassInfoIndex"), "the zero indexes of an anonymous class");
        FileSites enclosed = withAnonymous.linker().file(entry(withAnonymous, "pkg/Sample$2.class"));
        Assert.assertEquals(enclosed.sites().stream().filter(site -> site.index() == 0).map(site -> site.field()).sorted().toList(),
                List.of("innerNameIndex", "outerClassInfoIndex"));
        ReferenceSite enclosingMethod = the(enclosed.sites(), site -> site.field().equals("methodIndex"));
        Assert.assertEquals(enclosingMethod.kind(), SiteKind.NAT_INDEX);
        Assert.assertTrue(enclosingMethod.index() > 0, "the anonymous class of a method body names that method");
        FileSites sampleFile = withAnonymous.linker().file(entry(withAnonymous, "pkg/Sample.class"));
        List<ReferenceSite> catchAlls = sampleFile.sites().stream()
                .filter(site -> site.index() == 0 && site.field().equals("catchType")).toList();
        Assert.assertFalse(catchAlls.isEmpty(), "the finally block gives catch-all handlers");
        for (ReferenceSite catchAll : catchAlls) {
            Assert.assertEquals(catchAll.kind(), SiteKind.CLASS_INDEX);
            Assert.assertEquals(catchAll.location().contains("/ exception_table["), Boolean.TRUE, catchAll.location());
        }
        // a member of the nest names its host
        Assert.assertEquals(kinds(at(anonymous, "class / attribute «NestHost»")), Set.of(SiteKind.TEXT, SiteKind.CLASS_INDEX));

        // the name of an unnamed parameter: a MethodParameters attribute the way javac writes it for a method without
        // parameter names
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.method(0x0401, "call", "(I)I").attribute("MethodParameters", new byte[]{1, 0, 0, 0, 0});
        ClassSpace withParameter = new ClassSpace().addClass("sample/Sample", ClassFileFixtures.load(builder.build(52, 0)));
        FileSites parameter = withParameter.linker().file(withParameter.node("sample/Sample").base().orElseThrow());
        ReferenceSite unnamed = the(parameter.sites(), site -> site.index() == 0 && site.field().equals("nameIndex"));
        Assert.assertEquals(unnamed.location(), "sample/Sample@base (added by hand) / method #1 «call» (I)"
                + " / attribute «MethodParameters» / parameters[0]");

        // every zero is one the specification allows, and none of them is a reference: the index 0 gives no role
        Set<String> zeroFields = new TreeSet<String>();
        for (ClassSpace checked : List.of(space, withAnonymous, withParameter)) {
            Linker checkedLinker = checked.linker();
            int zeroSites = 0;
            for (ClassFileEntry entry : checkedLinker.files()) {
                for (ReferenceSite site : checkedLinker.file(entry).sites()) {
                    if (site.index() == 0) {
                        zeroSites++;
                        zeroFields.add(site.field());
                        Assert.assertEquals(zeroIsAllowed(site), Boolean.TRUE,
                                "a zero where the specification demands an index: " + site.location());
                    }
                }
                Assert.assertTrue(checkedLinker.file(entry).roles(0).isEmpty(),
                        "the index 0 is no entry of the pool: " + entry.location());
            }
        }
        if (!zeroFields.equals(Set.of("superClassIndex", "outerClassInfoIndex", "innerNameIndex", "methodIndex",
                "moduleVersionIndex", "requiresVersionIndex", "catchType", "nameIndex"))) {
            Assert.fail("the eight indexes the specification allows to be zero must all be among the fixtures, found " + zeroFields);
        }
    }

    @Test
    public void testAnIndexThatMayNotBeZeroDoesNotBreakTheLinker() throws Exception {
        Path classes = sample();
        byte[] bytes = Files.readAllBytes(classes.resolve("pkg/Sample.class"));
        // the name_index of the first field: access_flags, this_class, super_class, interfaces_count, fields_count before it
        int nameIndex = ClassFileFixtures.afterConstantPool(bytes) + 2 + 2 + 2 + 2 + 2 + 2 + 2;
        Assert.assertTrue(ClassFileFixtures.u2(bytes, nameIndex) > 1, "the fixture finds the name_index of the first field");
        byte[] broken = ClassFileFixtures.withU2(bytes, nameIndex, 0);
        Path jar = JarFixtures.jar().add(JarFixtures.file("pkg/Sample.class", broken))
                .add(JarFixtures.file("pkg/Base.class", Files.readAllBytes(classes.resolve("pkg/Base.class"))))
                .writeTo(Files.createTempDirectory("linker-broken"));
        ClassSpace space = ClassSpace.load(jar);
        Linker linker = space.linker();
        FileSites file = linker.file(entry(space, "pkg/Sample.class"));
        ReferenceSite name = the(file.sites(), site -> site.owner() == file.entry().classFile().getFieldList().get(0)
                && site.field().equals("nameIndex"));
        Assert.assertEquals(name.index(), 0, "the broken index is seen as it is");
        Assert.assertTrue(file.roles(0).isEmpty(), "the index 0 gives no role");
        Assert.assertFalse(SiteTable.zeroAllowed(Field.class, "nameIndex"));
        // and it is the validator that reports it, under rule S-06
        List<Violation> violations = new RuleBasedClassFileValidator().validate(file.entry().classFile());
        Assert.assertEquals(violations.stream().filter(violation -> violation.ruleId().equals("S-06")).count(), 1, String.valueOf(violations));
    }

    // ---- the fixtures ----

    /** The classes of the fixture, compiled once per JVM. */
    private static final Map<String, String> SOURCES = sources();

    private static Path sampleClasses;

    private static Map<String, String> sources() {
        Map<String, String> sources = new java.util.LinkedHashMap<String, String>();
        sources.put("pkg/Sample.java", SAMPLE);
        sources.put("pkg/Base.java", BASE);
        sources.put("pkg/Named.java", NAMED);
        sources.put("pkg/Color.java", COLOR);
        sources.put("pkg/Marked.java", MARKED);
        sources.put("pkg/Nested.java", NESTED);
        return sources;
    }

    /** The directory of the compiled classes of the fixture. */
    private static synchronized Path sample() throws Exception {
        if (sampleClasses == null) {
            sampleClasses = ClassFileFixtures.compileDirectory(SOURCES, "--release", "17", "-g");
        }
        return sampleClasses;
    }

    /** Whether the instruction has an operand that addresses the constant pool (the JVMS, section 6.5). */
    private static boolean poolOperand(Operation operation) {
        return operation instanceof annotate4j.classfile.structure.operation.LdcOperation
                || operation instanceof annotate4j.classfile.structure.operation.LdcWOperation
                || operation instanceof annotate4j.classfile.structure.operation.Ldc2WOperation
                || operation instanceof annotate4j.classfile.structure.operation.GetstaticOperation
                || operation instanceof annotate4j.classfile.structure.operation.PutstaticOperation
                || operation instanceof annotate4j.classfile.structure.operation.GetfieldOperation
                || operation instanceof annotate4j.classfile.structure.operation.PutfieldOperation
                || operation instanceof annotate4j.classfile.structure.operation.InvokevirtualOperation
                || operation instanceof annotate4j.classfile.structure.operation.InvokespecialOperation
                || operation instanceof annotate4j.classfile.structure.operation.InvokestaticOperation
                || operation instanceof annotate4j.classfile.structure.operation.InvokeinterfaceOperation
                || operation instanceof annotate4j.classfile.structure.operation.InvokeDynamicOperation
                || operation instanceof annotate4j.classfile.structure.operation.NewOperation
                || operation instanceof annotate4j.classfile.structure.operation.AnewarrayOperation
                || operation instanceof annotate4j.classfile.structure.operation.CheckcastOperation
                || operation instanceof annotate4j.classfile.structure.operation.InstanceofOperation
                || operation instanceof annotate4j.classfile.structure.operation.MultianewarrayOperation;
    }

    /** Whether the specification allows the field of the site to be zero; the field may be declared by a superclass of its owner. */
    private static boolean zeroIsAllowed(ReferenceSite site) {
        for (Class<?> type = site.owner().getClass(); type != null; type = type.getSuperclass()) {
            if (SiteTable.zeroAllowed(type, site.field())) {
                return true;
            }
        }
        return false;
    }

    /** The class file of the space that was stored under the path. */
    private static ClassFileEntry entry(ClassSpace space, String path) {
        return (ClassFileEntry) space.entry(path).orElseThrow();
    }

    private static String where(ClassFileEntry entry) {
        return entry.binaryName() + "@base (" + entry.location() + ")";
    }

    private static Field field(ClassFile model, String name) {
        for (Field field : model.getFieldList()) {
            if (name.equals(utf8(model, field.getNameIndex()))) {
                return field;
            }
        }
        throw new AssertionError("no field " + name);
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

    private static CodeAttribute codeOf(Method method) {
        for (annotate4j.classfile.structure.attribute.Attribute attribute : method.getAttributeList()) {
            if (attribute instanceof CodeAttribute code) {
                return code;
            }
        }
        throw new AssertionError("no code");
    }

    private static ReferenceSite the(List<ReferenceSite> sites, Predicate<ReferenceSite> which) {
        List<ReferenceSite> found = sites.stream().filter(which::test).toList();
        Assert.assertEquals(found.size(), 1, "exactly one site: " + found);
        return found.get(0);
    }

    /** The sites whose address is the suffix: the file is addressed by the suffix itself. */
    private static List<ReferenceSite> at(FileSites file, String suffix) {
        List<ReferenceSite> found = new ArrayList<ReferenceSite>();
        for (ReferenceSite site : file.sites()) {
            if (site.location().endsWith(" / " + suffix)) {
                found.add(site);
            }
        }
        return found;
    }

    private static Set<SiteKind> kinds(List<ReferenceSite> sites) {
        Set<SiteKind> kinds = new TreeSet<SiteKind>();
        for (ReferenceSite site : sites) {
            kinds.add(site.kind());
        }
        return kinds;
    }

    private static Set<SiteKind> kindsOf(List<ReferenceSite> operands, String mnemonic) {
        Set<SiteKind> kinds = new TreeSet<SiteKind>();
        for (ReferenceSite site : operands) {
            if (mnemonic.equals(((Operation) site.owner()).getMnemonic())) {
                kinds.add(site.kind());
            }
        }
        Assert.assertFalse(kinds.isEmpty(), "the fixture has an instruction " + mnemonic);
        return kinds;
    }

}
