package annotate4j.classfile.utils;

import java.util.Arrays;
import java.util.Objects;

/**
 * Decodes the {@code code[]} array of a {@code Code} attribute into the offsets of its
 * instructions, going by the length table of the JVM specification, §6.5, and by nothing
 * else: the walker reads the raw bytes and uses no code of the instruction model
 * ({@code structure.operation}), so that the two can be compared — a list of the model that
 * does not agree with a walk of the same array is silently wrong.
 * <p>
 * The walk never throws. An array it cannot decode — an undefined opcode, an instruction
 * that runs past the end of the array, a {@code tableswitch} with {@code low > high}, a
 * {@code lookupswitch} with a negative {@code npairs}, a {@code wide} that modifies an
 * instruction it does not apply to — is reported as {@code undecodable at offset N}
 * together with the instructions found before the problem.
 * <p>
 * The three reserved opcodes of §6.2 — {@code breakpoint} (202), {@code impdep1} (254) and
 * {@code impdep2} (255) — have no operands and are one byte long; the other values between
 * 203 and 253 are undefined.
 *
 * @author Eugene Savin
 */
public final class InstructionWalker {

    private final static int TABLESWITCH = 0xAA;
    private final static int LOOKUPSWITCH = 0xAB;
    private final static int WIDE = 0xC4;
    private final static int IINC = 0x84;

    /**
     * The length in bytes of every instruction whose length does not depend on its operands,
     * by opcode. The three instructions of variable length and the undefined opcodes hold 0.
     */
    private final static int[] LENGTHS = new int[256];

    static {
        // one byte: every instruction from nop (0x00) to jsr_w (0xC9) whose Format in §6.5 is
        // the mnemonic alone, apart from the opcodes given another length below
        for (int opcode = 0x00; opcode <= 0xC9; opcode++) {
            LENGTHS[opcode] = 1;
        }
        // the opcode and one byte: bipush, ldc, iload, lload, fload, dload, aload,
        // istore, lstore, fstore, dstore, astore, ret, newarray
        lengths(2, 0x10, 0x12, 0x15, 0x16, 0x17, 0x18, 0x19, 0x36, 0x37, 0x38, 0x39, 0x3A, 0xA9, 0xBC);
        // the opcode and two bytes: sipush, ldc_w, ldc2_w, iinc, the sixteen conditional
        // branches from ifeq (0x99) to if_acmpne (0xA6), goto, jsr, getstatic, putstatic,
        // getfield, putfield, invokevirtual, invokespecial, invokestatic, new, anewarray,
        // checkcast, instanceof, ifnull, ifnonnull
        lengths(3, 0x11, 0x13, 0x14, 0x84);
        lengthRange(3, 0x99, 0xA6);
        lengths(3, 0xA7, 0xA8, 0xB2, 0xB3, 0xB4, 0xB5, 0xB6, 0xB7, 0xB8, 0xBB, 0xBD, 0xC0, 0xC1, 0xC6, 0xC7);
        // the opcode and three bytes: multianewarray
        lengths(4, 0xC5);
        // the opcode and four bytes: invokeinterface, invokedynamic, goto_w, jsr_w
        lengths(5, 0xB9, 0xBA, 0xC8, 0xC9);
        // tableswitch (0xAA), lookupswitch (0xAB) and wide (0xC4) take as many bytes as their
        // operands say: the walk below reads them operand by operand, so they keep the 0
        // the reserved opcodes of §6.2 have no operands: breakpoint, impdep1, impdep2
        lengths(1, 0xCA, 0xFE, 0xFF);
        // 0xCB to 0xFD are undefined and keep the 0, which the walk reports
    }

    /** Gives every listed opcode the same length. */
    private static void lengths(int length, int... opcodes) {
        for (int opcode : opcodes) {
            LENGTHS[opcode] = length;
        }
    }

    /** Gives every opcode from {@code first} to {@code last} inclusive the same length. */
    private static void lengthRange(int length, int first, int last) {
        for (int opcode = first; opcode <= last; opcode++) {
            LENGTHS[opcode] = length;
        }
    }

    private InstructionWalker() {
    }

    /**
     * Walks a {@code code[]} array from its first byte to its last.
     *
     * @param code the bytes of a {@code Code} attribute, not {@code null}
     * @return the offsets of the instructions, or the place where the walk had to stop
     */
    public static Walk walk(byte[] code) {
        Objects.requireNonNull(code, "code");
        int[] offsets = new int[code.length];
        int count = 0;
        int position = 0;
        while (position < code.length) {
            int opcode = code[position] & 0xFF;
            long end = position + LENGTHS[opcode];      // just past the instruction
            String problem = null;
            if (opcode == TABLESWITCH || opcode == LOOKUPSWITCH) {
                // between the opcode and the operands sit 0 to 3 bytes of padding, so that the
                // operands start at a multiple of four from the start of code[]
                int operands = (position + 4) & ~3;
                boolean table = opcode == TABLESWITCH;
                // tableswitch reads default, low, high; lookupswitch reads default, npairs
                int header = table ? 12 : 8;
                if (operands + header > code.length) {
                    problem = name(opcode) + " is cut short: its operands start at offset " + operands
                            + " and need " + header + " bytes, but code[] has " + code.length + " bytes";
                } else {
                    int low = table ? int32(code, operands + 4) : 0;
                    int high = table ? int32(code, operands + 8) : 0;
                    int npairs = table ? 0 : int32(code, operands + 4);
                    if (table ? high < low : npairs < 0) {       // the spec: low <= high, npairs >= 0
                        problem = table
                                ? "tableswitch with low " + low + " above high " + high
                                : "lookupswitch with negative npairs " + npairs;
                    } else {
                        // then high - low + 1 offsets of four bytes, or npairs pairs of eight bytes
                        long entries = table ? (long) high - low + 1 : npairs;
                        end = operands + header + entries * (table ? 4 : 8);
                    }
                }
            } else if (opcode == WIDE) {
                // wide takes the opcode of the instruction it modifies and a two-byte index:
                // four bytes for the loads, the stores and ret, six for iinc with its two-byte constant
                if (position + 1 >= code.length) {
                    problem = "wide at the last byte of code[]: the opcode it modifies is missing";
                } else {
                    int modified = code[position + 1] & 0xFF;
                    boolean loadStoreOrRet = (modified >= 0x15 && modified <= 0x19) || (modified >= 0x36 && modified <= 0x3A)
                            || modified == 0xA9;
                    if (modified == IINC) {
                        end = position + 6;
                    } else if (loadStoreOrRet) {
                        end = position + 4;
                    } else {
                        problem = "wide followed by opcode " + modified + ", which it does not modify";
                    }
                }
            } else if (LENGTHS[opcode] == 0) {
                problem = "undefined opcode " + opcode;
            }
            if (problem == null && end > code.length) {
                problem = "an instruction of " + (end - position) + " bytes at offset " + position
                        + " does not fit in code[] of " + code.length + " bytes";
            }
            if (problem != null) {
                return new Walk(Arrays.copyOf(offsets, count), position, problem);
            }
            offsets[count++] = position;
            position = (int) end;
        }
        return new Walk(count == offsets.length ? offsets : Arrays.copyOf(offsets, count), -1, null);
    }

    /** The four bytes at {@code offset} as the signed 32-bit value the specification calls for. */
    private static int int32(byte[] code, int offset) {
        return (code[offset] & 0xFF) << 24 | (code[offset + 1] & 0xFF) << 16 | (code[offset + 2] & 0xFF) << 8 | (code[offset + 3] & 0xFF);
    }

    private static String name(int opcode) {
        return opcode == TABLESWITCH ? "tableswitch" : "lookupswitch";
    }

    /**
     * The outcome of one {@link InstructionWalker#walk(byte[])}: either the offsets of all
     * instructions of the array, or the instructions found before an undecodable one and the
     * reason. Immutable.
     */
    public static final class Walk {

        private final int[] offsets;
        private final int problemOffset;
        private final String problem;

        private Walk(int[] offsets, int problemOffset, String problem) {
            this.offsets = offsets;
            this.problemOffset = problemOffset;
            this.problem = problem;
        }

        /**
         * True when the array was decoded to its last byte; false when an instruction at
         * {@link #getProblemOffset()} stopped the walk.
         */
        public boolean isDecodable() {
            return problem == null;
        }

        /**
         * The start offset in {@code code[]} of every instruction: strictly increasing, the
         * first one is 0. When the walk stopped, the instructions before the problem.
         */
        public int[] getOffsets() {
            return offsets;
        }

        /** The number of entries in {@link #getOffsets()}. */
        public int getCount() {
            return offsets.length;
        }

        /** The offset of the instruction that stopped the walk, -1 when the array is decodable. */
        public int getProblemOffset() {
            return problemOffset;
        }

        /** Why the walk stopped, {@code null} when the array is decodable. */
        public String getProblem() {
            return problem;
        }

        @Override
        public String toString() {
            if (problem == null) {
                return offsets.length + " instructions";
            }
            return "undecodable at offset " + problemOffset + ": " + problem
                    + " (" + offsets.length + " instructions before it)";
        }
    }
}
