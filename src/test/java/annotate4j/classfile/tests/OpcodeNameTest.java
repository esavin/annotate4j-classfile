package annotate4j.classfile.tests;

import annotate4j.classfile.loader.OperationListLoader;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.utils.OpcodeMap;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The name of an opcode: for every opcode of the dispatch table of {@code Operation} the
 * instruction the real loader reads reports the mnemonic that {@code OpcodeMap} gives the
 * opcode, and {@code OpcodeMap} has the names of JVMS §6.5. Two names were wrong (plan task
 * 2.4): {@code OpcodeMap} called 0xba {@code xxxunusedxxx1} where §6.5 says
 * {@code invokedynamic}, and {@code ldc2_w} reported {@code ldc}.
 *
 * @author Eugene Savin
 */
public class OpcodeNameTest {

    private static final int TABLESWITCH = 0xAA;
    private static final int LOOKUPSWITCH = 0xAB;
    private static final int WIDE = 0xC4;
    private static final int ILOAD = 21;

    /** Every opcode of the dispatch table: the loaded instruction reports the name of {@code OpcodeMap}. */
    @Test
    public void testEveryOpcodeReportsTheNameOfTheOpcodeMap() throws Exception {
        List<String> mismatches = new ArrayList<>();
        for (Map.Entry<Byte, Class<? extends Operation>> entry : dispatchTable().entrySet()) {
            int opcode = entry.getKey() & 0xFF;
            Operation operation = loadOne(codeFor(opcode));
            String expected = OpcodeMap.get(entry.getKey());
            if (expected == null) {
                mismatches.add("opcode " + opcode + " (" + entry.getValue().getSimpleName() + "): OpcodeMap has no name for it");
            } else if (!expected.equals(operation.getMnemonic())) {
                mismatches.add("opcode " + opcode + " (" + entry.getValue().getSimpleName() + "): OpcodeMap says \""
                        + expected + "\", the instruction reports \"" + operation.getMnemonic() + "\"");
            }
        }
        Assert.assertTrue(mismatches.isEmpty(), mismatches.size() + " opcodes report a name other than the one"
                + " of OpcodeMap:\n" + String.join("\n", mismatches));
    }

    /** The names of §6.5 around the two that were wrong: in {@code OpcodeMap} and on the loaded instruction. */
    @Test
    public void testTheNamesOfTheSpecification() throws Exception {
        Assert.assertEquals(OpcodeMap.get((byte) 0xb8), "invokestatic");
        Assert.assertEquals(OpcodeMap.get((byte) 0xb9), "invokeinterface");
        Assert.assertEquals(OpcodeMap.get((byte) 0xba), "invokedynamic");
        Assert.assertEquals(OpcodeMap.get((byte) 0xbb), "new");
        Assert.assertEquals(OpcodeMap.get((byte) 0x12), "ldc");
        Assert.assertEquals(OpcodeMap.get((byte) 0x13), "ldc_w");
        Assert.assertEquals(OpcodeMap.get((byte) 0x14), "ldc2_w");
        Assert.assertEquals(OpcodeMap.get((byte) 0x15), "iload");

        Assert.assertEquals(loadOne(new byte[]{ (byte) 0xb9, 0, 1, 1, 0 }).getMnemonic(), "invokeinterface");
        Assert.assertEquals(loadOne(new byte[]{ (byte) 0xba, 0, 1, 0, 0 }).getMnemonic(), "invokedynamic");
        Assert.assertEquals(loadOne(new byte[]{ (byte) 0xbb, 0, 1 }).getMnemonic(), "new");
        Assert.assertEquals(loadOne(new byte[]{ (byte) 0x12, 1 }).getMnemonic(), "ldc");
        Assert.assertEquals(loadOne(new byte[]{ (byte) 0x13, 0, 1 }).getMnemonic(), "ldc_w");
        Assert.assertEquals(loadOne(new byte[]{ (byte) 0x14, 0, 1 }).getMnemonic(), "ldc2_w");
        Assert.assertEquals(loadOne(new byte[]{ (byte) 0x15, 1 }).getMnemonic(), "iload");
    }

    /** A {@code code[]} array of one instruction with the opcode and valid operands. */
    private static byte[] codeFor(int opcode) {
        if (opcode == WIDE) {
            return new byte[]{ (byte) WIDE, (byte) ILOAD, 0, 1 };
        }
        if (opcode == TABLESWITCH) {                       // at offset 0: padding 3, default, low = 0, high = 0, one offset
            return new byte[]{ (byte) TABLESWITCH, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
        }
        if (opcode == LOOKUPSWITCH) {                      // at offset 0: padding 3, default, npairs = 0
            return new byte[]{ (byte) LOOKUPSWITCH, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
        }
        int length = InstructionWalker.fixedLength(opcode);
        Assert.assertTrue(length > 0, "opcode " + opcode + " has a fixed length");
        byte[] code = new byte[length];
        code[0] = (byte) opcode;
        for (int i = 1; i < length; i++) {
            code[i] = 1;                                   // a valid operand byte: a small index, count or dimension
        }
        return code;
    }

    /** Loads one instruction through the real loader. */
    private static Operation loadOne(byte[] code) throws Exception {
        OperationList list = (OperationList) new OperationListLoader(new ByteArrayInputStream(code), new OperationList(code)).load();
        Assert.assertEquals(list.getOperations().size(), 1, "one instruction in the array");
        return list.getOperations().get(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<Byte, Class<? extends Operation>> dispatchTable() {
        try {
            Field dispatchField = Operation.class.getDeclaredField("m");
            dispatchField.setAccessible(true);
            return new TreeMap<>((Map<Byte, Class<? extends Operation>>) dispatchField.get(null));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("the dispatch table of Operation is not readable", e);
        }
    }
}
