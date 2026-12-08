package annotate4j.classfile.pool;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.space.ClassSpace;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A class file whose constant pool is full — {@value #POSITIONS} entries, the most a
 * {@code u2} {@code constant_pool_count} can say — for the tests of the limits of the pool
 * editor (plan task 4.1, items (e), (h) and (z) of the plan's list). The file is built
 * byte by byte and read with the loader of the project; it is never run. Its low entries
 * are a class with a constructor; everywhere else a {@code Utf8} filler stands, except
 * for the positions the tests need:
 * <ul>
 * <li>{@value #FIRST_STRING} and {@value #SECOND_STRING}: {@code String} entries the
 *     {@code code[]} of the constructor loads with {@code ldc} — the operand is a
 *     {@code u1}, negative as a {@code byte} from 128 on;</li>
 * <li>{@value #HIGH_UTF8} and {@value #HIGH_CLASS}: a {@code Utf8} entry and a
 *     {@code Class} entry at the first index that is negative as a {@code short};</li>
 * <li>{@value #LAST_UTF8} and {@value #LAST_CLASS}: the same at the last two indexes a
 *     pool can hold.</li>
 * </ul>
 * The class implements the {@code Class} entry of the high position twice, so that a
 * list of indexes can be pointed at another entry; its superclass is the {@code Class}
 * entry of {@code java/lang/Object}.
 *
 * @author Eugene Savin
 */
final class FullPool {

    /** The positions of the pool: the most there are. */
    static final int POSITIONS = 65534;

    static final int THIS_CLASS = 2;
    static final int OBJECT = 4;
    static final int VALUE_NAME = 5;
    static final String VALUE = "value";
    static final String NO_ARGS = "()V";
    static final int NAME_AND_TYPE = 9;
    static final int FIRST_STRING = 128;
    static final int SECOND_STRING = 255;
    static final int HIGH_UTF8 = 32768;
    static final int HIGH_CLASS = 32769;
    static final String HIGH_NAME = "p/High";
    static final int LAST_UTF8 = 65533;
    static final int LAST_CLASS = 65534;
    static final String LAST_NAME = "p/Last";

    /** The text of the filler entries: {@code f<index>}. */
    static String filler(int index) {
        return "f" + index;
    }

    /** The bytes of the class file, built once. */
    static byte[] bytes() throws IOException {
        return build(POSITIONS);
    }

    /**
     * The class file read into a space of its own: the model of the full pool, with what
     * the linker found in it. Reading a pool of this size takes a few seconds.
     */
    static PoolEditorTest.Fixture load(byte[] classFile) throws Exception {
        ClassSpace space = new ClassSpace().addClass("sample/Sample", ClassFileFixtures.load(classFile));
        return PoolEditorTest.fixture(space, "sample/Sample");
    }

    private static byte[] build(int positions) throws IOException {
        List<byte[]> entries = new ArrayList<byte[]>(positions);
        entries.add(utf8("sample/Sample"));
        entries.add(classInfo(1));
        entries.add(utf8("java/lang/Object"));
        entries.add(classInfo(3));
        entries.add(utf8(VALUE));
        entries.add(utf8(NO_ARGS));
        entries.add(utf8("Code"));
        entries.add(utf8(filler(8)));
        entries.add(nameAndType(VALUE_NAME, 6));
        entries.add(utf8("<init>"));
        while (entries.size() < positions) {
            int index = entries.size() + 1;
            if (index == FIRST_STRING || index == SECOND_STRING) {
                entries.add(stringInfo(8));
            } else if (index == HIGH_UTF8) {
                entries.add(utf8(HIGH_NAME));
            } else if (index == HIGH_CLASS) {
                entries.add(classInfo(HIGH_UTF8));
            } else if (index == LAST_UTF8) {
                entries.add(utf8(LAST_NAME));
            } else if (index == LAST_CLASS) {
                entries.add(classInfo(LAST_UTF8));
            } else {
                entries.add(utf8(filler(index)));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(0xCAFEBABE);
        data.writeShort(0);                   // minor_version
        data.writeShort(52);                  // major_version
        data.writeShort(positions + 1);       // constant_pool_count
        for (byte[] entry : entries) {
            data.write(entry);
        }
        data.writeShort(0x0021);              // access_flags: public, super
        data.writeShort(THIS_CLASS);
        data.writeShort(OBJECT);
        data.writeShort(2);                   // interfaces_count
        data.writeShort(HIGH_CLASS);
        data.writeShort(HIGH_CLASS);
        data.writeShort(0);                   // fields_count
        data.writeShort(1);                   // methods_count
        data.writeShort(0x0001);              // access_flags of the constructor: public
        data.writeShort(10);                  // <init>
        data.writeShort(6);                   // ()V
        data.writeShort(1);                   // attributes_count
        byte[] code = {(byte) 0x12, (byte) FIRST_STRING, (byte) 0x57, (byte) 0x12, (byte) SECOND_STRING, (byte) 0x57,
                (byte) 0xb1};
        data.writeShort(7);                   // Code
        data.writeInt(12 + code.length);
        data.writeShort(2);                   // max_stack
        data.writeShort(1);                   // max_locals
        data.writeInt(code.length);
        data.write(code);
        data.writeShort(0);                   // exception_table_length
        data.writeShort(0);                   // attributes_count of the Code attribute
        data.writeShort(0);                   // attributes_count of the class
        return out.toByteArray();
    }

    private static byte[] utf8(String text) throws IOException {
        return entry(data -> {
            data.writeByte(1);
            data.writeShort(text.length());
            data.write(text.getBytes("ISO-8859-1"));
        });
    }

    private static byte[] classInfo(int nameIndex) throws IOException {
        return entry(data -> {
            data.writeByte(7);
            data.writeShort(nameIndex);
        });
    }

    private static byte[] stringInfo(int stringIndex) throws IOException {
        return entry(data -> {
            data.writeByte(8);
            data.writeShort(stringIndex);
        });
    }

    private static byte[] nameAndType(int nameIndex, int descriptorIndex) throws IOException {
        return entry(data -> {
            data.writeByte(12);
            data.writeShort(nameIndex);
            data.writeShort(descriptorIndex);
        });
    }

    private interface Writer {

        void write(DataOutputStream data) throws IOException;
    }

    private static byte[] entry(Writer writer) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(new DataOutputStream(out));
        return out.toByteArray();
    }
}
