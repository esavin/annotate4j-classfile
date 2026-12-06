package annotate4j.classfile.tests;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.worker.ClassAccessFlagWorker;
import org.testng.Assert;
import org.testng.annotations.Test;

/**
 * The printing of the access flags with respect to the version of the file (section 3.3,
 * item 7, of the plan; task 5.2). The value {@code 0x0800} of the {@code access_flags} of a
 * method is the {@code strictfp} flag only in a class file whose major version is 46
 * through 60 (the JVM specification, section 4.6): the printing of a method that knows the
 * version of its class file names it only there, and a method that does not know it keeps
 * the existing behaviour. {@code ClassAccessFlagWorker} names the class flags it did not
 * know: {@code ACC_SYNTHETIC} (0x1000), {@code ACC_ANNOTATION} (0x2000), {@code ACC_ENUM}
 * (0x4000) and {@code ACC_MODULE} (0x8000) — there is no {@code ACC_RECORD} flag in a class
 * file: a record is identified by the {@code Record} attribute and the superclass
 * {@code java/lang/Record}.
 *
 * @author Eugene Savin
 */
public class AccessFlagPrintingTest {

    private static final String STRICTFP_SOURCE = ""
            + "public class Sample {\n"
            + "    public strictfp double calc(double d) { return d * 2; }\n"
            + "}\n";

    /** The representation of the method {@code calc} of the strictfp source, as a file of the given version. */
    private static String calcFlags(int major, int minor) throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Sample", STRICTFP_SOURCE, "--release", "8");
        ClassFile loaded = ClassFileFixtures.load(ClassFileFixtures.withVersion(classFile, major, minor));
        for (Method method : loaded.getMethodList()) {
            if (method.getMethodName().equals("calc")) {
                return method.getMethodAccessProperties();
            }
        }
        throw new AssertionError("the method calc is not in the loaded class file");
    }

    @Test
    public void strictfpIsPrintedOnlyForMajorVersions46Through60() throws Exception {
        Assert.assertTrue(calcFlags(45, 3).contains("strictfp") == false,
                "45.3: 0x0800 is not the ACC_STRICT flag below 46 (the JVM specification, section 4.6)");
        Assert.assertTrue(calcFlags(46, 0).contains("strictfp"),
                "46.0: 0x0800 is the ACC_STRICT flag");
        Assert.assertTrue(calcFlags(52, 0).contains("strictfp"),
                "52.0: 0x0800 is the ACC_STRICT flag");
        Assert.assertTrue(calcFlags(60, 0).contains("strictfp"),
                "60.0: 0x0800 is the ACC_STRICT flag");
        Assert.assertTrue(calcFlags(61, 0).contains("strictfp") == false,
                "61.0: 0x0800 is unassigned from 61 on (the JVM specification, section 4.6)");
        Assert.assertTrue(calcFlags(69, 0).contains("strictfp") == false,
                "69.0: 0x0800 is unassigned from 61 on (the JVM specification, section 4.6)");
    }

    @Test
    public void aMethodThatDoesNotKnowItsVersionKeepsTheExistingPrinting() {
        Method method = new Method();
        method.setAccessFlags((short) 0x0801);
        Assert.assertTrue(method.getMethodAccessProperties().contains("strictfp"),
                "without the version of the class file the printing of 0x0800 does not change");
        Assert.assertTrue(method.getMethodAccessProperties().contains("public"));
    }

    /** The one value of the map the worker returns for a class file with the given access flags. */
    private static String describe(int accessFlags) throws Exception {
        ClassFile loaded = ClassFileFixtures.load(ClassFileFixtures.compile("Sample", "public class Sample {}\n"));
        loaded.setAccessFlag((short) accessFlags);
        return new ClassAccessFlagWorker().doWork(loaded).values().iterator().next();
    }

    @Test
    public void theClassFlagWorkerKnowsTheSyntheticAnnotationEnumAndModuleFlags() throws Exception {
        Assert.assertEquals(describe(0x0021), "public class", "ACC_PUBLIC | ACC_SUPER: unchanged");
        Assert.assertTrue(describe(0x1021).contains("ACC_SYNTHETIC"), "0x1000 is ACC_SYNTHETIC (the JVM specification, section 4.1)");
        Assert.assertTrue(describe(0x2601).contains("ACC_ANNOTATION"), "0x2000 is ACC_ANNOTATION (the JVM specification, section 4.1)");
        Assert.assertTrue(describe(0x2601).contains("interface"), "an annotation type is an interface");
        Assert.assertTrue(describe(0x4031).contains("ACC_ENUM"), "0x4000 is ACC_ENUM (the JVM specification, section 4.1)");
        Assert.assertTrue(describe(0x8000).contains("ACC_MODULE"), "0x8000 is ACC_MODULE (the JVM specification, section 4.1)");
    }
}
