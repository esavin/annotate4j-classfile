package annotate4j.classfile.tests;

import annotate4j.classfile.loader.OperationListLoader;
import annotate4j.classfile.structure.operation.LookupswitchOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.TableswitchOperation;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Through the real loader: the length recorded for every opcode of the dispatch table equals
 * the length of JVMS §6.5, and every instruction starts where the previous one ended. The
 * position of an instruction used to be accounted by hand — the constructors and the setters
 * of the instruction classes advanced a counter — and two lengths were wrong (plan task 2.1);
 * the position now comes from the byte counter of the loader (plan task 2.2), and this check
 * is a load: for every opcode a synthetic {@code code[]} with valid operands, each kind of
 * switch in each of its four alignments, {@code wide} in both formats.
 *
 * @author Eugene Savin
 */
public class OperationLengthTest {

    private static final int TABLESWITCH = 0xAA;
    private static final int LOOKUPSWITCH = 0xAB;
    private static final int WIDE = 0xC4;
    private static final int NOP = 0x00;
    private static final int RETURN = 0xB1;

    /** The opcodes {@code wide} modifies: loads, stores and {@code ret} take format 1, {@code iinc} format 2. */
    private static final int[] WIDE_INNER_OPCODES = {21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, 132};

    /** One case: a title, the {@code code[]} array, the opcodes and the lengths the loader must record. */
    @DataProvider
    public static Iterator<Object[]> instructions() {
        List<Object[]> cases = new ArrayList<>();
        Map<Integer, Integer> lengths = lengthsOfTheSpecification();
        for (Map.Entry<Byte, Class<? extends Operation>> entry : dispatchTable().entrySet()) {
            int opcode = entry.getKey() & 0xFF;
            String title = "opcode " + opcode + " (" + entry.getValue().getSimpleName() + ")";
            if (opcode == WIDE) {
                for (int innerOpcode : WIDE_INNER_OPCODES) {
                    int length = innerOpcode == 132 ? 6 : 4;
                    cases.add(new Object[]{ "wide " + innerOpcode, concat(
                            new byte[]{ (byte) WIDE, (byte) innerOpcode, 0x01, 0x02 },
                            innerOpcode == 132 ? new byte[]{ (byte) 0xFF, (byte) 0xFE } : new byte[0],
                            new byte[]{ (byte) RETURN }),
                            new int[]{ WIDE, RETURN }, new int[]{ length, 1 } });
                }
            } else if (opcode == TABLESWITCH || opcode == LOOKUPSWITCH) {
                for (int nops = 0; nops < 4; nops++) {
                    // the switch lands on each of the four alignments
                    int padding = (4 - (nops + 1) % 4) % 4;
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    out.writeBytes(new byte[nops]);
                    out.write(opcode);
                    out.writeBytes(new byte[padding]);
                    if (opcode == TABLESWITCH) {          // low = 0, high = 1: two jump offsets
                        writeInt(out, 20);
                        writeInt(out, 0);
                        writeInt(out, 1);
                        writeInt(out, 24);
                        writeInt(out, 28);
                    } else {                               // npairs = 2
                        writeInt(out, 24);
                        writeInt(out, 2);
                        writeInt(out, 1);
                        writeInt(out, 28);
                        writeInt(out, 1000);
                        writeInt(out, 32);
                    }
                    int switchLength = out.size() - nops;
                    out.write(RETURN);
                    int[] opcodes = new int[nops + 2];
                    int[] expected = new int[nops + 2];
                    for (int i = 0; i < nops; i++) {
                        opcodes[i] = NOP;
                        expected[i] = 1;
                    }
                    opcodes[nops] = opcode;
                    expected[nops] = switchLength;
                    opcodes[nops + 1] = RETURN;
                    expected[nops + 1] = 1;
                    cases.add(new Object[]{ title + " after " + nops + " nop", out.toByteArray(), opcodes, expected });
                }
            } else {
                int length = lengths.get(opcode);
                Assert.assertTrue(length > 0, "the expected length of opcode " + opcode + " is in the table");
                byte[] instruction = new byte[length];
                instruction[0] = (byte) opcode;
                for (int i = 1; i < length; i++) {
                    instruction[i] = 1;                   // a valid operand byte: a small index, count or dimension
                }
                cases.add(new Object[]{ title, concat(instruction, new byte[]{ (byte) RETURN }),
                        new int[]{ opcode, RETURN }, new int[]{ length, 1 } });
            }
        }
        // 205 opcodes: the three variable ones become 12 + 4 + 4 cases
        Assert.assertEquals(cases.size(), 205 - 3 + WIDE_INNER_OPCODES.length + 4 + 4, "every opcode is a case");
        return cases.iterator();
    }

    @Test(dataProvider = "instructions")
    public void testTheLoaderRecordsTheLengthOfTheSpecification(String title, byte[] code, int[] expectedOpcodes,
                                                                int[] expectedLengths) throws Exception {
        OperationList root = new OperationList(code);
        OperationList list = (OperationList) new OperationListLoader(new ByteArrayInputStream(code), root).load();
        Assert.assertSame(list, root, title);
        List<Operation> operations = list.getOperations();

        Assert.assertEquals(operations.size(), expectedOpcodes.length, title + ": number of instructions in " + hex(code));
        int end = 0;
        for (int i = 0; i < operations.size(); i++) {
            Operation operation = operations.get(i);
            String at = title + ", instruction " + i;
            Assert.assertEquals(operation.getOpcode() & 0xFF, expectedOpcodes[i], at + ": opcode");
            Assert.assertEquals(operation.getOpcodeOffset(), end, at + ": offset, where the previous instruction ended");
            Assert.assertEquals(operation.getOpcodeLength(), expectedLengths[i], at + ": length");
            Assert.assertSame(operation.getOperationList(), root, at + ": the root list is injected, through the class switch");
            Assert.assertSame(operation.getCode(), code, at + ": code[] is injected, through the class switch");
            if (operation instanceof TableswitchOperation || operation instanceof LookupswitchOperation) {
                // JVMS §6.5: the operands start at an address that is a multiple of four bytes from the start of code[]
                int padding = InstructionWalker.paddingBytesOf(operation);
                int reported = operation instanceof TableswitchOperation
                        ? ((TableswitchOperation) operation).getPadding() : ((LookupswitchOperation) operation).getPadding();
                Assert.assertEquals((operation.getOpcodeOffset() + 1 + padding) % 4, 0, at + ": the operands are aligned");
                Assert.assertEquals(reported, padding, at + ": the padding reported after the load is the padding read");
            }
            end += expectedLengths[i];
        }
        Assert.assertEquals(end, code.length, title + ": the instructions cover code[] exactly");

        List<InstructionWalker.Instruction> recorded = InstructionWalker.recorded(operations);
        Assert.assertEquals(InstructionWalker.describe(recorded), InstructionWalker.describe(InstructionWalker.walk(code)),
                title + ": the offsets and lengths equal those of an independent walk by JVMS 6.5");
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

    /**
     * The lengths of the fixed-size instructions of JVMS §6.5, by opcode. Everything not
     * listed is one byte long; {@code tableswitch}, {@code lookupswitch} and {@code wide} are
     * variable and are not in the table.
     */
    private static Map<Integer, Integer> lengthsOfTheSpecification() {
        Map<Integer, Integer> lengths = new HashMap<>();
        for (int opcode = 0; opcode <= 202; opcode++) {
            lengths.put(opcode, 1);
        }
        lengths.put(254, 1);     // impdep1 (reserved)
        lengths.put(255, 1);     // impdep2 (reserved)
        for (int opcode : new int[]{16, 18, 21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, 188}) {
            lengths.put(opcode, 2);
        }
        for (int opcode : new int[]{17, 19, 20, 132, 178, 179, 180, 181, 182, 183, 184, 187, 189, 192, 193, 198, 199}) {
            lengths.put(opcode, 3);
        }
        for (int opcode = 153; opcode <= 168; opcode++) {
            lengths.put(opcode, 3);
        }
        lengths.put(197, 4);
        for (int opcode : new int[]{185, 186, 200, 201}) {
            lengths.put(opcode, 5);
        }
        lengths.remove(TABLESWITCH);
        lengths.remove(LOOKUPSWITCH);
        lengths.remove(WIDE);
        return lengths;
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static final String HEX = "0123456789abcdef";

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder("code[] [");
        for (byte b : bytes) {
            sb.append(HEX.charAt((b & 0xFF) >> 4)).append(HEX.charAt(b & 0x0F));
        }
        return sb.append(']').toString();
    }
}
