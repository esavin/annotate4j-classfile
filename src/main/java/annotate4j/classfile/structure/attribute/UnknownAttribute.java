package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;

import java.util.List;

/**
 * An attribute the JVM specification does not define (section 4.7.1). Compilers and tools
 * may put their own attributes into the attribute tables of a class file, and a Java
 * virtual machine must silently ignore every attribute it does not recognize. This class is
 * what such an attribute is read into: its body, {@code attribute_length} bytes, is kept in
 * {@link #info} exactly as it is in the file and written back unchanged; nothing of it is
 * interpreted. The image of the JDK, for example, keeps {@code ModuleTarget},
 * {@code ModuleHashes} and {@code ModuleResolution} in its {@code module-info.class} files.
 * <p>
 * {@link Attribute#getInheritor()} selects this class for every attribute name outside the
 * table of the predefined attributes. The class itself is not in that table: it is never
 * looked up by a name of its own.
 *
 * @author Eugene Savin
 */
public class UnknownAttribute extends Attribute {

    /**
     * How many leading bytes of the body {@link #toString()} shows.
     */
    private static final int PREVIEW_BYTES = 8;

    /**
     * The body of the attribute — {@code info[attribute_length]} of the
     * {@code attribute_info} structure: exactly the number of bytes the attribute declares.
     */
    @FieldOrder(index = 3)
    @ContainerSize(fieldName = "attributeLength")
    private byte[] info;

    public byte[] getInfo() {
        return info;
    }

    public void setInfo(byte[] info) {
        this.info = info;
    }

    /**
     * The name of the attribute as the constant pool spells it, for example
     * {@code "ModuleTarget"}. The reference {@code "#<index>"} when the name index leads to
     * no {@code CONSTANT_Utf8_info} entry, which only a hand-built instance can: an
     * attribute is read into this class through its name.
     *
     * @return the attribute name
     */
    public String getName() {
        List<ConstantPoolItem> constantPoolList = getConstantPoolList();
        int index = getAttributeNameIndex() & 0xFFFF;
        if (constantPoolList != null && index >= 1 && index <= constantPoolList.size()
                && constantPoolList.get(index - 1) instanceof Utf8Info) {
            return ((Utf8Info) constantPoolList.get(index - 1)).getBytesStr();
        }
        return "#" + index;
    }

    /**
     * The name, the length of the body and its first bytes, for example
     * {@code ModuleTarget: 2 byte(s): 00 00}.
     */
    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder(getName()).append(": ");
        if (info == null || info.length == 0) {
            return builder.append("empty").toString();
        }
        builder.append(info.length).append(" byte(s): ");
        int shown = Math.min(info.length, PREVIEW_BYTES);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(Character.forDigit((info[i] >> 4) & 0xF, 16)));
            builder.append(Character.toUpperCase(Character.forDigit(info[i] & 0xF, 16)));
        }
        if (info.length > shown) {
            builder.append(" ...");
        }
        return builder.toString();
    }
}
