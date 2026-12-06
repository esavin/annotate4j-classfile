package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.MethodParametersAttribute;
import annotate4j.classfile.structure.attribute.Parameter;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.core.bin.exceptions.FieldReadException;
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
 * {@code parameters_count} of the {@code MethodParameters} attribute is a {@code u1} (JVMS 25,
 * section 4.7.24: a method descriptor is limited to 255 parameters). The model used to read it
 * as a {@code u2}, which shifted the stream by one byte and turned every class compiled with
 * {@code -parameters} into a read failure.
 *
 * @author Eugene Savin
 */
public class MethodParametersTest {

    /** Compiled with {@code -parameters}: javac keeps the names of the formal parameters. */
    private static final String SOURCE = ""
            + "public class NamedParameters {\n"
            + "    public int one(int first) { return first; }\n"
            + "    public static String two(String left, String right) { return left + right; }\n"
            + "    public int none() { return 0; }\n"
            + "}\n";

    private static byte[] classFileBytes;

    @BeforeClass
    public void compileTheClassFile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-parameters");
        Path source = directory.resolve("NamedParameters.java");
        Files.writeString(source, SOURCE);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-parameters", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        classFileBytes = Files.readAllBytes(directory.resolve("NamedParameters.class"));
    }

    @Test
    public void testTheParameterCountIsOneByte() throws Exception {
        Assert.assertEquals(MethodParametersAttribute.class.getDeclaredField("parametersCount").getType(), byte.class,
                "parameters_count is a u1, not a u2 (JVMS 25, section 4.7.24)");
        Assert.assertEquals(MethodParametersAttribute.class.getMethod("getParametersCount").getReturnType(), byte.class,
                "the getter hands out the u1 as a byte");
        Assert.assertEquals(MethodParametersAttribute.class.getMethod("setParametersCount", byte.class).getReturnType(),
                void.class, "the setter takes the u1 as a byte");
    }

    @Test
    public void testAMethodWithOneParameter() throws Exception {
        Method method = method(load(), "one");
        MethodParametersAttribute parameters = methodParameters(method);
        Assert.assertEquals(parameters.getParametersCount() & 0xFF, 1, "parameters_count");
        Assert.assertEquals(parameters.getParameters().size(), 1);
        Assert.assertEquals(name(method, parameters.getParameters().get(0)), "first");
        Assert.assertEquals(parameters.getParameters().get(0).getAccessFlags(), 0);
    }

    @Test
    public void testAMethodWithTwoParameters() throws Exception {
        Method method = method(load(), "two");
        MethodParametersAttribute parameters = methodParameters(method);
        Assert.assertEquals(parameters.getParametersCount() & 0xFF, 2, "parameters_count");
        Assert.assertEquals(parameters.getParameters().size(), 2);
        List<String> names = new ArrayList<String>();
        for (Parameter parameter : parameters.getParameters()) {
            names.add(name(method, parameter));
            Assert.assertEquals(parameter.getAccessFlags(), 0);
        }
        Assert.assertEquals(names, List.of("left", "right"), "the parameters in the order of the descriptor");
    }

    @Test
    public void testTheClassFileIsWrittenBackByteForByte() throws Exception {
        ClassFile classFile = load();
        Assert.assertNotNull(methodParameters(method(classFile, "one")), "the sample carries MethodParameters");
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            Assert.assertEquals(out.toByteArray(), classFileBytes, "load followed by dump is the identity for the class file");
        }
    }

    private static ClassFile load() throws FieldReadException {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classFileBytes)).load();
    }

    private static Method method(ClassFile classFile, String name) {
        for (Method method : classFile.getMethodList()) {
            if (method.getMethodName().equals(name)) {
                return method;
            }
        }
        Assert.fail("the sample must have a method " + name + ", got " + classFile.getMethodList());
        return null;
    }

    private static MethodParametersAttribute methodParameters(Method method) {
        for (Attribute attribute : method.getAttributeList()) {
            if (attribute instanceof MethodParametersAttribute) {
                return (MethodParametersAttribute) attribute;
            }
        }
        Assert.fail("the method " + method.getMethodName() + " must have a MethodParameters attribute, got "
                + method.getAttributeList());
        return null;
    }

    private static String name(Method method, Parameter parameter) {
        return ((Utf8Info) method.getConstantPoolList().get((parameter.getNameIndex() & 0xFFFF) - 1)).getBytesStr();
    }
}
