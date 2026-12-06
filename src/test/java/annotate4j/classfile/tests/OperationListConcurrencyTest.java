package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.operation.LookupswitchOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.TableswitchOperation;
import annotate4j.core.bin.loader.InputStreamLoader;
import org.testng.Assert;
import org.testng.SkipException;
import org.testng.annotations.Test;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The instruction list of a {@code Code} attribute is a derived representation:
 * {@code CodeAttribute.setCode} decodes {@code code[]} with a loader of its own. Nothing of
 * that decode may be shared between two loads. The position of an instruction used to be a
 * static field of {@code OperationList} that every instruction of every load advanced, so two
 * concurrent loads moved each other's position: the padding of a switch in one load was
 * computed from the position of another one, and lists came back empty or wrong at random.
 *
 * The same class files — one compiled when the test runs, with {@code tableswitch},
 * {@code lookupswitch}, {@code arraylength} and both formats of {@code wide}, and a handful of
 * classes of the running JDK read from {@code jrt:/} — are decoded in {@value #THREADS} threads
 * at once; the bytes every thread writes and the instruction lists it reads — the counts, the
 * offsets and the lengths — must equal those of a single-threaded load, and those must equal
 * an independent walk of every {@code code[]} by JVMS §6.5.
 *
 * @author Eugene Savin
 */
public class OperationListConcurrencyTest {

    private static final int THREADS = 8;
    private static final int ROUNDS = 3;

    private static final int LOCALS = 300;

    private static final String COMPILED_CLASS = "InstructionMix";

    /**
     * Classes of the running JDK, small enough to keep the test quick: {@code wide} and both
     * kinds of switch in {@code RBTableBuilder}, both kinds of switch in {@code System},
     * {@code arraylength} in {@code AbstractCollection}.
     */
    private static final String[] JDK_CLASSES = {
            "java.text.RBTableBuilder",
            "java.lang.System",
            "java.util.AbstractCollection",
            "java.util.Objects",
    };

    /** The class files every thread loads, in one fixed order: name to bytes. */
    private static final Map<String, byte[]> classFiles = new LinkedHashMap<>();

    @Test(timeOut = 180000)
    public void testEightThreadsReadTheSameInstructionLists() throws Exception {
        // core logs a WARNING for every nested instance that has no setter for an injected
        // variable (plan task 5.2): thousands of lines per JDK class, each formatted with a
        // timestamp, which would take longer than the loads themselves
        Logger loaderLog = Logger.getLogger(InputStreamLoader.class.getName());
        Level loaderLogLevel = loaderLog.getLevel();
        loaderLog.setLevel(Level.SEVERE);
        try {
            checkConcurrentLoads();
        } finally {
            loaderLog.setLevel(loaderLogLevel);
        }
    }

    private static void checkConcurrentLoads() throws Exception {
        collectTheClassFiles();
        checkTheCompiledClassExercisesTheInstructions();

        // the reference: one thread, every file once
        Map<String, String> referenceInstructions = new LinkedHashMap<>();
        Map<String, byte[]> referenceDumps = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> file : classFiles.entrySet()) {
            ClassFile classFile = load(file.getValue());
            referenceInstructions.put(file.getKey(), instructions(classFile));
            referenceDumps.put(file.getKey(), dump(classFile));
            Assert.assertEquals(referenceDumps.get(file.getKey()), file.getValue(),
                    file.getKey() + ": the single-threaded load writes the file back unchanged");
        }

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CyclicBarrier startOfRound = new CyclicBarrier(THREADS);
        List<Future<List<String>>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < THREADS; t++) {
                int thread = t;
                futures.add(pool.submit(() -> {
                    List<String> found = new ArrayList<>();
                    for (int round = 0; round < ROUNDS && found.isEmpty(); round++) {
                        // every thread begins the same round at the same moment, so the loads overlap
                        startOfRound.await(60, TimeUnit.SECONDS);
                        for (Map.Entry<String, byte[]> file : classFiles.entrySet()) {
                            String where = "thread " + thread + ", round " + round + ", " + file.getKey();
                            found.addAll(problemsOf(file, where, referenceInstructions.get(file.getKey()),
                                    referenceDumps.get(file.getKey())));
                            if (!found.isEmpty()) {
                                // a corrupted decode fills stderr with its stack traces (plan
                                // task 2.3 replaces them): a thread stops at its first problem
                                break;
                            }
                        }
                    }
                    return found;
                }));
            }
            List<String> problems = new ArrayList<>();
            for (Future<List<String>> future : futures) {
                problems.addAll(future.get(5, TimeUnit.MINUTES));
            }
            Assert.assertTrue(problems.isEmpty(), problems.size() + " of "
                    + (THREADS * ROUNDS * classFiles.size()) + " concurrent loads differ from the single-threaded load; the first ones:\n"
                    + String.join("\n", problems.subList(0, Math.min(problems.size(), 10))));
        } finally {
            pool.shutdownNow();
        }
    }

    private static void collectTheClassFiles() throws IOException {
        classFiles.clear();
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-concurrent");
        Path source = directory.resolve(COMPILED_CLASS + ".java");
        Files.writeString(source, source());
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-g", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the test class must compile: " + err.toString("UTF-8"));
        classFiles.put(COMPILED_CLASS, Files.readAllBytes(directory.resolve(COMPILED_CLASS + ".class")));
        Path modules = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules");
        for (String name : JDK_CLASSES) {
            classFiles.put(name, Files.readAllBytes(modules.resolve("java.base/" + name.replace('.', '/') + ".class")));
        }
    }

    /**
     * A dense {@code switch} compiles to {@code tableswitch}, a sparse one to
     * {@code lookupswitch}; the 300 local variables of the last method push the index of the
     * last ones beyond 255, so they are loaded, stored and incremented with {@code wide}.
     */
    private static String source() {
        StringBuilder locals = new StringBuilder("        int v0 = x;\n");
        for (int i = 1; i < LOCALS; i++) {
            locals.append("        int v").append(i).append(" = v").append(i - 1).append(" + 1;\n");
        }
        locals.append("        v").append(LOCALS - 1).append(" += 7;\n");
        locals.append("        return v").append(LOCALS - 1).append(";\n");
        return ""
                + "public class " + COMPILED_CLASS + " {\n"
                + "    public static int dense(int i, int[] a) {\n"
                + "        int n = a.length;\n"
                + "        switch (i) {\n"
                + "            case 0: return n + 1;\n"
                + "            case 1: return n + 2;\n"
                + "            case 2: return n + 3;\n"
                + "            default: return n;\n"
                + "        }\n"
                + "    }\n"
                + "    public static int sparse(int i) {\n"
                + "        switch (i) {\n"
                + "            case 1: return 10;\n"
                + "            case 1000: return 20;\n"
                + "            case 100000: return 30;\n"
                + "            default: return 0;\n"
                + "        }\n"
                + "    }\n"
                + "    public static int wideLocals(int x) {\n"
                + locals
                + "    }\n"
                + "}\n";
    }

    private static void checkTheCompiledClassExercisesTheInstructions() throws Exception {
        String instructions = instructions(load(classFiles.get(COMPILED_CLASS)));
        Assert.assertTrue(contains(instructions, 170), "the compiled class has a tableswitch: " + instructions);
        Assert.assertTrue(contains(instructions, 171), "the compiled class has a lookupswitch: " + instructions);
        Assert.assertTrue(contains(instructions, 190), "the compiled class has an arraylength: " + instructions);
        boolean wideLoadOrStore = false;
        for (int innerOpcode : new int[]{21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169}) {
            wideLoadOrStore |= contains(instructions, 196, innerOpcode);
        }
        Assert.assertTrue(wideLoadOrStore, "the compiled class has a wide load or store: " + instructions);
        Assert.assertTrue(contains(instructions, 196, 132), "the compiled class has a wide iinc: " + instructions);
    }

    /** Whether an instruction with the opcode — and for {@code wide} the inner opcode — is in an instruction list. */
    private static boolean contains(String instructions, int opcode, int... innerOpcodes) {
        for (String token : instructions.split(" ")) {
            int end = 0;
            while (end < token.length() && Character.isDigit(token.charAt(end))) {
                end++;
            }
            if (end == 0 || Integer.parseInt(token.substring(0, end)) != opcode) {
                continue;
            }
            if (innerOpcodes.length == 0) {
                return true;
            }
            for (int innerOpcode : innerOpcodes) {
                if (token.startsWith(opcode + "(" + innerOpcode + ")")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Loads, decodes and dumps one class file; reports how the result differs from the reference. */
    private static List<String> problemsOf(Map.Entry<String, byte[]> file, String where, String referenceInstructions,
                                           byte[] referenceDump) {
        List<String> problems = new ArrayList<>();
        try {
            ClassFile classFile = load(file.getValue());
            String instructions = instructions(classFile);
            if (!instructions.equals(referenceInstructions)) {
                problems.add(where + ": the instruction lists differ from the single-threaded load "
                        + firstDifference(referenceInstructions, instructions));
            }
            if (!Arrays.equals(dump(classFile), referenceDump)) {
                problems.add(where + ": the written bytes differ from the single-threaded load");
            }
        } catch (Throwable t1) {
            problems.add(where + ": " + t1.getClass().getSimpleName() + ": " + t1.getMessage());
        }
        return problems;
    }

    private static ClassFile load(byte[] bytes) throws Exception {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(bytes)).load();
    }

    private static byte[] dump(ClassFile classFile) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            return out.toByteArray();
        }
    }

    /**
     * The instruction lists of a class file: for every {@code Code} attribute the
     * instructions as the model recorded them — opcode, offset in {@code code[]} and length,
     * the inner opcode of a {@code wide}, the padding of a switch. The offsets and the
     * lengths must equal those of an independent walk of the bytes by JVMS §6.5, the padding
     * of a switch must follow from its offset, and every instruction must refer to its list.
     */
    private static String instructions(ClassFile classFile) {
        StringBuilder sb = new StringBuilder();
        List<Method> methods = classFile.getMethodList();
        for (int m = 0; m < methods.size(); m++) {
            List<Attribute> attributes = methods.get(m).getAttributeList();
            for (int a = 0; a < attributes.size(); a++) {
                if (!(attributes.get(a) instanceof CodeAttribute)) {
                    continue;
                }
                CodeAttribute code = (CodeAttribute) attributes.get(a);
                OperationList list = code.getOperationList();
                Assert.assertNotNull(list, "the instruction list of method " + m + " is read");
                List<Operation> operations = list.getOperations();
                Assert.assertEquals(InstructionWalker.recorded(operations), InstructionWalker.walk(code.getCode()),
                        "method " + m + ": the offsets and the lengths of the instructions are those of JVMS 6.5");
                sb.append(m).append('/').append(a).append(": ");
                for (Operation operation : operations) {
                    Assert.assertSame(operation.getOperationList(), list, "method " + m + ": an instruction refers to its list");
                    sb.append(InstructionWalker.recorded(operation));
                    if (operation instanceof TableswitchOperation || operation instanceof LookupswitchOperation) {
                        int padding = InstructionWalker.paddingBytesOf(operation);
                        Assert.assertEquals(padding, InstructionWalker.paddingAt(operation.getOpcodeOffset()),
                                "method " + m + ": the padding of the switch at offset " + operation.getOpcodeOffset());
                        sb.append('p').append(padding);
                    }
                    sb.append(' ');
                }
                sb.append("| ");
            }
        }
        return sb.toString();
    }

    /** Where two instruction lists differ, with a few instructions around the difference. */
    private static String firstDifference(String expected, String actual) {
        int i = 0;
        while (i < expected.length() && i < actual.length() && expected.charAt(i) == actual.charAt(i)) {
            i++;
        }
        int from = Math.max(0, i - 30);
        return "at instruction list character " + i + ": expected ..." + expected.substring(from, Math.min(expected.length(), i + 50))
                + "..., got ..." + actual.substring(from, Math.min(actual.length(), i + 50)) + "...";
    }
}
