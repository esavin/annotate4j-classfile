package annotate4j.classfile.validation.rule;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.ClassFileFixtures.ClassFileBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.validation.Violation;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Rule V-14: a {@code CONSTANT_Module_info} or {@code CONSTANT_Package_info} structure is
 * permitted only in the constant pool of a class file that declares a module, that is,
 * whose {@code access_flags} have the {@code ACC_MODULE} flag set (JVMS 25, sections 4.4.11
 * and 4.4.12). In every other class file it is illegal. The rule holds in every version of
 * the file.
 *
 * @author Eugene Savin
 */
public class ModuleConstantRuleTest {

    private static final int ACC_MODULE = 0x8000;

    private static final Map<String, String> MODULE = Map.of(
            "module-info.java", ""
                    + "module constants {\n"
                    + "    requires java.base;\n"
                    + "    exports p;\n"
                    + "    opens q;\n"
                    + "}\n",
            "p/A.java", "package p;\npublic class A { }\n",
            "q/B.java", "package q;\npublic class B { }\n");

    private static byte[] moduleInfo;

    @BeforeClass
    public void compileTheModule() throws Exception {
        Path classes = ClassFileFixtures.compileDirectory(MODULE);
        moduleInfo = Files.readAllBytes(classes.resolve("module-info.class"));
        Assert.assertEquals(ClassFileFixtures.load(moduleInfo).getAccessFlag().intValue() & 0xFFFF, ACC_MODULE, "a module declaration carries ACC_MODULE and nothing else");
    }

    @Test
    public void testAModuleDeclarationMayHaveModuleAndPackageConstants() throws Exception {
        ClassFile classFile = ClassFileFixtures.load(moduleInfo);
        Assert.assertFalse(indexes(classFile, ModuleInfo.class).isEmpty(), "the module itself");
        Assert.assertTrue(indexes(classFile, PackageInfo.class).size() >= 2, "the packages p and q");
        Assert.assertEquals(violationsFor(moduleInfo), List.of(), "as compiled, 69.0");
        for (int[] version : new int[][]{{53, 0}, {54, 0}, {61, 0}, {69, 65535}}) {
            Assert.assertEquals(violationsFor(ClassFileFixtures.withVersion(moduleInfo, version[0], version[1])), List.of(),
                    version[0] + "." + version[1]);
        }
    }

    @Test
    public void testAClassFileWithoutTheModuleFlagMayNotHaveThem() throws Exception {
        // the module declaration with the ACC_MODULE flag cleared: a class file that still has the constants
        int offset = ClassFileFixtures.afterConstantPool(moduleInfo);
        Assert.assertEquals(ClassFileFixtures.u2(moduleInfo, offset), ACC_MODULE, "access_flags follows the constant pool");
        byte[] notAModule = ClassFileFixtures.withU2(moduleInfo, offset, 0);
        Assert.assertEquals(ClassFileFixtures.load(notAModule).getAccessFlag().intValue(), 0);

        ClassFile classFile = ClassFileFixtures.load(notAModule);
        List<Integer> expected = new ArrayList<Integer>(indexes(classFile, ModuleInfo.class));
        expected.addAll(indexes(classFile, PackageInfo.class));
        List<Violation> violations = violationsFor(notAModule);
        Assert.assertEquals(violations.size(), expected.size(), "one per CONSTANT_Module_info and CONSTANT_Package_info: " + violations);
        List<Integer> reported = new ArrayList<Integer>();
        List<String> sections = new ArrayList<String>();
        for (Violation violation : violations) {
            Assert.assertEquals(violation.ruleId(), "V-14");
            Assert.assertEquals(violation.severity(), Violation.Severity.ERROR, "in all other class files the structure is illegal");
            Assert.assertTrue(violation.location().startsWith("constant_pool #"), violation.location());
            reported.add(Integer.parseInt(violation.location().substring("constant_pool #".length())));
            String message = violation.message();
            Assert.assertTrue(message.contains("ACC_MODULE") && message.contains("0x8000"), message);
            Assert.assertTrue(message.contains("CONSTANT_Module_info") || message.contains("CONSTANT_Package_info"), message);
            sections.add(message.contains("CONSTANT_Module_info") ? "4.4.11" : "4.4.12");
        }
        Assert.assertEquals(reported, expected, "every module and package constant, at its index");
        Assert.assertEquals(sections.get(0), "4.4.11", "the first is the module itself: " + sections);
        Assert.assertTrue(sections.contains("4.4.12"), "the packages, with their own section: " + sections);
    }

    @Test
    public void testAHandBuiltClassFileWithAModuleConstant() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        int module = builder.module(builder.utf8("m"));
        int pkg = builder.packageEntry(builder.utf8("p"));
        for (int[] version : new int[][]{{45, 3}, {53, 0}, {69, 0}}) {
            List<Violation> violations = violationsFor(builder.build(version[0], version[1]));
            Assert.assertEquals(violations.stream().map(Violation::location).toList(),
                    List.of("constant_pool #" + module, "constant_pool #" + pkg), version[0] + "." + version[1] + ": " + violations);
            Assert.assertTrue(violations.get(0).message().contains("CONSTANT_Module_info"), violations.get(0).message());
            Assert.assertTrue(violations.get(1).message().contains("CONSTANT_Package_info"), violations.get(1).message());
        }
    }

    @Test
    public void testAClassFileWithTheModuleFlagSetMayHaveThem() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder().accessFlags(ACC_MODULE);
        builder.module(builder.utf8("m"));
        builder.packageEntry(builder.utf8("p"));
        for (int[] version : new int[][]{{45, 3}, {53, 0}, {69, 0}}) {
            Assert.assertEquals(violationsFor(builder.build(version[0], version[1])), List.of(), version[0] + "." + version[1]);
        }
    }

    @Test
    public void testAClassFileWithoutTheseConstantsIsNotReported() throws Exception {
        ClassFileBuilder builder = new ClassFileBuilder();
        builder.classEntry(builder.utf8("sample/Other"));
        builder.string(builder.utf8("s"));
        builder.methodHandle(1, 1);
        builder.methodType(1);
        builder.dynamic(17, 0, 1);
        builder.dynamic(18, 0, 1);
        Assert.assertEquals(violationsFor(builder.build(55, 0)), List.of(), "no module and no package constant, whatever the flags");
    }

    @Test
    public void testAHandBuiltModelWithoutFlags() throws Exception {
        // a model with no access_flags at all: 0, so no ACC_MODULE
        ClassFile classFile = new ClassFile();
        classFile.setConstantPoolList(List.of(new ModuleInfo(), new PackageInfo()));
        List<Violation> violations = ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-14");
        Assert.assertEquals(violations.stream().map(Violation::location).toList(), List.of("constant_pool #1", "constant_pool #2"));
    }

    private static List<Integer> indexes(ClassFile classFile, Class<? extends ConstantPoolItem> kind) {
        List<Integer> indexes = new ArrayList<Integer>();
        for (int i = 0; i < classFile.getConstantPoolList().size(); i++) {
            if (kind.isInstance(classFile.getConstantPoolList().get(i))) {
                indexes.add(i + 1);
            }
        }
        return indexes;
    }

    private static List<Violation> violationsFor(byte[] classFile) throws Exception {
        return ClassFileFixtures.ofRule(ClassFileFixtures.validate(classFile), "V-14");
    }
}
