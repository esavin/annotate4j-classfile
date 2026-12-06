package annotate4j.classfile.tests;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.core.bin.loader.InputStreamLoader;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * {@code ClassFile.methodList} carried {@code @Inject(fieldName = "thisClassIndex")}, and
 * core logs one WARNING per nested instance without a {@code setThisClassIndex} setter —
 * thousands of lines per loaded class file (section 3.3, item 8, of the plan; task 5.2).
 * The index now reaches the methods from {@code ClassFile.setMethodList}, after the list is
 * read: loading logs no {@code thisClassIndex} injection warning at all, and every method
 * still knows the index of its class.
 *
 * @author Eugene Savin
 */
public class ThisClassIndexInjectionTest {

    /** Counts the {@code thisClassIndex} injection warnings of the core loader. */
    private static final class InjectionWarningCounter extends Handler {

        final List<String> warnings = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            String message = record.getMessage();
            if (message != null && message.contains("Can not inject variable 'thisClassIndex'")) {
                warnings.add(message);
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }

    @Test
    public void loadingLogsNoThisClassIndexWarningAndEveryMethodKnowsItsClass() throws Exception {
        byte[] classFile = ClassFileFixtures.compile("Sample", ""
                + "public class Sample {\n"
                + "    static int instances = 0;\n"
                + "    private int counter;\n"
                + "    public Sample() { counter = 1; }\n"
                + "    public int increment(int by) { counter += by; return counter; }\n"
                + "    static String describe() { return \"sample\"; }\n"
                + "}\n");

        Logger logger = Logger.getLogger(InputStreamLoader.class.getName());
        InjectionWarningCounter counter = new InjectionWarningCounter();
        logger.addHandler(counter);
        ClassFile loaded;
        try {
            loaded = ClassFileFixtures.load(classFile);
        } finally {
            logger.removeHandler(counter);
        }

        Assert.assertTrue(counter.warnings.isEmpty(), "loading logged " + counter.warnings.size()
                + " injection warnings of 'thisClassIndex', the first: "
                + (counter.warnings.isEmpty() ? "" : counter.warnings.get(0)));

        // the index of the class itself: this_class of the file, kept by every method
        short thisClassIndex = loaded.getThisClassIndex();
        List<Method> methods = loaded.getMethodList();
        Assert.assertEquals(methods.size(), 4, "the constructor, the class initializer, increment and describe");
        for (Method method : methods) {
            Assert.assertEquals(method.getThisClassIndex(), Short.valueOf(thisClassIndex),
                    "every method carries the index of its class, set by ClassFile.setMethodList");
        }
    }
}
