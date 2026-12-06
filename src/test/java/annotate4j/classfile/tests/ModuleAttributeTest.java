package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.module.Provides;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code provides} of the {@code Module} attribute is a table: every entry is
 * {@code provides_index}, {@code provides_with_count} and {@code provides_with_index[]}
 * (JVMS 25, section 4.7.25). The model used to keep it as a list of indices —
 * {@code provides_count} {@code u2} values — which read past the real table and lost its
 * bytes when the file was written back.
 *
 * @author Eugene Savin
 */
public class ModuleAttributeTest {

    /**
     * Two {@code provides} directives, with three implementations and with one; a
     * {@code uses} directive precedes them in the source and in the attribute.
     */
    private static final String MODULE_INFO = ""
            + "module servicemodule {\n"
            + "    exports api;\n"
            + "    uses api.Service;\n"
            + "    provides api.Service with impl.A, impl.B, impl.C;\n"
            + "    provides api.Other with impl.D;\n"
            + "}\n";

    private static final String SERVICE = "package api;\npublic interface Service { }\n";

    private static final String OTHER = "package api;\npublic interface Other { }\n";

    private static final String IMPLEMENTATION = "package impl;\npublic class %s implements api.%s { }\n";

    private static byte[] moduleInfoBytes;

    @BeforeClass
    public void compileTheModule() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-module");
        Path classes = directory.resolve("classes");
        Path sources = directory.resolve("sources");
        Files.createDirectories(classes);
        Files.createDirectories(sources.resolve("api"));
        Files.createDirectories(sources.resolve("impl"));
        Files.writeString(sources.resolve("module-info.java"), MODULE_INFO);
        Files.writeString(sources.resolve("api/Service.java"), SERVICE);
        Files.writeString(sources.resolve("api/Other.java"), OTHER);
        String[] names = {"A", "B", "C", "D"};
        List<String> files = new ArrayList<String>();
        files.add(sources.resolve("module-info.java").toString());
        files.add(sources.resolve("api/Service.java").toString());
        files.add(sources.resolve("api/Other.java").toString());
        for (String name : names) {
            Path file = sources.resolve("impl/" + name + ".java");
            Files.writeString(file, String.format(IMPLEMENTATION, name, name.equals("D") ? "Other" : "Service"));
            files.add(file.toString());
        }
        List<String> arguments = new ArrayList<String>(List.of("-d", classes.toString()));
        arguments.addAll(files);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, arguments.toArray(new String[0]));
        Assert.assertEquals(result, 0, "the module must compile: " + err.toString("UTF-8"));
        moduleInfoBytes = Files.readAllBytes(classes.resolve("module-info.class"));
    }

    @Test
    public void testProvidesIsATable() throws Exception {
        ModuleAttribute module = module(load());
        List<?> provides = module.getProvides();
        Assert.assertEquals((int) module.getProvidesCount(), 2, "provides_count");
        Assert.assertEquals(provides.size(), 2);
        Assert.assertEquals(provides.get(0).getClass(), Provides.class,
                "an entry of provides is a table row (provides_index, provides_with_count, provides_with_index[]), not an index");
        Assert.assertEquals(provides.get(1).getClass(), Provides.class);
    }

    @Test
    public void testAServiceWithThreeImplementations() throws Exception {
        ClassFile classFile = load();
        Provides provides = provides(classFile, 0);
        Assert.assertEquals(classNames(classFile, new int[]{provides.getProvidesIndex()}), List.of("api/Service"),
                "provides_index");
        Assert.assertEquals((int) provides.getProvidesWithCount(), 3, "provides_with_count");
        Assert.assertEquals(provides.getProvidesWithIndex().size(), 3, "provides_with_index[]");
        Assert.assertEquals(classNames(classFile, provides.getProvidesWithIndex()), List.of("impl/A", "impl/B", "impl/C"),
                "provides_with_index[] in the order of the source");
    }

    @Test
    public void testAServiceWithOneImplementation() throws Exception {
        ClassFile classFile = load();
        Provides provides = provides(classFile, 1);
        Assert.assertEquals(classNames(classFile, new int[]{provides.getProvidesIndex()}), List.of("api/Other"),
                "provides_index");
        Assert.assertEquals((int) provides.getProvidesWithCount(), 1, "provides_with_count");
        Assert.assertEquals(provides.getProvidesWithIndex().size(), 1, "provides_with_index[]");
        Assert.assertEquals(classNames(classFile, provides.getProvidesWithIndex()), List.of("impl/D"));
    }

    @Test
    public void testUsesIsReadBeforeProvides() throws Exception {
        ClassFile classFile = load();
        ModuleAttribute module = module(classFile);
        Assert.assertEquals((int) module.getUsesCount(), 1, "uses_count");
        Assert.assertEquals(classNames(classFile, module.getUsesIndex()), List.of("api/Service"), "uses_index[]");
    }

    @Test
    public void testTheModuleInfoIsWrittenBackByteForByte() throws Exception {
        ClassFile classFile = load();
        Assert.assertNotNull(module(classFile));
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            Assert.assertEquals(out.toByteArray(), moduleInfoBytes,
                    "load followed by dump is the identity for the module-info.class");
        }
    }

    private static ClassFile load() throws Exception {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(moduleInfoBytes)).load();
    }

    private static ModuleAttribute module(ClassFile classFile) {
        for (Attribute attribute : classFile.getAttributeList()) {
            if (attribute instanceof ModuleAttribute) {
                return (ModuleAttribute) attribute;
            }
        }
        Assert.fail("module-info.class must have a Module attribute, got " + classFile.getAttributeList());
        return null;
    }

    /** The {@code i}'th row of the {@code provides} table. */
    private static Provides provides(ClassFile classFile, int index) {
        List<?> provides = module(classFile).getProvides();
        return (Provides) provides.get(index);
    }

    /** The internal names the class entries at the given (unsigned) pool indices stand for. */
    private static List<String> classNames(ClassFile classFile, List<Short> indices) {
        int[] unwrapped = new int[indices.size()];
        for (int i = 0; i < unwrapped.length; i++) {
            unwrapped[i] = indices.get(i);
        }
        return classNames(classFile, unwrapped);
    }

    private static List<String> classNames(ClassFile classFile, int[] indices) {
        List<String> names = new ArrayList<String>();
        for (int index : indices) {
            names.add(((ClassInfo) classFile.getConstantPoolList().get((index & 0xFFFF) - 1)).toString());
        }
        return names;
    }
}
