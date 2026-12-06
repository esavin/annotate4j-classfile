package annotate4j.classfile.utils;

import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The independent instruction walker against the length table of JVMS §6.5: one sequence per
 * opcode — every defined instruction and the three reserved ones —, the six {@code code[]}
 * arrays of plan section 3.4 with their true boundaries, and the arrays the walker must report
 * as undecodable instead of decoding them wrongly or throwing.
 *
 * @author Eugene Savin
 */
public class InstructionWalkerTest {

    private static final byte RETURN = (byte) 0xB1;
    private static final byte NOP = 0x00;
    private static final byte TABLESWITCH = (byte) 0xAA;
    private static final byte LOOKUPSWITCH = (byte) 0xAB;
    private static final byte WIDE = (byte) 0xC4;

    /**
     * §6.5 opcode by opcode: {@code opcode mnemonic length}, the length being the total number of
     * bytes the instruction takes in {@code code[]} — operands included, {@code wide} at its
     * short form. The three variable-length instructions are marked {@code var}; the test supplies
     * a concrete encoding for each of them.
     */
    private static final String LENGTH_TABLE = """
            00 nop 1
            01 aconst_null 1
            02 iconst_m1 1
            03 iconst_0 1
            04 iconst_1 1
            05 iconst_2 1
            06 iconst_3 1
            07 iconst_4 1
            08 iconst_5 1
            09 lconst_0 1
            0a lconst_1 1
            0b fconst_0 1
            0c fconst_1 1
            0d fconst_2 1
            0e dconst_0 1
            0f dconst_1 1
            10 bipush 2
            11 sipush 3
            12 ldc 2
            13 ldc_w 3
            14 ldc2_w 3
            15 iload 2
            16 lload 2
            17 fload 2
            18 dload 2
            19 aload 2
            1a iload_0 1
            1b iload_1 1
            1c iload_2 1
            1d iload_3 1
            1e lload_0 1
            1f lload_1 1
            20 lload_2 1
            21 lload_3 1
            22 fload_0 1
            23 fload_1 1
            24 fload_2 1
            25 fload_3 1
            26 dload_0 1
            27 dload_1 1
            28 dload_2 1
            29 dload_3 1
            2a aload_0 1
            2b aload_1 1
            2c aload_2 1
            2d aload_3 1
            2e iaload 1
            2f laload 1
            30 faload 1
            31 daload 1
            32 aaload 1
            33 baload 1
            34 caload 1
            35 saload 1
            36 istore 2
            37 lstore 2
            38 fstore 2
            39 dstore 2
            3a astore 2
            3b istore_0 1
            3c istore_1 1
            3d istore_2 1
            3e istore_3 1
            3f lstore_0 1
            40 lstore_1 1
            41 lstore_2 1
            42 lstore_3 1
            43 fstore_0 1
            44 fstore_1 1
            45 fstore_2 1
            46 fstore_3 1
            47 dstore_0 1
            48 dstore_1 1
            49 dstore_2 1
            4a dstore_3 1
            4b astore_0 1
            4c astore_1 1
            4d astore_2 1
            4e astore_3 1
            4f iastore 1
            50 lastore 1
            51 fastore 1
            52 dastore 1
            53 aastore 1
            54 bastore 1
            55 castore 1
            56 sastore 1
            57 pop 1
            58 pop2 1
            59 dup 1
            5a dup_x1 1
            5b dup_x2 1
            5c dup2 1
            5d dup2_x1 1
            5e dup2_x2 1
            5f swap 1
            60 iadd 1
            61 ladd 1
            62 fadd 1
            63 dadd 1
            64 isub 1
            65 lsub 1
            66 fsub 1
            67 dsub 1
            68 imul 1
            69 lmul 1
            6a fmul 1
            6b dmul 1
            6c idiv 1
            6d ldiv 1
            6e fdiv 1
            6f ddiv 1
            70 irem 1
            71 lrem 1
            72 frem 1
            73 drem 1
            74 ineg 1
            75 lneg 1
            76 fneg 1
            77 dneg 1
            78 ishl 1
            79 lshl 1
            7a ishr 1
            7b lshr 1
            7c iushr 1
            7d lushr 1
            7e iand 1
            7f land 1
            80 ior 1
            81 lor 1
            82 ixor 1
            83 lxor 1
            84 iinc 3
            85 i2l 1
            86 i2f 1
            87 i2d 1
            88 l2i 1
            89 l2f 1
            8a l2d 1
            8b f2i 1
            8c f2l 1
            8d f2d 1
            8e d2i 1
            8f d2l 1
            90 d2f 1
            91 i2b 1
            92 i2c 1
            93 i2s 1
            94 lcmp 1
            95 fcmpl 1
            96 fcmpg 1
            97 dcmpl 1
            98 dcmpg 1
            99 ifeq 3
            9a ifne 3
            9b iflt 3
            9c ifge 3
            9d ifgt 3
            9e ifle 3
            9f if_icmpeq 3
            a0 if_icmpne 3
            a1 if_icmplt 3
            a2 if_icmpge 3
            a3 if_icmpgt 3
            a4 if_icmple 3
            a5 if_acmpeq 3
            a6 if_acmpne 3
            a7 goto 3
            a8 jsr 3
            a9 ret 2
            aa tableswitch var
            ab lookupswitch var
            ac ireturn 1
            ad lreturn 1
            ae freturn 1
            af dreturn 1
            b0 areturn 1
            b1 return 1
            b2 getstatic 3
            b3 putstatic 3
            b4 getfield 3
            b5 putfield 3
            b6 invokevirtual 3
            b7 invokespecial 3
            b8 invokestatic 3
            b9 invokeinterface 5
            ba invokedynamic 5
            bb new 3
            bc newarray 2
            bd anewarray 3
            be arraylength 1
            bf athrow 1
            c0 checkcast 3
            c1 instanceof 3
            c2 monitorenter 1
            c3 monitorexit 1
            c4 wide var
            c5 multianewarray 4
            c6 ifnull 3
            c7 ifnonnull 3
            c8 goto_w 5
            c9 jsr_w 5
            ca breakpoint 1
            fe impdep1 1
            ff impdep2 1
            """;

    @DataProvider(name = "lengthTable")
    public Object[][] lengthTable() {
        List<Object[]> rows = new ArrayList<Object[]>();
        for (String line : LENGTH_TABLE.split("\n")) {
            line = line.strip();
            if (line.isEmpty()) {
                continue;
            }
            String[] columns = line.split("\\s+");
            int opcode = Integer.parseInt(columns[0], 16);
            String mnemonic = columns[1];
            byte[] instruction;
            switch (opcode) {
                case 0xAA -> instruction = tableswitch(0, 0, 0);       // 1 + 3 padding + 12 + 4 bytes
                case 0xAB -> instruction = lookupswitch(0, 0);          // 1 + 3 padding + 8 bytes
                case 0xC4 -> instruction = new byte[]{WIDE, 0x15, 0x01, 0x02};   // wide iload: 4 bytes
                default -> {
                    instruction = new byte[Integer.parseInt(columns[2])];
                    for (int i = 1; i < instruction.length; i++) {
                        instruction[i] = (byte) 0xFF;                  // operand bytes: their value does not matter
                    }
                }
            }
            instruction[0] = (byte) opcode;
            rows.add(new Object[]{mnemonic, opcode, instruction});
        }
        return rows.toArray(new Object[][]{});
    }

    @Test
    public void testTheTableCoversEveryOpcodeExactlyOnce() {
        // the fixture itself: 202 defined instructions of §6.5 plus the three reserved opcodes of §6.2
        boolean[] seen = new boolean[256];
        int rows = 0;
        for (Object[] row : lengthTable()) {
            int opcode = (Integer) row[1];
            Assert.assertTrue(opcode <= 0xC9 || opcode == 0xCA || opcode == 0xFE || opcode == 0xFF,
                    "the table lists only defined and reserved opcodes, not " + opcode);
            Assert.assertFalse(seen[opcode], "opcode " + opcode + " is listed twice");
            seen[opcode] = true;
            rows++;
        }
        Assert.assertEquals(rows, 205, "202 instructions and 3 reserved opcodes");
        for (int opcode = 0; opcode <= 0xC9; opcode++) {
            Assert.assertTrue(seen[opcode], "opcode " + opcode + " is missing from the table");
        }
    }

    @Test(dataProvider = "lengthTable")
    public void testEveryOpcodeHasTheLengthOfTheSpecTable(String mnemonic, int opcode, byte[] instruction) {
        byte[] code = concat(instruction, RETURN);
        InstructionWalker.Walk walk = InstructionWalker.walk(code);
        Assert.assertTrue(walk.isDecodable(), mnemonic + ": " + walk);
        Assert.assertEquals(walk.getOffsets(), new int[]{0, instruction.length},
                "the boundaries around " + mnemonic + ": the instruction, then the return right after it");
        Assert.assertEquals(walk.getCount(), 2, mnemonic);
        Assert.assertNull(walk.getProblem(), mnemonic + ": a decodable array has no problem");
        Assert.assertEquals(walk.getProblemOffset(), -1, mnemonic + ": a decodable array has no problem offset");
    }

    /** The six arrays of plan section 3.4, as in {@code audit-tools/OpTrace.java}: the switches with all four true paddings. */
    @DataProvider(name = "planCases")
    public Object[][] planCases() {
        byte[] c1 = new byte[20];   c1[0] = TABLESWITCH;                                      // opcode at 0 -> 3 padding bytes
        byte[] c2 = new byte[20];   c2[0] = (byte) 0xBE; c2[1] = TABLESWITCH;                 // opcode at 1 -> 2 padding bytes
        byte[] c3 = new byte[20];   c3[0] = (byte) 0xBE; c3[1] = (byte) 0xBE; c3[2] = TABLESWITCH;   // opcode at 2 -> 1 padding byte
        byte[] c4 = new byte[24];   c4[0] = WIDE; c4[1] = 0x15; c4[4] = TABLESWITCH;          // opcode at 4 -> 3 padding bytes
        byte[] c5 = new byte[24];   c5[0] = WIDE; c5[1] = (byte) 0x84; c5[6] = TABLESWITCH;   // opcode at 6 -> 1 padding byte
        byte[] c6 = new byte[20];   c6[0] = (byte) 0xBE; c6[1] = (byte) 0xBE; c6[2] = (byte) 0xBE; c6[3] = TABLESWITCH;   // opcode at 3 -> no padding
        return new Object[][]{
                {"1) tableswitch alone at offset 0", c1, new int[]{0}},
                {"2) arraylength, tableswitch at offset 1", c2, new int[]{0, 1}},
                {"3) arraylength x2, tableswitch at offset 2", c3, new int[]{0, 1, 2}},
                {"4) wide iload, tableswitch at offset 4", c4, new int[]{0, 4}},
                {"5) wide iinc, tableswitch at offset 6", c5, new int[]{0, 6}},
                {"6) arraylength x3, tableswitch at offset 3", c6, new int[]{0, 1, 2, 3}},
        };
    }

    @Test(dataProvider = "planCases")
    public void testTheSixArraysOfThePlanHaveTheTrueBoundaries(String title, byte[] code, int[] expectedOffsets) {
        InstructionWalker.Walk walk = InstructionWalker.walk(code);
        Assert.assertTrue(walk.isDecodable(), title + ": " + walk);
        Assert.assertEquals(walk.getOffsets(), expectedOffsets, title);
        Assert.assertEquals(walk.getCount(), expectedOffsets.length, title);
    }

    @Test
    public void testASwitchStartsItsOperandsAtAMultipleOfFourWhateverCameBefore() {
        for (int offset = 0; offset < 12; offset++) {
            int operands = (offset + 4) & ~3;
            byte[] table = concat(tableswitch(offset, -3, 2), RETURN);      // six jump offsets, then the return
            byte[] lookup = concat(lookupswitch(offset, 3), RETURN);         // three match-offset pairs, then the return
            Assert.assertEquals(table.length, operands + 12 + 6 * 4 + 1, "the tableswitch fixture at offset " + offset);
            Assert.assertEquals(lookup.length, operands + 8 + 3 * 8 + 1, "the lookupswitch fixture at offset " + offset);
            for (byte[] code : new byte[][]{table, lookup}) {
                int[] expected = new int[offset + 2];
                for (int i = 0; i <= offset; i++) {
                    expected[i] = i;                                        // the nops, then the switch
                }
                expected[offset + 1] = code.length - 1;                     // then the return
                InstructionWalker.Walk walk = InstructionWalker.walk(code);
                Assert.assertTrue(walk.isDecodable(), walk.toString());
                Assert.assertEquals(walk.getOffsets(), expected, "a switch whose opcode sits at offset " + offset);
            }
        }
    }

    @Test
    public void testTheValueOfThePaddingBytesDoesNotMatter() {
        byte[] code = concat(tableswitch(2, 0, 0), RETURN);
        Assert.assertEquals(code[3], (byte) 0xFF, "the fixture pads with bytes that are not zero");
        Assert.assertEquals(InstructionWalker.walk(code).getOffsets(), new int[]{0, 1, 2, code.length - 1});
    }

    @Test
    public void testEveryInstructionWideModifiesHasItsWideLength() {
        // wide iload, lload, fload, dload, aload, istore, lstore, fstore, dstore, astore, ret: 4 bytes
        for (int modified : new int[]{0x15, 0x16, 0x17, 0x18, 0x19, 0x36, 0x37, 0x38, 0x39, 0x3A, 0xA9}) {
            byte[] code = {WIDE, (byte) modified, 0x01, 0x02, RETURN};
            InstructionWalker.Walk walk = InstructionWalker.walk(code);
            Assert.assertTrue(walk.isDecodable(), "wide " + Integer.toHexString(modified) + ": " + walk);
            Assert.assertEquals(walk.getOffsets(), new int[]{0, 4}, "wide " + Integer.toHexString(modified));
        }
        // wide iinc carries a two-byte index and a two-byte constant: 6 bytes
        byte[] code = {NOP, WIDE, (byte) 0x84, 0x01, 0x02, 0x03, 0x04, RETURN};
        Assert.assertEquals(InstructionWalker.walk(code).getOffsets(), new int[]{0, 1, 7});
    }

    @Test
    public void testAMixedSequenceHasTheBoundariesOfItsInstructions() {
        byte[] code = {
                0x2A,                    //  0 aload_0
                0x10, 0x05,              //  1 bipush 5
                0x60,                    //  3 iadd
                0x3B,                    //  4 istore_1
                (byte) 0xA7, 0x00, 0x05, //  5 goto +5 -> 10
                0x01,                    //  8 aconst_null
                0x57,                    //  9 pop
                RETURN,                  // 10 return
        };
        InstructionWalker.Walk walk = InstructionWalker.walk(code);
        Assert.assertTrue(walk.isDecodable(), walk.toString());
        Assert.assertEquals(walk.getOffsets(), new int[]{0, 1, 3, 4, 5, 8, 9, 10});
        Assert.assertEquals(walk.getCount(), 8);
    }

    @Test
    public void testAnEmptyCodeArrayHasNoInstructions() {
        InstructionWalker.Walk walk = InstructionWalker.walk(new byte[0]);
        Assert.assertTrue(walk.isDecodable());
        Assert.assertEquals(walk.getCount(), 0);
        Assert.assertEquals(walk.getOffsets(), new int[0]);
    }

    @Test
    public void testAnUndefinedOpcodeIsUndecodable() {
        // 203 and 204..253 are neither instructions nor the reserved opcodes of §6.2
        for (int undefined : new int[]{203, 204, 220, 253}) {
            byte[] code = {0x03, (byte) undefined, RETURN};
            InstructionWalker.Walk walk = InstructionWalker.walk(code);
            Assert.assertFalse(walk.isDecodable(), "opcode " + undefined);
            Assert.assertEquals(walk.getProblemOffset(), 1, "opcode " + undefined + ": where the walk stopped");
            Assert.assertEquals(walk.getCount(), 1, "opcode " + undefined + ": the iconst_0 before it was found");
            Assert.assertEquals(walk.getOffsets(), new int[]{0}, "opcode " + undefined);
            Assert.assertTrue(String.valueOf(walk.getProblem()).contains(String.valueOf(undefined)),
                    "opcode " + undefined + ": the problem names it: " + walk);
            Assert.assertTrue(walk.toString().startsWith("undecodable at offset 1: "), "opcode " + undefined + ": " + walk);
        }
    }

    @Test
    public void testWideWithAnOpcodeItDoesNotModifyIsUndecodable() {
        for (int notModified : new int[]{0x00, 0x11, 0x85, 0xB1, 0xC4, 0xAA, 0xCA, 0xFF}) {
            byte[] code = {WIDE, (byte) notModified, 0x01, 0x02, 0x03, 0x04, RETURN};
            InstructionWalker.Walk walk = InstructionWalker.walk(code);
            Assert.assertFalse(walk.isDecodable(), "wide followed by opcode " + notModified);
            Assert.assertEquals(walk.getProblemOffset(), 0, "wide followed by opcode " + notModified);
            Assert.assertEquals(walk.getCount(), 0, "wide followed by opcode " + notModified);
        }
    }

    @Test
    public void testAnInstructionCutByTheEndOfTheArrayIsUndecodable() {
        byte[][] instructions = {
                {0x10, 0x05},                                   // bipush
                {0x11, 0x05, 0x06},                             // sipush
                {(byte) 0xB2, 0x00, 0x01},                      // getstatic
                {(byte) 0xB9, 0x00, 0x01, 0x02, 0x00},          // invokeinterface
                {WIDE, 0x15, 0x01, 0x02},                       // wide iload
                {WIDE, (byte) 0x84, 0x01, 0x02, 0x03, 0x04},    // wide iinc
        };
        for (byte[] instruction : instructions) {
            for (int cut = 1; cut < instruction.length; cut++) {
                byte[] code = concat(new byte[]{0x01}, Arrays.copyOf(instruction, cut));   // aconst_null, then the cut instruction
                InstructionWalker.Walk walk = InstructionWalker.walk(code);
                Assert.assertFalse(walk.isDecodable(), "an instruction of " + instruction.length + " bytes cut to " + cut);
                Assert.assertEquals(walk.getProblemOffset(), 1, "an instruction of " + instruction.length + " bytes cut to " + cut);
                Assert.assertEquals(walk.getOffsets(), new int[]{0}, "the aconst_null before it is found");
            }
        }
        // a wide at the very last byte: the opcode it modifies is missing
        Assert.assertFalse(InstructionWalker.walk(new byte[]{WIDE}).isDecodable());
        Assert.assertFalse(InstructionWalker.walk(new byte[]{NOP, WIDE}).isDecodable());
    }

    @Test
    public void testEveryCutInsideASwitchIsUndecodable() {
        assertEveryCutInsideTheSwitchIsUndecodable("tableswitch", tableswitch(3, 0, 2));    // three nops, then the switch
        assertEveryCutInsideTheSwitchIsUndecodable("lookupswitch", lookupswitch(3, 2));
    }

    /**
     * The array is the instruction followed by a {@code return}. Every prefix that keeps at least
     * one byte of the switch, but not all of them, stops the walk at the opcode of the switch.
     */
    private static void assertEveryCutInsideTheSwitchIsUndecodable(String mnemonic, byte[] instruction) {
        byte[] whole = concat(instruction, RETURN);
        int switchOffset = 3;
        int switchEnd = whole.length - 1;
        Assert.assertTrue(InstructionWalker.walk(whole).isDecodable(), mnemonic + ": the whole array");
        for (int cut = switchOffset + 1; cut < switchEnd; cut++) {
            InstructionWalker.Walk walk = InstructionWalker.walk(Arrays.copyOf(whole, cut));
            Assert.assertFalse(walk.isDecodable(), mnemonic + ", the array cut to " + cut + " bytes");
            Assert.assertEquals(walk.getProblemOffset(), switchOffset, mnemonic + ", the array cut to " + cut + " bytes");
            Assert.assertEquals(walk.getOffsets(), new int[]{0, 1, 2}, mnemonic + ", the three nops before the switch are found");
        }
        // right after the switch the walk is fine again, with or without the return
        Assert.assertEquals(InstructionWalker.walk(Arrays.copyOf(whole, switchEnd)).getCount(), 4, mnemonic);
        Assert.assertEquals(InstructionWalker.walk(whole).getCount(), 5, mnemonic);
    }

    @Test
    public void testASwitchWhoseOperandsContradictTheSpecIsUndecodable() {
        // tableswitch: "The value low must be less than or equal to high"
        InstructionWalker.Walk walk = InstructionWalker.walk(tableswitch(0, 1, 0));
        Assert.assertFalse(walk.isDecodable(), walk.toString());
        Assert.assertEquals(walk.getProblemOffset(), 0);
        Assert.assertEquals(walk.getCount(), 0);
        // a table of 2^32 entries does not fit in any code[]: the count must not wrap around into a small one
        byte[] hugeTable = tableswitch(0, 0, -1);                // no jump offsets: the 16 bytes opcode, padding, default, low, high
        putInt(hugeTable, 8, Integer.MIN_VALUE);
        putInt(hugeTable, 12, Integer.MAX_VALUE);
        walk = InstructionWalker.walk(hugeTable);
        Assert.assertFalse(walk.isDecodable(), walk.toString());
        Assert.assertEquals(walk.getCount(), 0);
        // a single entry at either end of the int range is a plain one-entry table
        Assert.assertTrue(InstructionWalker.walk(tableswitch(0, Integer.MIN_VALUE, Integer.MIN_VALUE)).isDecodable());
        Assert.assertTrue(InstructionWalker.walk(tableswitch(0, Integer.MAX_VALUE, Integer.MAX_VALUE)).isDecodable());

        // lookupswitch: "The npairs must be greater than or equal to 0"
        walk = InstructionWalker.walk(lookupswitch(0, -1));
        Assert.assertFalse(walk.isDecodable(), walk.toString());
        Assert.assertEquals(walk.getProblemOffset(), 0);
        Assert.assertEquals(walk.getCount(), 0);
        byte[] hugeLookup = lookupswitch(0, 0);                  // the 12 bytes opcode, padding, default, npairs
        putInt(hugeLookup, 8, Integer.MAX_VALUE);
        Assert.assertFalse(InstructionWalker.walk(hugeLookup).isDecodable(),
                "8 bytes per pair times 2^31 - 1 pairs do not fit in any code[]");
        Assert.assertTrue(InstructionWalker.walk(lookupswitch(0, 0)).isDecodable(), "npairs = 0 is allowed");
    }

    @Test(timeOut = 10000)
    public void testAWalkOfAHugeArrayEnds() {
        byte[] code = new byte[65535];                            // the largest code[] a class file allows
        InstructionWalker.Walk walk = InstructionWalker.walk(code);
        Assert.assertTrue(walk.isDecodable());
        Assert.assertEquals(walk.getCount(), 65535);
        Assert.assertEquals(walk.getOffsets().length, 65535);
        Assert.assertEquals(walk.getOffsets()[65534], 65534);
    }

    /**
     * A tableswitch whose opcode sits at {@code opcodeOffset}: {@code nop} bytes before it, padding
     * of {@code 0xFF}, then default, low, high and one jump offset per value from low to high
     * (none when low is above high).
     */
    private static byte[] tableswitch(int opcodeOffset, int low, int high) {
        int operands = (opcodeOffset + 4) & ~3;                   // after 0–3 padding bytes, at a multiple of 4
        int entries = Math.max(high - low + 1, 0);
        byte[] code = new byte[operands + 12 + 4 * entries];
        Arrays.fill(code, 0, opcodeOffset, NOP);
        code[opcodeOffset] = TABLESWITCH;
        Arrays.fill(code, opcodeOffset + 1, operands, (byte) 0xFF);
        putInt(code, operands, -operands);                        // default
        putInt(code, operands + 4, low);
        putInt(code, operands + 8, high);
        for (int i = 0; i < entries; i++) {
            putInt(code, operands + 12 + 4 * i, 0);
        }
        return code;
    }

    /**
     * A lookupswitch whose opcode sits at {@code opcodeOffset}: {@code nop} bytes before it, padding
     * of {@code 0xFF}, then default, npairs and {@code npairs} match-offset pairs (none when npairs is negative).
     */
    private static byte[] lookupswitch(int opcodeOffset, int npairs) {
        int operands = (opcodeOffset + 4) & ~3;
        byte[] code = new byte[operands + 8 + 8 * Math.max(npairs, 0)];
        Arrays.fill(code, 0, opcodeOffset, NOP);
        code[opcodeOffset] = LOOKUPSWITCH;
        Arrays.fill(code, opcodeOffset + 1, operands, (byte) 0xFF);
        putInt(code, operands, -operands);                        // default
        putInt(code, operands + 4, npairs);
        for (int i = 0; i < npairs; i++) {
            putInt(code, operands + 8 + 8 * i, i);                // match
        }
        return code;
    }

    private static void putInt(byte[] code, int offset, int value) {
        code[offset] = (byte) (value >>> 24);
        code[offset + 1] = (byte) (value >>> 16);
        code[offset + 2] = (byte) (value >>> 8);
        code[offset + 3] = (byte) value;
    }

    private static byte[] concat(byte[] first, byte last) {
        return concat(first, new byte[]{last});
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] code = new byte[first.length + second.length];
        System.arraycopy(first, 0, code, 0, first.length);
        System.arraycopy(second, 0, code, first.length, second.length);
        return code;
    }
}
