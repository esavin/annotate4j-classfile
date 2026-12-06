package annotate4j.classfile.tests;

import annotate4j.classfile.structure.operation.LookupswitchOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.TableswitchOperation;
import annotate4j.classfile.structure.operation.WideOperation;

import java.util.ArrayList;
import java.util.List;

/**
 * An independent walk through a {@code code[]} array by the instruction lengths of JVMS §6.5:
 * where every instruction starts and how long it is. The walk shares no code with the model,
 * so the offsets and lengths the model records can be checked against it. The {@code recorded}
 * methods only adapt what the model recorded to the shape of the walk, for the comparison.
 *
 * @author Eugene Savin
 */
final class InstructionWalker {

    private static final int TABLESWITCH = 0xAA;
    private static final int LOOKUPSWITCH = 0xAB;
    private static final int WIDE = 0xC4;
    private static final int IINC = 0x84;

    /**
     * One instruction: its opcode, its offset in {@code code[]} and its length; for
     * {@code wide} also the opcode it modifies, otherwise {@code -1}.
     */
    record Instruction(int opcode, int innerOpcode, int offset, int length) {
        @Override
        public String toString() {
            return opcode + (innerOpcode >= 0 ? "(" + innerOpcode + ")" : "") + "@" + offset + "+" + length;
        }
    }

    private InstructionWalker() {
    }

    /** JVMS §6.5: the length of a fixed-size instruction; {@code -1} for the variable ones and for undefined opcodes. */
    static int fixedLength(int opcode) {
        boolean defined = opcode >= 0 && opcode <= 202 || opcode == 254 || opcode == 255;
        if (!defined || opcode == TABLESWITCH || opcode == LOOKUPSWITCH || opcode == WIDE) {
            return -1;
        }
        if (opcode == 16 || opcode == 18 || (opcode >= 21 && opcode <= 25) || (opcode >= 54 && opcode <= 58)
                || opcode == 169 || opcode == 188) {
            return 2;
        }
        if (opcode == 17 || opcode == 19 || opcode == 20 || opcode == IINC || (opcode >= 153 && opcode <= 168)
                || (opcode >= 178 && opcode <= 184) || opcode == 187 || opcode == 189 || opcode == 192
                || opcode == 193 || opcode == 198 || opcode == 199) {
            return 3;
        }
        if (opcode == 197) {
            return 4;
        }
        if (opcode == 185 || opcode == 186 || opcode == 200 || opcode == 201) {
            return 5;
        }
        return 1;
    }

    /** JVMS §6.5: the padding of a switch whose opcode is at {@code opcodeOffset}: zero to three bytes. */
    static int paddingAt(int opcodeOffset) {
        return (3 - opcodeOffset % 4);
    }

    /**
     * Walks the array. Fails when an opcode is undefined, when an instruction is truncated
     * or when the operands of a switch do not describe the bytes that follow it.
     */
    static List<Instruction> walk(byte[] code) {
        List<Instruction> instructions = new ArrayList<>();
        int offset = 0;
        while (offset < code.length) {
            int opcode = code[offset] & 0xFF;
            long length;
            int innerOpcode = -1;
            if (opcode == TABLESWITCH || opcode == LOOKUPSWITCH) {
                int operands = offset + 1 + paddingAt(offset);
                require(operands + 8L <= code.length, offset, "the switch is truncated");
                int lowOrPairs = s32(code, operands + 4);
                if (opcode == TABLESWITCH) {
                    require(operands + 12L <= code.length, offset, "the tableswitch is truncated");
                    int high = s32(code, operands + 8);
                    require(high >= lowOrPairs, offset, "tableswitch with low " + lowOrPairs + " above high " + high);
                    length = operands - offset + 12L + 4L * ((long) high - lowOrPairs + 1);
                } else {
                    require(lowOrPairs >= 0, offset, "lookupswitch with negative npairs " + lowOrPairs);
                    length = operands - offset + 8L + 8L * lowOrPairs;
                }
            } else if (opcode == WIDE) {
                require(offset + 1 < code.length, offset, "wide is truncated");
                innerOpcode = code[offset + 1] & 0xFF;
                boolean loadStoreOrRet = (innerOpcode >= 21 && innerOpcode <= 25) || (innerOpcode >= 54 && innerOpcode <= 58)
                        || innerOpcode == 169;
                require(innerOpcode == IINC || loadStoreOrRet, offset, "wide with an opcode it does not modify: " + innerOpcode);
                length = innerOpcode == IINC ? 6 : 4;
            } else {
                length = fixedLength(opcode);
                require(length >= 0, offset, "undefined opcode");
            }
            require(length <= code.length - offset, offset, "the instruction is truncated");
            instructions.add(new Instruction(opcode, innerOpcode, offset, (int) length));
            offset += (int) length;
        }
        return instructions;
    }

    /** What the model recorded for one instruction, in the shape of the walk. */
    static Instruction recorded(Operation operation) {
        int innerOpcode = operation instanceof WideOperation ? ((WideOperation) operation).getInnerOpcode() & 0xFF : -1;
        return new Instruction(operation.getOpcode() & 0xFF, innerOpcode, operation.getOpcodeOffset(), operation.getOpcodeLength());
    }

    /** What the model recorded for an instruction list, in the shape of the walk. */
    static List<Instruction> recorded(List<Operation> operations) {
        List<Instruction> instructions = new ArrayList<>();
        for (Operation operation : operations) {
            instructions.add(recorded(operation));
        }
        return instructions;
    }

    /** The padding bytes the model read for a switch instruction. */
    static int paddingBytesOf(Operation operation) {
        if (operation instanceof TableswitchOperation) {
            return ((TableswitchOperation) operation).getPaddingBytes().length;
        }
        return ((LookupswitchOperation) operation).getPaddingBytes().length;
    }

    static String describe(List<Instruction> instructions) {
        StringBuilder sb = new StringBuilder();
        for (Instruction instruction : instructions) {
            sb.append(instruction).append(' ');
        }
        return sb.toString();
    }

    private static void require(boolean condition, int offset, String problem) {
        if (!condition) {
            throw new IllegalArgumentException("code[" + offset + "]: " + problem);
        }
    }

    private static int s32(byte[] code, int offset) {
        return (code[offset] & 0xFF) << 24 | (code[offset + 1] & 0xFF) << 16 | (code[offset + 2] & 0xFF) << 8 | (code[offset + 3] & 0xFF);
    }
}
