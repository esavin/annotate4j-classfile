package annotate4j.classfile.tests;

import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.FieldRefInfo;
import annotate4j.classfile.structure.constantpool.MethodRefInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.AnewarrayOperation;
import annotate4j.classfile.structure.operation.CheckcastOperation;
import annotate4j.classfile.structure.operation.GetfieldOperation;
import annotate4j.classfile.structure.operation.GetstaticOperation;
import annotate4j.classfile.structure.operation.InstanceofOperation;
import annotate4j.classfile.structure.operation.InvokeDynamicOperation;
import annotate4j.classfile.structure.operation.InvokeinterfaceOperation;
import annotate4j.classfile.structure.operation.InvokespecialOperation;
import annotate4j.classfile.structure.operation.InvokestaticOperation;
import annotate4j.classfile.structure.operation.InvokevirtualOperation;
import annotate4j.classfile.structure.operation.Ldc2WOperation;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.LdcWOperation;
import annotate4j.classfile.structure.operation.MultianewarrayOperation;
import annotate4j.classfile.structure.operation.NewOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.PutfieldOperation;
import annotate4j.classfile.structure.operation.PutstaticOperation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * An operand that is a constant pool index is a {@code u1} in a {@code byte} or a {@code u2}
 * in a {@code short} (JVMS §6.5), but the model stores it signed: an index of 128 and above
 * is a negative {@code byte}, an index of 32768 and above a negative {@code short}, and a
 * representation that uses it unmasked asks the pool for a negative position — {@code ldc}
 * with an index of 128 and above threw {@code IndexOutOfBoundsException} for 151 362
 * instructions of the JDK image (plan task 2.5, section 3.4 of the plan). Against a synthetic
 * pool of {@value #POOL_SIZE} entries this test calls {@code toString()} of every instruction
 * class that has a pool operand, with operands at 128 and 32768 and above, and checks that
 * the text names the entry of the unsigned index: the entry it resolves, or — for the
 * instructions that print the operand itself ({@code ldc_w}, {@code putstatic},
 * {@code putfield}, {@code anewarray}, {@code checkcast}, {@code instanceof},
 * {@code multianewarray}) — the unsigned value, not the negative number the signed
 * {@code short} shows (plan task 5.2, a leftover of stage 2).
 *
 * @author Eugene Savin
 */
public class UnsignedPoolIndexTest {

    private static final int POOL_SIZE = 40000;

    // the low cluster: a class com/example/C with a method name()V, and a string "hello"
    private static final int UTF_NAME = 1;                 // "name"
    private static final int UTF_DESCRIPTOR = 2;           // "()V"
    private static final int UTF_CLASS_NAME = 3;           // "com/example/C"
    private static final int CLASS = 4;                    // ClassInfo -> UTF_CLASS_NAME
    private static final int NAME_AND_TYPE = 5;            // NameAndTypeInfo -> UTF_NAME, UTF_DESCRIPTOR
    private static final int UTF_HELLO = 6;                // "hello"

    // the high cluster: the same shape at indices above 32767, where a short turns negative
    private static final int HIGH_UTF_NAME = 33001;        // "highName"
    private static final int HIGH_UTF_DESCRIPTOR = 33002;  // "(I)V"
    private static final int HIGH_UTF_CLASS_NAME = 33003;  // "org/example/High"
    private static final int HIGH_CLASS = 33004;           // ClassInfo -> HIGH_UTF_CLASS_NAME
    private static final int HIGH_NAME_AND_TYPE = 33005;   // NameAndTypeInfo -> HIGH_UTF_NAME, HIGH_UTF_DESCRIPTOR
    private static final int HIGH_METHOD_REF = 33006;      // MethodRefInfo -> HIGH_CLASS, HIGH_NAME_AND_TYPE
    private static final int HIGH_FIELD_REF = 33007;       // FieldRefInfo -> HIGH_CLASS, HIGH_NAME_AND_TYPE
    private static final int LAST_FIELD_REF = POOL_SIZE;   // FieldRefInfo at the last valid index

    /** The boundary values as the signed operands the model stores. */
    private static final int[] U1_INDICES = {128, 200, 255};
    private static final int[] U2_INDICES = {32767, 32768, HIGH_FIELD_REF, LAST_FIELD_REF};

    /**
     * Every instruction class with a pool operand, with the operands that are negative in a
     * signed {@code byte} or {@code short}: {@code toString()} resolves the entry of the
     * unsigned index and does not throw.
     */
    @Test
    public void testEveryPoolIndexingInstructionResolvesItsUnsignedIndex() {
        List<ConstantPoolItem> pool = pool();
        List<String> failures = new ArrayList<>();

        // ldc: the index is a u1 in a byte; the entry is a String_info that names a Utf8
        for (int index : U1_INDICES) {
            LdcOperation ldc = new LdcOperation();
            ldc.setConstantPoolList(pool);
            ldc.setIndex((byte) index);
            expect(failures, "ldc #" + index, ldc, index == 200 ? "highName" : "hello");
        }

        // the u2 instructions: the operand is a negative short from 32768 on
        for (int index : U2_INDICES) {
            GetstaticOperation getstatic = new GetstaticOperation();
            getstatic.setConstantPoolList(pool);
            getstatic.setIndex((short) index);
            expect(failures, "getstatic #" + index, getstatic, index == HIGH_FIELD_REF ? "highName" : "name");
        }

        LdcWOperation ldcW = new LdcWOperation();
        ldcW.setConstantPoolList(pool);
        ldcW.setIndex((short) HIGH_METHOD_REF);
        expect(failures, "ldc_w #" + HIGH_METHOD_REF, ldcW, String.valueOf(HIGH_METHOD_REF));

        Ldc2WOperation ldc2W = new Ldc2WOperation();
        ldc2W.setConstantPoolList(pool);
        ldc2W.setIndex((short) LAST_FIELD_REF);
        expect(failures, "ldc2_w #" + LAST_FIELD_REF, ldc2W);

        GetfieldOperation getfield = new GetfieldOperation();
        getfield.setConstantPoolList(pool);
        getfield.setIndex((short) HIGH_FIELD_REF);
        expect(failures, "getfield #" + HIGH_FIELD_REF, getfield, "org.example.High", "highName (I)V");

        PutstaticOperation putstatic = new PutstaticOperation();
        putstatic.setConstantPoolList(pool);
        putstatic.setIndex((short) LAST_FIELD_REF);
        expect(failures, "putstatic #" + LAST_FIELD_REF, putstatic, String.valueOf(LAST_FIELD_REF));

        PutfieldOperation putfield = new PutfieldOperation();
        putfield.setConstantPoolList(pool);
        putfield.setIndex((short) HIGH_FIELD_REF);
        expect(failures, "putfield #" + HIGH_FIELD_REF, putfield, String.valueOf(HIGH_FIELD_REF));

        InvokevirtualOperation invokevirtual = new InvokevirtualOperation();
        invokevirtual.setConstantPoolList(pool);
        invokevirtual.setIndex((short) HIGH_METHOD_REF);
        expect(failures, "invokevirtual #" + HIGH_METHOD_REF, invokevirtual, "org.example.High", "highName (I)V");

        InvokespecialOperation invokespecial = new InvokespecialOperation();
        invokespecial.setConstantPoolList(pool);
        invokespecial.setIndex((short) HIGH_METHOD_REF);
        expect(failures, "invokespecial #" + HIGH_METHOD_REF, invokespecial, "highName (I)V");

        InvokestaticOperation invokestatic = new InvokestaticOperation();
        invokestatic.setConstantPoolList(pool);
        invokestatic.setIndex((short) HIGH_METHOD_REF);
        expect(failures, "invokestatic #" + HIGH_METHOD_REF, invokestatic, "org.example.High", "highName (I)V");

        InvokeinterfaceOperation invokeinterface = new InvokeinterfaceOperation();
        invokeinterface.setConstantPoolList(pool);
        invokeinterface.setIndex((short) HIGH_METHOD_REF);
        expect(failures, "invokeinterface #" + HIGH_METHOD_REF, invokeinterface, "org.example.High", "highName (I)V");

        InvokeDynamicOperation invokedynamic = new InvokeDynamicOperation();
        invokedynamic.setConstantPoolList(pool);
        invokedynamic.setIndex((short) HIGH_METHOD_REF);
        expect(failures, "invokedynamic #" + HIGH_METHOD_REF, invokedynamic, "#" + HIGH_METHOD_REF);

        NewOperation newOperation = new NewOperation();
        newOperation.setConstantPoolList(pool);
        newOperation.setIndex((short) HIGH_CLASS);
        expect(failures, "new #" + HIGH_CLASS, newOperation, "org.example.High");

        AnewarrayOperation anewarray = new AnewarrayOperation();
        anewarray.setConstantPoolList(pool);
        anewarray.setIndex((short) HIGH_CLASS);
        expect(failures, "anewarray #" + HIGH_CLASS, anewarray, String.valueOf(HIGH_CLASS));

        CheckcastOperation checkcast = new CheckcastOperation();
        checkcast.setConstantPoolList(pool);
        checkcast.setIndex((short) HIGH_CLASS);
        expect(failures, "checkcast #" + HIGH_CLASS, checkcast, String.valueOf(HIGH_CLASS));

        InstanceofOperation instanceofOperation = new InstanceofOperation();
        instanceofOperation.setConstantPoolList(pool);
        instanceofOperation.setIndex((short) HIGH_CLASS);
        expect(failures, "instanceof #" + HIGH_CLASS, instanceofOperation, String.valueOf(HIGH_CLASS));

        MultianewarrayOperation multianewarray = new MultianewarrayOperation();
        multianewarray.setConstantPoolList(pool);
        multianewarray.setIndex((short) HIGH_CLASS);
        expect(failures, "multianewarray #" + HIGH_CLASS, multianewarray, String.valueOf(HIGH_CLASS));

        Assert.assertTrue(failures.isEmpty(), failures.size() + " instruction representations failed:\n"
                + String.join("\n", failures));
    }

    /** The unsigned accessors of {@code Operation} itself, at the boundaries. */
    @Test
    public void testTheUnsignedAccessorsOfOperation() {
        List<ConstantPoolItem> pool = pool();
        Operation operation = new Operation();
        operation.setConstantPoolList(pool);
        Assert.assertSame(operation.getConstantPoolEntry((short) LAST_FIELD_REF), pool.get(LAST_FIELD_REF - 1),
                "the index " + LAST_FIELD_REF + " is a negative short and names the last entry of the pool");
        Assert.assertSame(operation.getConstantPoolEntry((short) 128), pool.get(127), "the index 128 of a byte-wide operand");
        Assert.assertEquals(operation.getClassName((short) HIGH_CLASS), "org.example.High");
        Assert.assertEquals(operation.getCommonSignature((short) HIGH_METHOD_REF), "highName (I)V");
    }

    /** Calls {@code toString()} and expects the text to hold every fragment; records a throw or a missing fragment. */
    private static void expect(List<String> failures, String title, Operation operation, String... fragments) {
        String text;
        try {
            text = operation.toString();
        } catch (RuntimeException e) {
            failures.add(title + ": toString() threw " + e);
            return;
        }
        for (String fragment : fragments) {
            if (fragment != null && !text.contains(fragment)) {
                failures.add(title + ": toString() is \"" + text + "\", it does not mention \"" + fragment + "\"");
            }
        }
    }

    /**
     * A pool of {@value #POOL_SIZE} entries: the low cluster at 1..6, the high cluster at
     * 33001..33008 — above 32767, where a signed {@code short} turns negative — a
     * {@code Fieldref} at the last index, and a filler everywhere else.
     */
    private static List<ConstantPoolItem> pool() {
        List<ConstantPoolItem> pool = new ArrayList<>(Collections.nCopies(POOL_SIZE, utf("filler")));
        set(pool, UTF_NAME, utf("name"));
        set(pool, UTF_DESCRIPTOR, utf("()V"));
        set(pool, UTF_CLASS_NAME, utf("com/example/C"));
        set(pool, CLASS, classInfo(UTF_CLASS_NAME));
        set(pool, NAME_AND_TYPE, nameAndType(UTF_NAME, UTF_DESCRIPTOR));
        set(pool, UTF_HELLO, utf("hello"));
        set(pool, 128, stringInfo(UTF_HELLO));
        set(pool, 200, stringInfo(HIGH_UTF_NAME));
        set(pool, 255, stringInfo(UTF_HELLO));
        set(pool, 32767, fieldRef(CLASS, NAME_AND_TYPE));
        set(pool, 32768, fieldRef(CLASS, NAME_AND_TYPE));
        set(pool, HIGH_UTF_NAME, utf("highName"));
        set(pool, HIGH_UTF_DESCRIPTOR, utf("(I)V"));
        set(pool, HIGH_UTF_CLASS_NAME, utf("org/example/High"));
        set(pool, HIGH_CLASS, classInfo(HIGH_UTF_CLASS_NAME));
        set(pool, HIGH_NAME_AND_TYPE, nameAndType(HIGH_UTF_NAME, HIGH_UTF_DESCRIPTOR));
        set(pool, HIGH_METHOD_REF, methodRef(HIGH_CLASS, HIGH_NAME_AND_TYPE));
        set(pool, HIGH_FIELD_REF, fieldRef(HIGH_CLASS, HIGH_NAME_AND_TYPE));
        set(pool, LAST_FIELD_REF, fieldRef(CLASS, NAME_AND_TYPE));
        return pool;
    }

    private static void set(List<ConstantPoolItem> pool, int index, ConstantPoolItem item) {
        item.setConstantPoolList(pool);
        pool.set(index - 1, item);
    }

    private static Utf8Info utf(String value) {
        Utf8Info info = new Utf8Info();
        info.setBytes(value.getBytes(StandardCharsets.UTF_8));
        return info;
    }

    private static ClassInfo classInfo(int nameIndex) {
        ClassInfo info = new ClassInfo();
        info.setNameIndex((short) nameIndex);
        return info;
    }

    private static NameAndTypeInfo nameAndType(int nameIndex, int descriptorIndex) {
        NameAndTypeInfo info = new NameAndTypeInfo();
        info.setNameIndex((short) nameIndex);
        info.setDescriptorIndex((short) descriptorIndex);
        return info;
    }

    private static StringInfo stringInfo(int stringIndex) {
        StringInfo info = new StringInfo();
        info.setStringIndex((short) stringIndex);
        return info;
    }

    private static FieldRefInfo fieldRef(int classIndex, int nameAndTypeIndex) {
        return ref(new FieldRefInfo(), classIndex, nameAndTypeIndex);
    }

    private static MethodRefInfo methodRef(int classIndex, int nameAndTypeIndex) {
        return ref(new MethodRefInfo(), classIndex, nameAndTypeIndex);
    }

    private static <T extends CommonRefInfo> T ref(T info, int classIndex, int nameAndTypeIndex) {
        info.setClassIndex((short) classIndex);
        info.setNameAndTypeIndex((short) nameAndTypeIndex);
        return info;
    }
}
