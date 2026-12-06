package annotate4j.classfile.validation;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.SignatureAttribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import annotate4j.classfile.structure.attribute.module.Opens;
import annotate4j.classfile.structure.attribute.module.Provides;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.LongInfo;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The framework of the class file validator (plan task 3.3): a validator is a set of
 * independent rules and one walk of the loaded tree. The walk calls a hook of every rule
 * for the class file, every constant, every field, every method, every attribute list
 * (recursively, with the attributes of the record components), the directives of a
 * {@code Module} attribute, the classes of {@code InnerClasses}, the bootstrap methods and
 * every instruction, and gives each hook the address of its item. A rule reports through a
 * shared context, which also answers what a rule needs to know about the file: its
 * version, the constant pool through safe accessors, names, flags and addresses. A
 * malformed model — a bad index, a missing list — must never make the validator throw.
 *
 * @author Eugene Savin
 */
public class ValidationFrameworkTest {

    private static final String WALK_SAMPLE = ""
            + "import java.lang.Deprecated;\n"
            + "@Deprecated\n"
            + "public class WalkSample<T> {\n"
            + "    public static final int LIMIT = 1;\n"
            + "    public static final long BIG = 123456789012345L;\n"
            + "    public static final double RATIO = 0.25d;\n"
            + "    private final T value;\n"
            + "    public WalkSample(T value) { this.value = value; }\n"
            + "    public T value() { return value; }\n"
            + "    public Runnable task() { return () -> { }; }\n"
            + "    public static int pick(String s) { return switch (s) { case \"a\" -> 1; default -> 0; }; }\n"
            + "    public class Inner { }\n"
            + "    public static void main(String[] args) { new WalkSample<String>(\"x\").task().run(); }\n"
            + "}\n";

    private static final String PAIR = "public record Pair<A, B>(A first, B second) { }\n";

    private static final Map<String, String> MODULE = Map.of(
            "module-info.java", ""
                    + "module walksample {\n"
                    + "    requires java.base;\n"
                    + "    exports p;\n"
                    + "    opens q;\n"
                    + "    uses p.Service;\n"
                    + "    provides p.Service with p.Impl;\n"
                    + "}\n",
            "p/Service.java", "package p;\npublic interface Service { }\n",
            "p/Impl.java", "package p;\npublic class Impl implements Service { }\n",
            "q/B.java", "package q;\npublic class B { }\n");

    /**
     * {@code annotate4j.classfile.validation}, addressed by name: the test was written
     * before the framework existed and keeps compiling against the code without it.
     */
    private static final String PACKAGE = ValidationFrameworkTest.class.getPackageName() + ".";

    private static byte[] walkSample;
    private static byte[] pair;
    private static byte[] moduleInfo;

    @BeforeClass
    public void compileTheClassFiles() throws Exception {
        walkSample = ClassFileFixtures.compile("WalkSample", WALK_SAMPLE, "--release", "17", "-g", "-parameters");
        pair = ClassFileFixtures.compile("Pair", PAIR, "--release", "17");
        Path classes = ClassFileFixtures.compileDirectory(MODULE, "--release", "9");
        moduleInfo = Files.readAllBytes(classes.resolve("module-info.class"));
    }

    @Test
    public void testAViolationNamesItsRuleLevelMessageAndLocation() throws Exception {
        Class<?> violation = type("Violation");
        Assert.assertTrue(violation.isRecord(), "a violation is a record");
        Assert.assertEquals(components(violation), List.of("ruleId", "severity", "message", "location"));
        Class<?> severity = type("Violation$Severity");
        Assert.assertTrue(severity.isEnum(), "the level is an enum");
        Assert.assertEquals(Arrays.toString(severity.getEnumConstants()), "[ERROR, WARNING]", "the two levels of the plan");
        Object[] levels = severity.getEnumConstants();
        Object reported = violation.getConstructor(String.class, severity, String.class, String.class)
                .newInstance("V-01", levels[1], "message", "class");
        Assert.assertEquals(of(reported, "ruleId"), "V-01");
        Assert.assertEquals(String.valueOf(of(reported, "severity")), "WARNING");
        Assert.assertEquals(of(reported, "message"), "message");
        Assert.assertEquals(of(reported, "location"), "class");
        Assert.assertEquals(reported.toString(), "Violation[ruleId=V-01, severity=WARNING, message=message, location=class]");
        Assert.assertTrue(validate(newValidator(), ClassFileFixtures.load(walkSample)).isEmpty(), "a validator without rules reports nothing");
    }

    @Test
    public void testTheWalkVisitsTheWholeClassFile() throws Exception {
        Recording recording = new Recording(null);
        ClassFile classFile = ClassFileFixtures.load(walkSample);
        Assert.assertTrue(validate(newValidator(recording.proxy()), classFile).isEmpty());
        List<String> trace = recording.trace;

        Assert.assertEquals(trace.get(0), "checkClassFile @ class", "the walk starts with the class file");
        List<ConstantPoolItem> pool = classFile.getConstantPoolList();
        int constants = 0;
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) != null) {
                Assert.assertTrue(trace.contains("checkConstantPoolEntry @ constant_pool #" + (i + 1)), "constant_pool #" + (i + 1));
                constants++;
            }
        }
        Assert.assertEquals(count(trace, "checkConstantPoolEntry @"), constants, "every constant once");

        Assert.assertTrue(trace.contains("checkField @ field #1 «LIMIT»"), "field #1 «LIMIT»: " + trace);
        Assert.assertTrue(trace.contains("checkField @ field #4 «value»"), "field #4 «value»");
        Assert.assertEquals(count(trace, "checkField @"), classFile.getFieldList().size(), "every field once");
        Assert.assertTrue(trace.contains("checkAttributes FIELD @ field #1 «LIMIT»"), "the attribute list of a field");
        Assert.assertTrue(trace.contains("checkAttribute FIELD @ field #1 «LIMIT» / attribute «ConstantValue»"));

        String task = "method #" + (indexOfMethod(classFile, "task") + 1) + " «task» ()";
        Assert.assertTrue(trace.contains("checkMethod @ " + task), task);
        Assert.assertEquals(count(trace, "checkMethod @"), classFile.getMethodList().size(), "every method once");
        Assert.assertTrue(trace.contains("checkAttributes METHOD @ " + task), "the attribute list of a method");
        Assert.assertTrue(trace.contains("checkAttribute METHOD @ " + task + " / attribute «Code»"), "Code in the list of the method");
        Assert.assertFalse(trace.contains("checkAttribute METHOD @ " + task + " / attribute «MethodParameters»"),
                "javac writes no MethodParameters for a method without parameters: " + trace);
        String constructor = "method #" + (indexOfMethod(classFile, "<init>") + 1) + " «<init>» (Ljava/lang/Object;)";
        Assert.assertTrue(trace.contains("checkMethod @ " + constructor), constructor);
        Assert.assertTrue(trace.contains("checkAttribute METHOD @ " + constructor + " / attribute «MethodParameters»"));
        Assert.assertTrue(trace.contains("checkAttributes CODE @ " + task + " / attribute «Code»"), "the attribute list of Code");
        Assert.assertTrue(trace.contains("checkAttribute CODE @ " + task + " / attribute «Code» / attribute «LineNumberTable»"),
                "an attribute of Code, addressed through the method and the Code attribute: " + trace);
        Assert.assertEquals(count(trace, "checkOperation @ " + task + " / attribute «Code» / code["),
                instructions(classFile, indexOfMethod(classFile, "task")), "every instruction of the method");
        Assert.assertTrue(trace.contains("checkOperation @ " + task + " / attribute «Code» / code[0]"),
                "addressed by the offset of its opcode in code[]");

        for (String name : List.of("Signature", "SourceFile", "Deprecated", "NestMembers", "BootstrapMethods", "InnerClasses")) {
            Assert.assertTrue(trace.contains("checkAttribute CLASS_FILE @ class / attribute «" + name + "»"), "class attribute " + name);
        }
        Assert.assertTrue(trace.contains("checkAttributes CLASS_FILE @ class"), "the attribute list of the class file");
        Assert.assertEquals(count(trace, "checkBootstrapMethod @ class / attribute «BootstrapMethods» / bootstrap_methods["),
                bootstrapMethods(classFile), "the table of BootstrapMethods");
        Assert.assertTrue(trace.contains("checkInnerClass @ class / attribute «InnerClasses» / classes[0]"));
        Assert.assertEquals(count(trace, "checkInnerClass @ class / attribute «InnerClasses» / classes["),
                innerClasses(classFile), "the table of InnerClasses");
        Assert.assertEquals(count(trace, "checkRecordComponent @"), 0);
        Assert.assertEquals(count(trace, "checkRequires @"), 0);
    }

    @Test
    public void testTheAttributesOfTheRecordComponentsAreWalked() throws Exception {
        // RecordComponentInfo does not implement HasAttributeList: the walk reaches the
        // attributes of a component through the Record attribute (the JVM specification, section 4.7.30)
        Recording recording = new Recording(null);
        validate(newValidator(recording.proxy()), ClassFileFixtures.load(pair));
        List<String> trace = recording.trace;
        Assert.assertTrue(trace.contains("checkAttribute CLASS_FILE @ class / attribute «Record»"), "the Record attribute: " + trace);
        Assert.assertTrue(trace.contains("checkRecordComponent @ class / attribute «Record» / component[0] «first»"));
        Assert.assertTrue(trace.contains("checkRecordComponent @ class / attribute «Record» / component[1] «second»"));
        Assert.assertTrue(trace.contains("checkAttributes RECORD_COMPONENT @ class / attribute «Record» / component[0] «first»"));
        Assert.assertTrue(trace.contains(
                "checkAttribute RECORD_COMPONENT @ class / attribute «Record» / component[0] «first» / attribute «Signature»"),
                "the Signature attribute of a generic record component: " + trace);
        Assert.assertEquals(count(trace, "checkRecordComponent @"), 2);
        Assert.assertEquals(count(trace, "checkField @"), 2, "the components of a record are fields of the class too");
        Assert.assertTrue(trace.contains("checkField @ field #1 «first»"), trace.toString());
    }

    @Test
    public void testTheDirectivesOfAModuleAreWalked() throws Exception {
        Recording recording = new Recording(null);
        validate(newValidator(recording.proxy()), ClassFileFixtures.load(moduleInfo));
        List<String> trace = recording.trace;
        Assert.assertTrue(trace.contains("checkRequires @ class / attribute «Module» / requires[0]"), "requires: " + trace);
        Assert.assertTrue(trace.contains("checkExports @ class / attribute «Module» / exports[0]"), "exports: " + trace);
        Assert.assertTrue(trace.contains("checkOpens @ class / attribute «Module» / opens[0]"), "opens: " + trace);
        Assert.assertTrue(trace.contains("checkProvides @ class / attribute «Module» / provides[0]"), "provides: " + trace);
        Assert.assertTrue(trace.contains("checkAttribute CLASS_FILE @ class / attribute «SourceFile»"), trace.toString());
        Assert.assertEquals(count(trace, "checkMethod @"), 0, "a module declaration has no methods");
    }

    @Test
    public void testEveryItemIsVisitedOnceInAStableOrder() throws Exception {
        for (byte[] classFile : new byte[][]{walkSample, pair, moduleInfo}) {
            Recording recording = new Recording(null);
            validate(newValidator(recording.proxy()), ClassFileFixtures.load(classFile));
            List<String> trace = recording.trace;
            Assert.assertEquals(duplicates(trace), List.of(), "no item twice: " + duplicates(trace));
            Assert.assertEquals(count(trace, "checkClassFile @ class"), 1, "the class file once");
            Assert.assertEquals(trace.get(0), "checkClassFile @ class");
            int firstMember = -1;
            int lastMethod = -1;
            for (int i = 0; i < trace.size(); i++) {
                if (trace.get(i).startsWith("checkField @") || trace.get(i).startsWith("checkMethod @")) {
                    if (firstMember < 0) {
                        firstMember = i;
                    }
                }
                if (trace.get(i).startsWith("checkMethod @")) {
                    lastMethod = i;
                }
            }
            Assert.assertTrue(firstMember < 0 || trace.indexOf("checkConstantPoolEntry @ constant_pool #1") < firstMember,
                    "the constants come before the members");
            Assert.assertTrue(lastMethod < 0 || lastMethod < first(trace, "checkAttribute CLASS_FILE @ class"),
                    "the methods come before the attributes of the class file: last method at " + lastMethod + ", first class attribute at "
                            + first(trace, "checkAttribute CLASS_FILE @ class") + " in " + trace);
        }
        // the same file gives the same violations in the same order
        Recording recording = new Recording(null);
        recording.reportOn = "checkConstantPoolEntry";
        Object validator = newValidator(recording.proxy());
        ClassFile classFile = ClassFileFixtures.load(walkSample);
        Assert.assertEquals(describe(validate(validator, classFile)), describe(validate(validator, classFile)));
        Assert.assertEquals(validate(validator, classFile).size(), constants(classFile), "one report per constant");
    }

    @Test
    public void testTheConstantPoolIsReachableThroughSafeAccessors() throws Exception {
        Recording recording = new Recording(null);
        ClassFile loaded = ClassFileFixtures.load(walkSample);
        validate(newValidator(recording.proxy()), loaded);
        Object context = recording.context;
        List<ConstantPoolItem> pool = loaded.getConstantPoolList();
        Assert.assertEquals(call(context, "constantPoolSize"), pool.size());

        int utf8 = indexOf(loaded, Utf8Info.class);
        int classEntry = indexOfClass(loaded, "WalkSample");
        int longEntry = indexOf(loaded, LongInfo.class);
        Assert.assertTrue(utf8 > 0 && classEntry > 0 && longEntry > 0, "the sample has all three kinds");
        Assert.assertSame(call(context, "poolEntry", utf8), pool.get(utf8 - 1));
        Assert.assertNull(call(context, "poolEntry", 0), "index 0 is no constant");
        Assert.assertNull(call(context, "poolEntry", -1));
        Assert.assertNull(call(context, "poolEntry", pool.size() + 1), "past the end");
        Assert.assertNull(call(context, "poolEntry", 0x10000 + utf8), "a u2 is never that large");
        Assert.assertNull(call(context, "poolEntry", longEntry + 1), "the second position of a CONSTANT_Long_info is a placeholder");
        Assert.assertSame(call(context, "poolEntry", longEntry + 2), pool.get(longEntry + 1));

        // the index of a u2 that the model keeps in a short: negative from 32768 on
        Assert.assertSame(call(context, "poolEntry", types(short.class), (short) utf8), pool.get(utf8 - 1));
        Assert.assertSame(call(context, "poolEntry", types(short.class), (short) (utf8 - 0x10000)), pool.get(utf8 - 1),
                "the short that stands for a u2 of 32768 or more");
        Assert.assertSame(call(context, "poolEntry", types(Short.class), (short) utf8), pool.get(utf8 - 1));
        Assert.assertNull(call(context, "poolEntry", types(Short.class), (Object) null), "a hand-built model may have no index at all");
        Assert.assertNull(call(context, "poolEntry", types(short.class), (short) 0), "a short of 0 is index 0, not 65536");

        Assert.assertEquals(call(context, "utf8", utf8), pool.get(utf8 - 1).toString());
        Assert.assertEquals(call(context, "utf8", types(short.class), (short) (utf8 - 0x10000)), pool.get(utf8 - 1).toString());
        Assert.assertEquals(call(context, "utf8", types(Short.class), (short) utf8), pool.get(utf8 - 1).toString());
        Assert.assertNull(call(context, "utf8", types(Short.class), (Object) null));
        Assert.assertNull(call(context, "utf8", classEntry), "a CONSTANT_Class_info is no UTF-8 constant");
        Assert.assertNull(call(context, "utf8", 0));
        Assert.assertNull(call(context, "utf8", pool.size() + 1));
        Assert.assertEquals(call(context, "className", classEntry), "WalkSample", "through CONSTANT_Class_info to its name");
        Assert.assertEquals(call(context, "className", types(short.class), (short) (classEntry - 0x10000)), "WalkSample");
        Assert.assertEquals(call(context, "className", types(Short.class), (short) classEntry), "WalkSample");
        Assert.assertNull(call(context, "className", types(Short.class), (Object) null));
        Assert.assertNull(call(context, "className", utf8), "a UTF-8 constant is no class");
        Assert.assertNull(call(context, "moduleName", classEntry), "no module here");
        Assert.assertNull(call(context, "moduleName", types(short.class), (short) classEntry));
        Assert.assertNull(call(context, "packageName", classEntry), "no package here");
        Assert.assertNull(call(context, "packageName", types(Short.class), (short) classEntry));
    }

    @Test
    public void testModuleAndPackageNamesAreResolvedThroughThePool() throws Exception {
        Recording recording = new Recording(null);
        ClassFile loaded = ClassFileFixtures.load(moduleInfo);
        validate(newValidator(recording.proxy()), loaded);
        Object context = recording.context;
        int module = indexOf(loaded, ModuleInfo.class);
        int pkg = indexOf(loaded, PackageInfo.class);
        Assert.assertTrue(module > 0 && pkg > 0, "a module-info has CONSTANT_Module_info and CONSTANT_Package_info entries");
        List<ConstantPoolItem> pool = loaded.getConstantPoolList();
        String moduleName = pool.get(((ModuleInfo) pool.get(module - 1)).getNameIndex() - 1).toString();
        String packageName = pool.get(((PackageInfo) pool.get(pkg - 1)).getNameIndex() - 1).toString();
        Assert.assertEquals(call(context, "moduleName", module), moduleName);
        Assert.assertEquals(call(context, "moduleName", types(short.class), (short) (module - 0x10000)), moduleName);
        Assert.assertEquals(call(context, "moduleName", types(Short.class), (short) module), moduleName);
        Assert.assertNull(call(context, "moduleName", pkg), "a CONSTANT_Package_info is no module");
        Assert.assertEquals(call(context, "packageName", pkg), packageName);
        Assert.assertEquals(call(context, "packageName", types(short.class), (short) (pkg - 0x10000)), packageName);
        Assert.assertEquals(call(context, "packageName", types(Short.class), (short) pkg), packageName);
        Assert.assertNull(call(context, "packageName", module), "a CONSTANT_Module_info is no package");
        Assert.assertEquals(call(context, "classFlags"), 0x8000, "a module declaration carries ACC_MODULE");
    }

    @Test
    public void testNamesAndFlagsAreReadSafely() throws Exception {
        Recording recording = new Recording(null);
        ClassFile loaded = ClassFileFixtures.load(walkSample);
        validate(newValidator(recording.proxy()), loaded);
        Object context = recording.context;
        Field limit = loaded.getFieldList().get(0);
        Method task = loaded.getMethodList().get(indexOfMethod(loaded, "task"));
        Assert.assertEquals(call(context, "fieldName", limit), "LIMIT");
        Assert.assertEquals(call(context, "fieldDescriptor", limit), "I");
        Assert.assertEquals(call(context, "fieldFlags", limit), 0x0019, "public static final");
        Assert.assertEquals(call(context, "methodName", task), "task", "the name as it is in the file, not the derived one");
        Assert.assertEquals(call(context, "methodDescriptor", task), "()Ljava/lang/Runnable;");
        Assert.assertEquals(call(context, "methodFlags", task), 0x0001, "public");
        Assert.assertEquals(call(context, "classFlags"), loaded.getAccessFlag().intValue() & 0xFFFF);
        Assert.assertEquals(call(context, "attributeName", types(Attribute.class), attributeNamed(loaded, "SourceFile")), "SourceFile");

        // a hand-built model: a name that leads nowhere is null, absent flags are 0
        Field broken = new Field();
        Assert.assertNull(call(context, "fieldName", broken), "no index");
        broken.setNameIndex((short) 0);
        Assert.assertNull(call(context, "fieldName", broken), "index 0");
        broken.setNameIndex((short) -300);
        Assert.assertNull(call(context, "fieldName", broken), "an index past the end of the pool");
        broken.setNameIndex(limit.getNameIndex());
        broken.setConstantPoolList(null);
        Assert.assertEquals(call(context, "fieldName", broken), "LIMIT", "the names are resolved through the constant pool of the file");
        Assert.assertEquals(call(context, "fieldFlags", broken), 0, "no flags");
        Assert.assertEquals(call(context, "fieldFlags", types(Field.class), (Object) null), 0, "no field");
        Assert.assertEquals(call(context, "methodFlags", types(Method.class), (Object) null), 0, "no method");
        Assert.assertNull(call(context, "methodName", types(Method.class), (Object) null));
        Method method = new Method();
        method.setNameIndex((short) -1);
        Assert.assertNull(call(context, "methodName", method));
        Assert.assertNull(call(context, "methodDescriptor", method), "a null index");
        Attribute unnamed = new Attribute();
        Assert.assertEquals(call(context, "attributeName", unnamed), "#0", "an attribute without a constant pool is named by its index");
        unnamed.setAttributeNameIndex((short) -1);
        Assert.assertEquals(call(context, "attributeName", unnamed), "#65535");
        Utf8Info empty = new Utf8Info();
        unnamed.setAttributeNameIndex((short) 1);
        unnamed.setConstantPoolList(List.of(empty));
        Assert.assertEquals(call(context, "attributeName", unnamed), "#1", "a UTF-8 constant without bytes");
    }

    @Test
    public void testTheAddressesOfTheItems() throws Exception {
        Recording recording = new Recording(null);
        ClassFile loaded = ClassFileFixtures.load(walkSample);
        validate(newValidator(recording.proxy()), loaded);
        Object context = recording.context;
        Field limit = loaded.getFieldList().get(0);
        Method task = loaded.getMethodList().get(indexOfMethod(loaded, "task"));
        Attribute sourceFile = attributeNamed(loaded, "SourceFile");
        Assert.assertEquals(call(context, "classLocation"), "class");
        Assert.assertEquals(call(context, "constantPoolLocation", 17), "constant_pool #17");
        Assert.assertEquals(call(context, "fieldLocation", 2, limit), "field #2 «LIMIT»");
        Assert.assertEquals(call(context, "methodLocation", 3, task), "method #3 «task» ()");
        Assert.assertEquals(call(context, "methodLocation", indexOfMethod(loaded, "pick") + 1,
                loaded.getMethodList().get(indexOfMethod(loaded, "pick"))),
                "method #" + (indexOfMethod(loaded, "pick") + 1) + " «pick» (Ljava/lang/String;)", "the argument types of the descriptor");
        Assert.assertEquals(call(context, "methodLocation", types(int.class, Method.class), 1, named(loaded, "(Ljava/lang/String;)I")),
                "method #1 «WalkSample» (Ljava/lang/String;)", "a hand-built method, addressed the same way");
        Assert.assertEquals(call(context, "attributeLocation", types(String.class, Attribute.class), "class", sourceFile), "class / attribute «SourceFile»");
        Assert.assertEquals(call(context, "attributeLocation", types(String.class, Attribute.class), "method #3 «task» ()", sourceFile),
                "method #3 «task» () / attribute «SourceFile»");
        Assert.assertEquals(call(context, "rowLocation", types(String.class, String.class, int.class), "class / attribute «InnerClasses»", "classes", 2),
                "class / attribute «InnerClasses» / classes[2]");
        Assert.assertEquals(call(context, "instructionLocation", "method #3 «foo» (I) / attribute «Code»", 57),
                "method #3 «foo» (I) / attribute «Code» / code[57]", "the offset of the opcode in code[]");
        Assert.assertEquals(call(context, "fieldLocation", types(int.class, Field.class), 2, null), "field #2", "a field without a name");
        Assert.assertEquals(call(context, "methodLocation", types(int.class, Method.class), 3, null), "method #3");
        Method named = new Method();
        named.setNameIndex((short) indexOfConstant(loaded, "WalkSample"));
        Assert.assertEquals(call(context, "methodLocation", 1, named), "method #1 «WalkSample»", "a name without a descriptor");
        Field generic = new Field();
        generic.setNameIndex(limit.getNameIndex());
        generic.setDescriptorIndex(null);
        Assert.assertEquals(call(context, "fieldLocation", 1, generic), "field #1 «LIMIT»");
    }

    @Test
    public void testARuleReportsThroughTheContext() throws Exception {
        Recording recording = new Recording(null);
        recording.reportOn = "checkField";
        List<?> violations = validate(newValidator(recording.proxy()), ClassFileFixtures.load(walkSample));
        Assert.assertEquals(violations.size(), 4, "one violation per field: " + describe(violations));
        Assert.assertEquals(of(violations.get(0), "ruleId"), "T-00");
        Assert.assertEquals(String.valueOf(of(violations.get(0), "severity")), "ERROR", "the level of the rule");
        Assert.assertEquals(of(violations.get(0), "message"), "T-00 at field #1 «LIMIT»");
        Assert.assertEquals(of(violations.get(0), "location"), "field #1 «LIMIT»");
        Assert.assertEquals(of(violations.get(3), "location"), "field #4 «value»");

        recording = new Recording(null);
        recording.reportOn = "checkBootstrapMethod";
        recording.level = "WARNING";
        violations = validate(newValidator(recording.proxy()), ClassFileFixtures.load(walkSample));
        Assert.assertEquals(violations.size(), 1, "the rule names its level: " + describe(violations));
        Assert.assertEquals(String.valueOf(of(violations.get(0), "severity")), "WARNING");
        Assert.assertEquals(of(violations.get(0), "location"), "class / attribute «BootstrapMethods» / bootstrap_methods[0]");
    }

    @Test
    public void testTheValidatorKeepsTheRulesItWasBuiltFrom() throws Exception {
        Recording first = new Recording(null);
        Recording second = new Recording(null);
        Object validator = newValidator(first.proxy(), second.proxy());
        Assert.assertEquals(call(validator, "rules"), List.of(first.proxy(), second.proxy()), "in the given order");
        try {
            ((List<?>) call(validator, "rules")).clear();
            Assert.fail("the rules of a validator can not be changed under it");
        } catch (UnsupportedOperationException e) {
            // immutable
        }
        validate(validator, ClassFileFixtures.load(pair));
        Assert.assertFalse(first.trace.isEmpty());
        Assert.assertEquals(second.trace, first.trace, "every rule sees every item");
    }

    @Test
    public void testTheValidatorDoesNotThrowOnAMalformedModel() throws Exception {
        Recording recording = new Recording(null);
        Object validator = newValidator(recording.proxy());

        // the bare model: no flags, no constants, no members, no attributes
        Assert.assertEquals(validate(validator, new ClassFile()), List.of());
        Assert.assertEquals(recording.trace, List.of("checkClassFile @ class"), "the class file itself is still visited");

        // a model full of holes: null elements, indexes that lead nowhere, absent lists
        recording = new Recording(null);
        validator = newValidator(recording.proxy());
        ClassFile broken = new ClassFile();
        broken.setAccessFlag(null);
        ClassInfo nameless = new ClassInfo();
        nameless.setNameIndex((short) 99);
        List<ConstantPoolItem> pool = new ArrayList<ConstantPoolItem>(Arrays.asList(null, utf8("value"), null, nameless,
                utf8("Module"), utf8("InnerClasses"), utf8("Record"), utf8("BootstrapMethods"), utf8("SourceFile"), utf8("Code"),
                new ConstantPoolItem()));
        broken.setConstantPoolList(pool);

        Field noName = new Field();
        noName.setNameIndex(null);
        Field badName = new Field();
        badName.setNameIndex((short) 40000);
        CodeAttribute code = new CodeAttribute();
        code.setAttributeNameIndex((short) 10);
        code.setAttributeList(List.of());
        code.setExceptionTableList(null);
        SourceFileAttribute sourceFile = new SourceFileAttribute();
        sourceFile.setAttributeNameIndex((short) 9);
        badName.setAttributeList(new ArrayList<Attribute>(Arrays.asList(sourceFile, null, code)));
        broken.setFieldList(new ArrayList<Field>(Arrays.asList(null, noName, badName)));

        Method method = new Method();
        method.setNameIndex((short) -1);
        method.setDescriptorIndex(null);
        method.setAttributeList(null);
        broken.setMethodList(Arrays.asList(method, null));

        ModuleAttribute module = new ModuleAttribute();
        module.setAttributeNameIndex((short) 5);
        module.setRequires(new ArrayList<Requires>(Arrays.asList(null, new Requires())));
        module.setExports(null);
        module.setOpens(Arrays.asList(null, new Opens()));
        module.setProvides(Arrays.asList(new Provides(), null));
        InnerClassesAttribute innerClasses = new InnerClassesAttribute();
        innerClasses.setAttributeNameIndex((short) 6);
        innerClasses.setInnerClassList(Arrays.asList(null, new InnerClass()));
        RecordComponentInfo component = new RecordComponentInfo();
        component.setNameIndex((short) 2);
        component.setAttributes(new ArrayList<Attribute>(Arrays.asList(null, new SignatureAttribute())));
        RecordComponentInfo anonymous = new RecordComponentInfo();
        anonymous.setAttributes(null);
        RecordAttribute record = new RecordAttribute();
        record.setAttributeNameIndex((short) 7);
        record.setComponents(Arrays.asList(null, component, anonymous));
        BootstrapMethodsAttribute bootstrapMethods = new BootstrapMethodsAttribute();
        bootstrapMethods.setAttributeNameIndex((short) 8);
        bootstrapMethods.setBootstrapMethods(Arrays.asList(new BootstrapMethod(), null));
        broken.setAttributeList(new ArrayList<Attribute>(
                Arrays.asList(null, new Attribute(), module, innerClasses, record, bootstrapMethods)));

        List<?> violations = validate(validator, broken);
        Assert.assertEquals(violations, List.of(), "a rule that reports nothing makes no violation: " + describe(violations));
        List<String> trace = recording.trace;
        Assert.assertEquals(duplicates(trace), List.of(), "no item twice: " + duplicates(trace));
        Assert.assertEquals(count(trace, "checkConstantPoolEntry @"), 9, "the constants that are there: " + trace);
        Assert.assertTrue(trace.contains("checkConstantPoolEntry @ constant_pool #2") && trace.contains("checkConstantPoolEntry @ constant_pool #11"));
        Assert.assertEquals(count(trace, "checkField @"), 2);
        Assert.assertTrue(trace.contains("checkField @ field #2"), "a field without a name: " + trace);
        Assert.assertTrue(trace.contains("checkField @ field #3"));
        Assert.assertTrue(trace.contains("checkAttribute FIELD @ field #3 / attribute «SourceFile»"));
        Assert.assertTrue(trace.contains("checkAttribute FIELD @ field #3 / attribute «Code»"));
        Assert.assertTrue(trace.contains("checkAttributes CODE @ field #3 / attribute «Code»"), "an empty list is still a list: " + trace);
        Assert.assertEquals(count(trace, "checkMethod @"), 1);
        Assert.assertTrue(trace.contains("checkMethod @ method #1"), "a method whose name index leads nowhere: " + trace);
        for (String name : List.of("Module", "InnerClasses", "Record", "BootstrapMethods")) {
            Assert.assertTrue(trace.contains("checkAttribute CLASS_FILE @ class / attribute «" + name + "»"), name);
        }
        Assert.assertTrue(trace.contains("checkAttribute CLASS_FILE @ class / attribute «#0»"), "an attribute without a name");
        Assert.assertTrue(trace.contains("checkRequires @ class / attribute «Module» / requires[1]"), "null rows are skipped: " + trace);
        Assert.assertEquals(count(trace, "checkExports @"), 0, "no exports table at all");
        Assert.assertEquals(count(trace, "checkOpens @"), 1);
        Assert.assertEquals(count(trace, "checkProvides @"), 1);
        Assert.assertEquals(count(trace, "checkInnerClass @"), 1);
        Assert.assertEquals(count(trace, "checkBootstrapMethod @"), 1);
        Assert.assertTrue(trace.contains("checkRecordComponent @ class / attribute «Record» / component[1] «value»"), "a component: " + trace);
        Assert.assertTrue(trace.contains("checkRecordComponent @ class / attribute «Record» / component[2]"), "a component without a name");
        Assert.assertEquals(count(trace, "checkAttribute RECORD_COMPONENT @"), 1, "the one attribute of the one component with a list: " + trace);
        Assert.assertEquals(count(trace, "checkOperation @"), 0, "a Code attribute without instructions");
    }

    @Test
    public void testARuleThatFailsIsReportedAndTheWalkGoesOn() throws Exception {
        Recording failing = new Recording("checkField");
        Recording sound = new Recording(null);
        Object validator = newValidator(failing.proxy(), sound.proxy());
        ClassFile classFile = ClassFileFixtures.load(walkSample);
        List<?> violations = validate(validator, classFile);
        Assert.assertEquals(violations.size(), classFile.getFieldList().size(), "one report per item the rule failed on: " + describe(violations));
        Assert.assertEquals(of(violations.get(0), "ruleId"), "V-INT", "the report of a failed rule has an id of its own, not the id of the rule");
        Assert.assertEquals(String.valueOf(of(violations.get(0), "severity")), "ERROR");
        String message = (String) of(violations.get(0), "message");
        Assert.assertTrue(message.contains("T-00") && message.contains("field #1 «LIMIT»") && message.contains("IllegalStateException")
                && message.contains("boom"), "the message names the rule, the item and the failure: " + message);
        Assert.assertEquals(of(violations.get(0), "location"), "field #1 «LIMIT»");
        Assert.assertEquals(sound.trace, failing.trace, "the other rule loses nothing, the failing rule goes on after its failure");
    }

    @Test
    public void testAWalkThatFailsIsReported() throws Exception {
        Recording recording = new Recording(null);
        ClassFile broken = new ClassFile();
        broken.setFieldList(new AbstractList<Field>() {
            @Override
            public Field get(int index) {
                throw new IllegalStateException("a list that is not a list");
            }

            @Override
            public int size() {
                throw new IllegalStateException("a list that is not a list");
            }
        });
        List<?> violations = validate(newValidator(recording.proxy()), broken);
        Assert.assertEquals(violations.size(), 1, describe(violations));
        Assert.assertEquals(of(violations.get(0), "ruleId"), "V-INT");
        Assert.assertEquals(of(violations.get(0), "location"), "class", "the walk failed as a whole");
        Assert.assertTrue(((String) of(violations.get(0), "message")).contains("a list that is not a list"));
        Assert.assertEquals(recording.trace, List.of("checkClassFile @ class"), "what was visited before the failure stands");
    }

    @Test
    public void testANullClassFileIsRejected() throws Exception {
        try {
            validate(newValidator(), null);
            Assert.fail("there is nothing to validate");
        } catch (InvocationTargetException e) {
            Assert.assertTrue(e.getCause() instanceof NullPointerException, String.valueOf(e.getCause()));
        }
    }

    /** A rule that records every call of a hook and may report or fail on one of them. */
    private static final class Recording implements InvocationHandler {
        final List<String> trace = new ArrayList<String>();
        final String failOn;
        final Object proxy;
        Object context;
        String reportOn;
        String level = "ERROR";

        Recording(String failOn) {
            this.failOn = failOn;
            this.proxy = Proxy.newProxyInstance(ValidationFrameworkTest.class.getClassLoader(), new Class<?>[]{type("ValidationRule")}, this);
        }

        Object proxy() {
            return proxy;
        }

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
            String name = method.getName();
            if (name.equals("id")) {
                return "T-00";
            }
            if (name.equals("severity")) {
                for (Object constant : type("Violation$Severity").getEnumConstants()) {
                    if (constant.toString().equals(level)) {
                        return constant;
                    }
                }
            }
            if (name.equals("toString")) {
                return "T-00";
            }
            if (name.equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (name.equals("equals")) {
                return proxy == args[0];
            }
            context = args[args.length - 1];
            StringBuilder record = new StringBuilder(name);
            if (args[0] instanceof Enum) {
                record.append(' ').append(args[0]);
            }
            record.append(" @ ").append(args[args.length - 2]);
            trace.add(record.toString());
            if (name.equals(reportOn)) {
                try {
                    type("ValidationContext").getMethod("report", type("ValidationRule"), String.class, String.class)
                            .invoke(context, proxy, "T-00 at " + args[args.length - 2], args[args.length - 2]);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            if (name.equals(failOn)) {
                throw new IllegalStateException("boom");
            }
            return null;
        }
    }

    private static Class<?> type(String simpleName) {
        try {
            return Class.forName(PACKAGE + simpleName);
        } catch (ClassNotFoundException e) {
            Assert.fail("there is no " + PACKAGE + simpleName + ": no framework of a class file validator (plan task 3.3)");
            return null;
        }
    }

    private static List<String> components(Class<?> record) {
        List<String> names = new ArrayList<String>();
        for (RecordComponent component : record.getRecordComponents()) {
            names.add(component.getName());
        }
        return names;
    }

    private static Object newValidator(Object... rules) throws Exception {
        Object array = Array.newInstance(type("ValidationRule"), rules.length);
        System.arraycopy(rules, 0, array, 0, rules.length);
        return type("RuleBasedClassFileValidator").getConstructor(array.getClass()).newInstance(array);
    }

    private static List<?> validate(Object validator, ClassFile classFile) throws Exception {
        return (List<?>) type("ClassFileValidator").getMethod("validate", ClassFile.class).invoke(validator, classFile);
    }

    private static Object of(Object violation, String component) throws Exception {
        return type("Violation").getMethod(component).invoke(violation);
    }

    private static String describe(List<?> violations) throws Exception {
        List<String> lines = new ArrayList<String>();
        for (Object violation : violations) {
            lines.add(of(violation, "ruleId") + " " + of(violation, "severity") + " " + of(violation, "message") + " @ "
                    + of(violation, "location"));
        }
        return lines.toString();
    }

    /** The parameter types of a method under test, for an argument that is a primitive or null. */
    private static Class<?>[] types(Class<?>... types) {
        return types;
    }

    private static Object call(Object target, String method, Object... arguments) throws Exception {
        Class<?>[] types = new Class<?>[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            types[i] = arguments[i] == null ? null : arguments[i] instanceof Integer ? int.class : arguments[i].getClass();
        }
        return target.getClass().getMethod(method, types).invoke(target, arguments);
    }

    private static Object call(Object target, String method, Class<?>[] types, Object... arguments) throws Exception {
        return target.getClass().getMethod(method, types).invoke(target, arguments);
    }

    private static Utf8Info utf8(String value) {
        Utf8Info utf8 = new Utf8Info();
        utf8.setBytes(value.getBytes(StandardCharsets.ISO_8859_1));
        return utf8;
    }

    private static int first(List<String> trace, String prefix) {
        for (int i = 0; i < trace.size(); i++) {
            if (trace.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    private static int count(List<String> trace, String prefix) {
        int count = 0;
        for (String record : trace) {
            if (record.startsWith(prefix)) {
                count++;
            }
        }
        return count;
    }

    private static List<String> duplicates(List<String> trace) {
        Set<String> seen = new HashSet<String>();
        List<String> duplicates = new ArrayList<String>();
        for (String record : trace) {
            if (!seen.add(record)) {
                duplicates.add(record);
            }
        }
        return duplicates;
    }

    private static int indexOfMethod(ClassFile classFile, String name) {
        for (int i = 0; i < classFile.getMethodList().size(); i++) {
            Method method = classFile.getMethodList().get(i);
            if (method.getConstantPoolList().get(method.getNameIndex() - 1).toString().equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException("no method " + name);
    }

    private static int indexOf(ClassFile classFile, Class<? extends ConstantPoolItem> kind) {
        for (int i = 0; i < classFile.getConstantPoolList().size(); i++) {
            if (kind.isInstance(classFile.getConstantPoolList().get(i))) {
                return i + 1;
            }
        }
        return -1;
    }

    private static int indexOfClass(ClassFile classFile, String name) {
        List<ConstantPoolItem> pool = classFile.getConstantPoolList();
        for (int i = 0; i < pool.size(); i++) {
            if (pool.get(i) instanceof ClassInfo && pool.get(((ClassInfo) pool.get(i)).getNameIndex() - 1).toString().equals(name)) {
                return i + 1;
            }
        }
        return -1;
    }

    private static Method named(ClassFile classFile, String descriptor) {
        Method method = new Method();
        // the indexes point into the constant pool of the file, as the context resolves them
        method.setNameIndex((short) indexOfConstant(classFile, "WalkSample"));
        method.setDescriptorIndex((short) indexOfConstant(classFile, descriptor));
        return method;
    }

    private static int indexOfConstant(ClassFile classFile, String value) {
        for (int i = 0; i < classFile.getConstantPoolList().size(); i++) {
            ConstantPoolItem entry = classFile.getConstantPoolList().get(i);
            if (entry instanceof Utf8Info && entry.toString().equals(value)) {
                return i + 1;
            }
        }
        return -1;
    }

    private static Attribute attributeNamed(ClassFile classFile, String name) {
        for (Attribute attribute : classFile.getAttributeList()) {
            int index = attribute.getAttributeNameIndex() & 0xFFFF;
            if (attribute.getConstantPoolList().get(index - 1).toString().equals(name)) {
                return attribute;
            }
        }
        throw new IllegalArgumentException("no attribute " + name);
    }

    private static int constants(ClassFile classFile) {
        int count = 0;
        for (ConstantPoolItem entry : classFile.getConstantPoolList()) {
            if (entry != null) {
                count++;
            }
        }
        return count;
    }

    private static int instructions(ClassFile classFile, int methodIndex) {
        int count = 0;
        for (Attribute attribute : classFile.getMethodList().get(methodIndex).getAttributeList()) {
            if (attribute instanceof CodeAttribute) {
                count += ((CodeAttribute) attribute).getOperationList().getOperations().size();
            }
        }
        return count;
    }

    private static int bootstrapMethods(ClassFile classFile) {
        for (Attribute attribute : classFile.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute) {
                return ((BootstrapMethodsAttribute) attribute).getBootstrapMethods().size();
            }
        }
        return 0;
    }

    private static int innerClasses(ClassFile classFile) {
        for (Attribute attribute : classFile.getAttributeList()) {
            if (attribute instanceof InnerClassesAttribute) {
                return ((InnerClassesAttribute) attribute).getInnerClassList().size();
            }
        }
        return 0;
    }
}
