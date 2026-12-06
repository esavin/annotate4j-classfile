package annotate4j.classfile.utils;

import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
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
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The independent instruction walker on real bytecode: a class with every kind of control flow
 * javac offers is compiled when the test runs, and every {@code code[]} of it must decode to its
 * last byte with every branch target and every switch target on a boundary the walk reports — a
 * padding byte taken for an opcode, or an operand taken for one, would move them. The model is
 * used for one thing only: to hand out the raw {@code code[]} arrays.
 *
 * @author Eugene Savin
 */
public class InstructionWalkerCompiledCodeTest {

    private static final String SOURCE = """
            package pkg;
            public class ControlFlow {
                public static int count;

                public int dense(int x) {
                    int r = 0;
                    switch (x) { case 0: r = 1; break; case 1: r = 2; break; case 2: r = 3; break; default: r = x * 7; }
                    return r;
                }

                public int sparse(int x) {
                    switch (x) { case 1: return 10; case 1000: return 20; case 100000: return 30; default: return -1; }
                }

                public int strings(String s) {
                    switch (s) { case "one": return 1; case "two": return 2; case "three": return 3; default: return 0; }
                }

                public int length(int[] a) {
                    switch (a.length) { case 0: return 1; case 1: return 2; case 2: return 3; default: return a.length; }
                }

                public int loop(int n) {
                    int sum = 0;
                    for (int i = 0; i < n; i++) {
                        if (i % 3 == 0) continue;
                        if (i > 100) break;
                        sum += i;
                    }
                    return sum;
                }

                public int guards(int a, int b) {
                    int r = 0;
                    if (a > 0) { r += 1; } else if (a < 0) { r -= 1; } else { r = 99; }
                    return a == b ? r : -r;
                }

                public int wider() {
                    int v = 0;
                    v += 1000;
                    v -= 5000;
                    return v;
                }

                public int guardsOnObjects(Object a, Object b) {
                    int r = a == b ? 1 : (a != null && b != null ? 2 : 3);
                    if (a instanceof String) { r += ((String) a).length(); } else if (a instanceof java.util.List) { r += 20; }
                    return r;
                }

                public int trying(String s) {
                    try { return Integer.parseInt(s); } catch (NumberFormatException e) { return -1; } finally { count++; }
                }

                public synchronized int locked(Object o) {
                    synchronized (o) { return o.hashCode(); }
                }

                public int busy(int[] a, int n) {
                    int r = 0;
                    int i = 0;
                    do {
                        r += a[i % a.length] * (i % 2 == 0 ? 3 : -3);
                        i++;
                    } while (i < n);
                    for (int j = n; j > 0; j -= 2) {
                        r ^= j;
                    }
                    return r;
                }
            }
            """;

    private static Path classes;

    @BeforeClass
    public void compileTheClassFile() throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-walker");
        Path source = directory.resolve("ControlFlow.java");
        Files.writeString(source, SOURCE);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, "-g", "-d", directory.toString(), source.toString());
        Assert.assertEquals(result, 0, "the class must compile: " + err.toString("UTF-8"));
        classes = directory;
    }

    @Test
    public void testEveryBranchAndSwitchTargetLandsOnABoundaryOfTheWalk() throws Exception {
        List<byte[]> codeArrays = codeArrays();
        Assert.assertTrue(codeArrays.size() >= 10, "the class has at least ten methods with code, got " + codeArrays.size());

        Set<Integer> opcodes = new TreeSet<>();
        boolean arraylengthBeforeASwitch = false;
        int instructions = 0;
        int branches = 0;
        int switches = 0;
        for (byte[] code : codeArrays) {
            InstructionWalker.Walk walk = InstructionWalker.walk(code);
            Assert.assertTrue(walk.isDecodable(), walk.toString() + " in " + hex(code));

            int[] offsets = walk.getOffsets();
            Assert.assertTrue(offsets.length > 0, "a method with code has an instruction: " + hex(code));
            Assert.assertEquals(offsets[0], 0, hex(code));
            boolean[] boundary = new boolean[code.length];
            for (int offset : offsets) {
                Assert.assertTrue(offset < code.length, hex(code));
                boundary[offset] = true;
                opcodes.add(code[offset] & 0xFF);
            }
            int last = code[offsets[offsets.length - 1]] & 0xFF;
            Assert.assertTrue(isAnExit(last), "a method ends with a return or an athrow, not opcode " + last + ": " + hex(code));
            instructions += offsets.length;

            for (int i = 0; i < offsets.length; i++) {
                int offset = offsets[i];
                int opcode = code[offset] & 0xFF;
                if (opcode == 0xAA || opcode == 0xAB) {
                    switches++;
                    for (int target : switchTargets(code, offset)) {
                        Assert.assertTrue(target >= 0 && target < code.length && boundary[target],
                                "the target " + target + " of the switch at " + offset + " is not an instruction: " + hex(code));
                    }
                    arraylengthBeforeASwitch |= i > 0 && (code[offsets[i - 1]] & 0xFF) == 0xBE;
                } else if (isBranch(opcode)) {
                    branches++;
                    int target = offset + (opcode >= 200 ? int32(code, offset + 1) : int16(code, offset + 1));
                    Assert.assertTrue(target >= 0 && target < code.length && boundary[target],
                            "the target " + target + " of opcode " + opcode + " at " + offset + " is not an instruction: " + hex(code));
                }
            }
        }

        Assert.assertTrue(instructions > 200, "the code holds a few hundred instructions, got " + instructions);
        Assert.assertTrue(branches >= 20, "at least twenty branches, got " + branches);
        Assert.assertTrue(switches >= 4, "at least four switches, got " + switches);
        Assert.assertTrue(arraylengthBeforeASwitch, "the class switches on the length of an array: an arraylength right before a switch");
        // tableswitch, lookupswitch, wide, arraylength, checkcast, instanceof, monitorenter, monitorexit, goto
        for (int opcode : new int[]{0xAA, 0xAB, 0xC4, 0xBE, 0xC0, 0xC1, 0xC2, 0xC3, 0xA7}) {
            Assert.assertTrue(opcodes.contains(opcode), "opcode " + opcode + " is met; met were " + opcodes);
        }
    }

    /** The walk keeps no state between calls: the same array gives the same boundaries every time. */
    @Test
    public void testWalkingTheSameArrayAgainGivesTheSameBoundaries() throws Exception {
        for (byte[] code : codeArrays()) {
            InstructionWalker.Walk first = InstructionWalker.walk(code);
            InstructionWalker.Walk second = InstructionWalker.walk(code);
            Assert.assertEquals(second.isDecodable(), first.isDecodable());
            Assert.assertEquals(second.getOffsets(), first.getOffsets());
        }
    }

    private static boolean isBranch(int opcode) {
        return (opcode >= 153 && opcode <= 168) || opcode == 198 || opcode == 199 || opcode == 200 || opcode == 201;
    }

    private static boolean isAnExit(int opcode) {
        return (opcode >= 172 && opcode <= 177) || opcode == 191;
    }

    /** The absolute targets of the tableswitch or lookupswitch at {@code offset}: the default one and every case. */
    private static List<Integer> switchTargets(byte[] code, int offset) {
        int operands = (offset + 4) & ~3;
        List<Integer> targets = new ArrayList<>();
        targets.add(offset + int32(code, operands));
        if ((code[offset] & 0xFF) == 0xAA) {
            int low = int32(code, operands + 4);
            int high = int32(code, operands + 8);
            for (int i = 0; i <= high - low; i++) {
                targets.add(offset + int32(code, operands + 12 + 4 * i));
            }
        } else {
            int npairs = int32(code, operands + 4);
            for (int i = 0; i < npairs; i++) {
                targets.add(offset + int32(code, operands + 12 + 8 * i));
            }
        }
        return targets;
    }

    private static int int16(byte[] code, int offset) {
        return (short) ((code[offset] & 0xFF) << 8 | code[offset + 1] & 0xFF);
    }

    private static int int32(byte[] code, int offset) {
        return (code[offset] & 0xFF) << 24 | (code[offset + 1] & 0xFF) << 16 | (code[offset + 2] & 0xFF) << 8 | (code[offset + 3] & 0xFF);
    }

    private static String hex(byte[] code) {
        StringBuilder text = new StringBuilder();
        for (byte b : code) {
            text.append(String.format("%02x", b & 0xFF));
        }
        return text.toString();
    }

    /** The raw {@code code[]} of every method of the compiled class. */
    private static List<byte[]> codeArrays() throws Exception {
        List<byte[]> codeArrays = new ArrayList<>();
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                ClassFile classFile = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(Files.readAllBytes(file))).load();
                for (Method method : classFile.getMethodList()) {
                    for (Attribute attribute : method.getAttributeList()) {
                        if (attribute instanceof CodeAttribute) {
                            codeArrays.add(((CodeAttribute) attribute).getCode());
                        }
                    }
                }
            }
        }
        Assert.assertFalse(codeArrays.isEmpty(), "the compiled class has code");
        return codeArrays;
    }
}
