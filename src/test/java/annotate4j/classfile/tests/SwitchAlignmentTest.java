package annotate4j.classfile.tests;

import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.operation.ArraylengthOperation;
import annotate4j.classfile.structure.operation.LookupswitchOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.TableswitchOperation;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The operands of {@code tableswitch} and {@code lookupswitch} start at an address that is a
 * multiple of four bytes from the start of {@code code[]}, so the opcode is followed by zero to
 * three padding bytes that depend on the offset of the opcode — the sum of the lengths of the
 * instructions before it. The audit of plan section 3.4 traced six {@code code[]} arrays in
 * which two of those lengths were counted wrong ({@code arraylength} as 3 instead of 1,
 * {@code wide} as 0 instead of 4 or 6): one array was misparsed silently, two failed with an
 * exception. The six layouts are decoded here for both kinds of switch, through the {@code Code}
 * attribute — the way the model derives the instruction list of a method — and a switch must
 * keep reporting its own padding when other arrays are decoded afterwards.
 *
 * @author Eugene Savin
 */
public class SwitchAlignmentTest {

    private static final int TABLESWITCH = 0xAA;
    private static final int LOOKUPSWITCH = 0xAB;

    private static final byte[] ARRAYLENGTH = {(byte) 0xBE};
    private static final byte[] WIDE_ILOAD = {(byte) 0xC4, 0x15, 0x00, 0x00};
    private static final byte[] WIDE_IINC = {(byte) 0xC4, (byte) 0x84, 0x00, 0x00, 0x00, 0x00};

    /**
     * The instructions before the switch and the classes the model must produce for them; the
     * padding follows from the length of the prefix and is computed here, not by the model.
     */
    private static final Object[][] LAYOUTS = {
            { "tableswitch at offset 0", new byte[0], new String[0] },
            { "arraylength, switch at offset 1", ARRAYLENGTH, new String[]{ "ArraylengthOperation" } },
            { "arraylength x2, switch at offset 2", concat(ARRAYLENGTH, ARRAYLENGTH),
                    new String[]{ "ArraylengthOperation", "ArraylengthOperation" } },
            { "wide iload, switch at offset 4", WIDE_ILOAD, new String[]{ "WideFormat1Operation" } },
            { "wide iinc, switch at offset 6", WIDE_IINC, new String[]{ "WideFormat2Operation" } },
            { "arraylength x3, switch at offset 3", concat(ARRAYLENGTH, ARRAYLENGTH, ARRAYLENGTH),
                    new String[]{ "ArraylengthOperation", "ArraylengthOperation", "ArraylengthOperation" } },
    };

    @DataProvider
    public static Object[][] layouts() {
        List<Object[]> cases = new ArrayList<>();
        for (Object[] layout : LAYOUTS) {
            cases.add(new Object[]{ layout[0] + " (tableswitch)", layout[1], TABLESWITCH, layout[2] });
            cases.add(new Object[]{ layout[0] + " (lookupswitch)", layout[1], LOOKUPSWITCH, layout[2] });
        }
        return cases.toArray(new Object[0][]);
    }

    @Test(dataProvider = "layouts")
    public void testTheSwitchIsDecodedWithThePaddingOfItsOffset(String title, byte[] prefix, int switchOpcode,
                                                                String[] prefixClasses) {
        byte[] code = code(prefix, switchOpcode);
        OperationList list = decode(code);
        List<Operation> operations = list.getOperations();

        String[] expectedClasses = concat(prefixClasses, new String[]{ switchOpcode == TABLESWITCH
                ? "TableswitchOperation" : "LookupswitchOperation" });
        Assert.assertEquals(operations.size(), expectedClasses.length,
                title + ": the number of instructions of code[] " + hex(code));
        for (int i = 0; i < expectedClasses.length; i++) {
            Assert.assertEquals(operations.get(i).getClass().getSimpleName(), expectedClasses[i],
                    title + ": instruction " + i);
            Assert.assertSame(operations.get(i).getCode(), code, title + ": every instruction refers to its code[]");
        }
        Operation switchInstruction = operations.get(operations.size() - 1);
        int padding = paddingAtOffset(prefix.length);
        Assert.assertEquals(paddingBytesOf(switchInstruction).length, padding, title + ": the padding read from code[]");
    }

    @Test
    public void testALoadedSwitchKeepsItsOwnPadding() {
        // every array is decoded first: a padding taken from a state that later loads change
        // would not survive the next decode
        List<Operation> switches = new ArrayList<>();
        List<Integer> paddings = new ArrayList<>();
        for (Object[] layout : LAYOUTS) {
            byte[] prefix = (byte[]) layout[1];
            for (int switchOpcode : new int[]{ TABLESWITCH, LOOKUPSWITCH }) {
                OperationList list = decode(code(prefix, switchOpcode));
                Assert.assertNotNull(list, layout[0] + ": the instruction list is read");
                switches.add(list.getOperations().get(list.getOperations().size() - 1));
                paddings.add(paddingAtOffset(prefix.length));
            }
        }
        for (int i = 0; i < switches.size(); i++) {
            Assert.assertEquals(paddingBytesOf(switches.get(i)).length, (int) paddings.get(i),
                    "the padding bytes read for switch " + i);
            Assert.assertEquals(paddingOf(switches.get(i)), (int) paddings.get(i),
                    "the padding reported by switch " + i + " (" + switches.get(i).getClass().getSimpleName()
                            + ") after " + (switches.size() - i - 1) + " later decodes");
        }
    }

    private static OperationList decode(byte[] code) {
        CodeAttribute attribute = new CodeAttribute();
        attribute.setCode(code);
        OperationList list = attribute.getOperationList();
        Assert.assertNotNull(list, "the instruction list of code[] " + hex(code) + " is read (see stderr for the failure)");
        return list;
    }

    private static byte[] paddingBytesOf(Operation instruction) {
        if (instruction instanceof TableswitchOperation) {
            return ((TableswitchOperation) instruction).getPaddingBytes();
        }
        return ((LookupswitchOperation) instruction).getPaddingBytes();
    }

    private static int paddingOf(Operation instruction) {
        if (instruction instanceof TableswitchOperation) {
            return ((TableswitchOperation) instruction).getPadding();
        }
        return ((LookupswitchOperation) instruction).getPadding();
    }

    /** JVMS §6.5: zero to three bytes, so that the operands start at a multiple of four. */
    private static int paddingAtOffset(int opcodeOffset) {
        return (4 - (opcodeOffset + 1) % 4) % 4;
    }

    /** A {@code tableswitch} with low = high = 0 (one jump offset) or a {@code lookupswitch} with one pair. */
    private static byte[] code(byte[] prefix, int switchOpcode) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(prefix);
        out.write(switchOpcode);
        out.writeBytes(new byte[paddingAtOffset(prefix.length)]);
        writeInt(out, 4);                                       // default: past the switch
        if (switchOpcode == TABLESWITCH) {
            writeInt(out, 0);                                   // low
            writeInt(out, 0);                                   // high
            writeInt(out, 16);                                  // the jump offset of case 0
        } else {
            writeInt(out, 1);                                   // npairs
            writeInt(out, 7);                                   // match
            writeInt(out, 20);                                  // offset
        }
        return out.toByteArray();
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

    private static String[] concat(String[]... parts) {
        List<String> all = new ArrayList<>();
        for (String[] part : parts) {
            all.addAll(Arrays.asList(part));
        }
        return all.toArray(new String[0]);
    }

    private static final String HEX = "0123456789abcdef";

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder("[");
        for (byte b : bytes) {
            sb.append(HEX.charAt((b & 0xFF) >> 4)).append(HEX.charAt(b & 0x0F));
        }
        return sb.append(']').toString();
    }
}
