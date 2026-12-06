package annotate4j.classfile.utils;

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

    private InstructionWalker() {
    }

    /**
     * Walks a {@code code[]} array from its first byte to its last.
     *
     * @param code the bytes of a {@code Code} attribute, not {@code null}
     * @return the offsets of the instructions, or the place where the walk had to stop
     */
    public static Walk walk(byte[] code) {
        throw new UnsupportedOperationException("InstructionWalker.walk is not implemented yet");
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
