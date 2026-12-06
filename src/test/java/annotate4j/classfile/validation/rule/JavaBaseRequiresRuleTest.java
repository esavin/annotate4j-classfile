package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Rule V-13: unless the current module is {@code java.base}, exactly one entry of the
 * {@code requires} table must name {@code java.base}, and in a class file of version 54.0
 * or above that entry must not have the {@code ACC_STATIC_PHASE} flag set (JVMS 25,
 * section 4.7.25) — the dependence on {@code java.base} is mandatory at run time too.
 *
 * @author Eugene Savin
 */
public class JavaBaseRequiresRuleTest {

    private static final int ACC_STATIC_PHASE = 0x0040;

    /** {@code requires static java.base} compiles for release 9; javac of release 11 and above rejects it. */
    private static final Map<String, String> STATIC_BASE = Map.of(
            "module-info.java", ""
                    + "module staticbase {\n"
                    + "    requires static java.base;\n"
                    + "    requires java.logging;\n"
                    + "    exports p;\n"
                    + "}\n",
            "p/A.java", "package p;\npublic class A { }\n");

    private static final Map<String, String> MANDATED_BASE = Map.of(
            "module-info.java", ""
                    + "module plainbase {\n"
                    + "    requires java.base;\n"
                    + "    requires static java.logging;\n"
                    + "    exports p;\n"
                    + "}\n",
            "p/A.java", "package p;\npublic class A { }\n");

    private static byte[] staticBase;
    private static byte[] mandatedBase;

    @BeforeClass
    public void compileTheModules() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(STATIC_BASE, "--release", "9");
        staticBase = Files.readAllBytes(classes.resolve("module-info.class"));
        classes = ClassFileFixtures.compileDirectory(MANDATED_BASE);
        mandatedBase = Files.readAllBytes(classes.resolve("module-info.class"));
        Assert.assertEquals(ClassFileFixtures.load(staticBase).getMajorVersion(), 53, "release 9 is 53.0");
    }

    @Test
    public void testAFileBelow54DoesNotGetTheRule() throws Exception {
        // as compiled by javac of release 9: static java.base was allowed before 54.0
        Assert.assertEquals(violationsFor(staticBase), List.of(), "53.0");
        Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(staticBase, 53, 65535)), List.of());
    }

    @Test
    public void testAStaticPhaseDependenceOnJavaBaseIn54OrAboveIsAnError() throws Exception {
        int entry = indexOfBase(staticBase);
        for (int[] version : new int[][]{{54, 0}, {55, 0}, {61, 0}, {69, 0}, {69, 65535}}) {
            List<Violation> violations = violationsFor(ClassFileFixtures.withVersion(staticBase, version[0], version[1]));
            Assert.assertEquals(violations.size(), 1, version[0] + "." + version[1] + ": " + violations);
            Violation violation = violations.get(0);
            Assert.assertEquals(violation.ruleId(), "V-13");
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR);
            Assert.assertEquals(violation.location(), "class / attribute «Module» / requires[" + entry + "]",
                    "the entry of the requires table, by its position from 0");
            String message = violation.message();
            Assert.assertTrue(message.contains("java.base"), message);
            Assert.assertTrue(message.contains("ACC_STATIC_PHASE") && message.contains("0x0040"), message);
            Assert.assertTrue(message.contains("54.0") && message.contains(version[0] + "." + version[1]), message);
            Assert.assertTrue(message.contains("4.7.25"), "the section of the specification: " + message);
        }
    }

    @Test
    public void testADependenceOnJavaBaseWithoutStaticPhaseIsNoViolation() throws Exception {
        // what javac writes for every module: requires java.base, mandated
        for (int[] version : new int[][]{{53, 0}, {54, 0}, {55, 0}, {69, 0}, {69, 65535}}) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(mandatedBase, version[0], version[1])), List.of(),
                    version[0] + "." + version[1] + ": only the dependence on java.base is constrained, java.logging may be static");
        }
        ClassFile classFile = ClassFileFixtures.load(mandatedBase);
        Assert.assertEquals(module(classFile).getRequires().size(), 2);
        for (Requires requires : module(classFile).getRequires()) {
            String required = requiredModule(classFile, requires);
            Assert.assertEquals((requires.getRequiresFlags() & ACC_STATIC_PHASE) != 0, "java.logging".equals(required),
                    "java.logging is static, java.base is not: " + required + " " + requires.getRequiresFlags());
        }
    }

    @Test
    public void testTheModuleJavaBaseIsNotConstrained() throws Exception {
        // "Unless the current module is java.base": java.base requires nothing, and the rule keeps out of its file
        ClassFile classFile = ClassFileFixtures.load(ClassFileFixtures.withVersion(staticBase, 54, 0));
        ModuleAttribute module = module(classFile);
        Requires base = baseEntry(classFile);
        module.setModuleNameIndex(base.getRequiresIndex());       // the current module is now java.base ...
        Assert.assertEquals(violationsFor(classFile), List.of(), "... and its requires table is not its own to check");
        Assert.assertEquals(module.getRequires().size(), 2);
        base.setRequiresFlags((short) (base.getRequiresFlags() | ACC_STATIC_PHASE));   // the same entry again, the flag still set
        module.setModuleNameIndex((short) 0);
        Assert.assertEquals(violationsFor(classFile).size(), 1, "an unknown current module: the entry is checked all the same");
    }

    @Test
    public void testAnEntryThatCanNotBeResolvedIsSkipped() throws Exception {
        // the validity of the indexes is a rule of its own (appendix B of the plan): nothing to decide here
        ClassFile classFile = ClassFileFixtures.load(ClassFileFixtures.withVersion(staticBase, 54, 0));
        Requires base = baseEntry(classFile);
        base.setRequiresIndex((short) 0);
        Assert.assertEquals(violationsFor(classFile), List.of(), "index 0 names no module");
        base.setRequiresIndex((short) -300);
        Assert.assertEquals(violationsFor(classFile), List.of(), "an index past the end of the pool");
        base.setRequiresIndex((short) indexOfClass(classFile));
        Assert.assertEquals(violationsFor(classFile), List.of(), "an index that names a class, not a module");
    }

    @Test
    public void testAHandBuiltModule() throws Exception {
        ClassFile classFile = new ClassFile();
        classFile.setMajorVersion((short) 54);
        ClassFile loaded = ClassFileFixtures.load(staticBase);
        classFile.setConstantPoolList(loaded.getConstantPoolList());
        ModuleAttribute module = new ModuleAttribute();
        module.setRequires(List.of(baseEntry(loaded)));
        classFile.setAttributeList(List.of(module));
        List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-13");
        Assert.assertEquals(violations.size(), 1, String.valueOf(violations));
        Assert.assertEquals(violations.get(0).location(), "class / attribute «#0» / requires[0]", "an attribute without a name is addressed by its index");
    }

    private static int indexOfClass(ClassFile classFile) {
        for (int i = 0; i < classFile.getConstantPoolList().size(); i++) {
            if (classFile.getConstantPoolList().get(i) instanceof ClassInfo) {
                return i + 1;
            }
        }
        return -1;
    }

    private static ModuleAttribute module(ClassFile classFile) {
        for (Attribute attribute : classFile.getAttributeList()) {
            if (attribute instanceof ModuleAttribute) {
                return (ModuleAttribute) attribute;
            }
        }
        throw new IllegalArgumentException("no Module attribute in " + classFile.getAttributeList());
    }

    /** The name of the module an entry of a requires table names. */
    private static String requiredModule(ClassFile classFile, Requires requires) {
        ConstantPoolItem entry = classFile.getConstantPoolList().get(requires.getRequiresIndex() - 1);
        return entry instanceof ModuleInfo ? classFile.getConstantPoolList().get(((ModuleInfo) entry).getNameIndex() - 1).toString() : null;
    }

    /** The position of the entry of the requires table that names java.base. */
    private static int indexOfBase(ClassFile classFile) {
        ModuleAttribute module = module(classFile);
        for (int i = 0; i < module.getRequires().size(); i++) {
            if ("java.base".equals(requiredModule(classFile, module.getRequires().get(i)))) {
                return i;
            }
        }
        throw new IllegalArgumentException("no requires java.base in " + module.getRequires());
    }

    /** The entry of the requires table of the file that names java.base, with ACC_STATIC_PHASE set. */
    private static Requires baseEntry(ClassFile classFile) {
        Requires base = module(classFile).getRequires().get(indexOfBase(classFile));
        Assert.assertEquals(base.getRequiresFlags() & ACC_STATIC_PHASE, ACC_STATIC_PHASE, "ACC_STATIC_PHASE is set on java.base");
        return base;
    }

    private static int indexOfBase(byte[] classFile) throws Exception {
        return indexOfBase(ClassFileFixtures.load(classFile));
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-13");
    }

    private static List<Violation> violationsFor(ClassFile classFile) {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-13");
    }
}
