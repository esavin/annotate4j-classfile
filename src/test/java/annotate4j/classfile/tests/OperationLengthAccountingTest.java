package annotate4j.classfile.tests;

import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.WideOperation;
import annotate4j.core.bin.annotation.FieldOrder;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every instruction class must advance the position counter of {@link OperationList} by exactly
 * the length of its instruction in JVMS §6.5. The counter exists for one purpose: the padding
 * of {@code tableswitch} and {@code lookupswitch} is computed from it, so a wrong sum
 * desynchronizes the first switch that follows the instruction in the same method — the read
 * then ends in the middle of an instruction or, worse, produces a plausible but wrong list.
 * The counter is driven the way the loader drives it: an instance of the class that the dispatch
 * table of {@link Operation} maps the opcode to is created and its setters are called in
 * {@code @FieldOrder} order with dummy operands. {@code wide} is switched twice — the class of
 * the dispatch table reads the inner opcode, its inheritor reads the operands and receives the
 * inner opcode again through the setters when the class switch copies the fields of the parent —
 * so both levels are driven.
 *
 * @author Eugene Savin
 */
public class OperationLengthAccountingTest {

    private static final int TABLESWITCH = 170;
    private static final int LOOKUPSWITCH = 171;
    private static final int WIDE = 196;
    private static final int IINC = 132;

    /** The opcodes {@code wide} modifies: loads, stores and {@code ret} take format 1, {@code iinc} format 2. */
    private static final int[] WIDE_INNER_OPCODES = {21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, IINC};

    @Test
    public void testEveryOpcodeAdvancesThePositionCounterByItsLength() throws Exception {
        Field dispatchField = Operation.class.getDeclaredField("m");
        dispatchField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Byte, Class<? extends Operation>> dispatch = (Map<Byte, Class<? extends Operation>>) dispatchField.get(null);
        Map<Integer, Integer> lengths = lengthsOfTheSpecification();

        List<String> mismatches = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<Byte, Class<? extends Operation>> entry : new TreeMap<>(dispatch).entrySet()) {
            int opcode = entry.getKey() & 0xFF;
            Class<? extends Operation> instructionClass = entry.getValue();
            if (opcode == WIDE) {
                for (int innerOpcode : WIDE_INNER_OPCODES) {
                    StringBuilder detail = new StringBuilder("WideOperation (opcode 196) with inner opcode " + innerOpcode);
                    WideOperation wide = new WideOperation();
                    wide.setInnerOpcode((byte) innerOpcode);
                    OperationList.setCodePosition(0);
                    int accounted = drive(instructionClass, innerOpcode, detail) + drive(wide.getInheritor(), innerOpcode, detail);
                    checked++;
                    int expected = innerOpcode == IINC ? 6 : 4;
                    if (accounted != expected) {
                        mismatches.add(detail + ": the counter advanced by " + accounted + ", the instruction is "
                                + expected + " byte(s) long");
                    }
                }
                continue;
            }
            StringBuilder detail = new StringBuilder(instructionClass.getSimpleName() + " (opcode " + opcode + ")");
            OperationList.setCodePosition(0);
            int accounted = drive(instructionClass, null, detail);
            int expected;
            if (opcode == TABLESWITCH) {
                // opcode, 3 padding bytes (the switch starts at offset 0), default, low, high, one jump offset
                expected = 1 + 3 + 4 * 3 + 4 * 1;
            } else if (opcode == LOOKUPSWITCH) {
                // opcode, 3 padding bytes, default, npairs, one int of the match-offset array
                expected = 1 + 3 + 4 * 2 + 4 * 1;
            } else {
                expected = lengths.get(opcode);
                Assert.assertTrue(expected > 0, "the expected length of opcode " + opcode + " is not in the table");
            }
            checked++;
            if (accounted != expected) {
                mismatches.add(detail + ": the counter advanced by " + accounted + ", the instruction is "
                        + expected + " byte(s) long");
            }
        }
        // 0..202 plus the reserved 254 and 255: one entry per opcode; wide is checked once per inner opcode
        Assert.assertEquals(dispatch.size(), 205, "every opcode of the dispatch table is checked");
        Assert.assertEquals(checked, dispatch.size() - 1 + WIDE_INNER_OPCODES.length, "every opcode is checked");
        Assert.assertTrue(mismatches.isEmpty(), "length-accounting mismatches=" + mismatches.size() + " of "
                + checked + " checked:\n" + String.join("\n", mismatches));
    }

    /**
     * Calls the constructor and the setters of the {@code @FieldOrder} fields of
     * {@code instructionClass} in order, the way the loader does, and returns how far the
     * position counter advanced.
     */
    private static int drive(Class<? extends Operation> instructionClass, Integer innerOpcode, StringBuilder detail)
            throws Exception {
        int start = OperationList.getCodePosition();
        int before = start;
        Operation instance = instructionClass.getDeclaredConstructor().newInstance();
        detail.append(": ").append(instructionClass.getSimpleName()).append(".constructor+")
                .append(OperationList.getCodePosition() - before);
        List<Field> fields = new ArrayList<>();
        for (Class<?> k = instructionClass; k != Operation.class && k != null; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (f.isAnnotationPresent(FieldOrder.class)) {
                    fields.add(f);
                }
            }
        }
        fields.sort(Comparator.comparingInt(f -> f.getAnnotation(FieldOrder.class).index()));
        for (Field f : fields) {
            String setter = "set" + Character.toUpperCase(f.getName().charAt(0)) + f.getName().substring(1);
            Method setterMethod = null;
            for (Method m : instructionClass.getMethods()) {
                if (m.getName().equals(setter) && m.getParameterCount() == 1) {
                    setterMethod = m;
                }
            }
            Assert.assertNotNull(setterMethod, "no setter for field " + f.getName() + " of " + instructionClass.getName());
            before = OperationList.getCodePosition();
            setterMethod.invoke(instance, operand(f, innerOpcode));
            detail.append(' ').append(setter).append('+').append(OperationList.getCodePosition() - before);
        }
        return OperationList.getCodePosition() - start;
    }

    private static Object operand(Field f, Integer innerOpcode) {
        if (f.getName().equals("innerOpcode")) {
            return innerOpcode.byteValue();
        }
        Class<?> t = f.getType();
        if (t == byte.class || t == Byte.class) return (byte) 0;
        if (t == short.class || t == Short.class) return (short) 0;
        if (t == int.class || t == Integer.class) return 0;
        if (t == long.class || t == Long.class) return 0L;
        if (t == int[].class) return new int[1];
        if (t.isArray()) return Array.newInstance(t.getComponentType(), 0);
        if (t == List.class) return new ArrayList<>();
        throw new IllegalStateException("no dummy operand for " + t);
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
}
