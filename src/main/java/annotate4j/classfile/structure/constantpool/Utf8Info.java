package annotate4j.classfile.structure.constantpool;

import annotate4j.classfile.utils.ModifiedUtf8;
import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * A {@code CONSTANT_Utf8_info} structure. Its {@code bytes} are modified UTF-8 (the JVM
 * specification, section 4.4.7): {@link #getBytes()} hands them out as they are in the
 * file, {@link #getBytesStr()} as the string they stand for.
 *
 * @author Eugene Savin
 */
public class Utf8Info extends ConstantPoolItem {

    @FieldOrder(index = 2)
    private short length;

    @FieldOrder(index = 3)
    @ContainerSize(fieldName = "length")
    private byte[] bytes;

    private String bytesStr;

    public byte[] getBytes() {
        return bytes;
    }

    /**
     * Sets the raw bytes of the structure and decodes them as the string of the constant. A
     * malformed sequence decodes to {@code U+FFFD} (see {@link ModifiedUtf8}); the bytes
     * themselves stay as given, the file is written back from them.
     *
     * @param bytes the {@code bytes} item of the structure
     */
    public void setBytes(byte[] bytes) {
        this.bytes = bytes;
        this.bytesStr = ModifiedUtf8.decode(bytes);
    }

    public short getLength() {
        return length;
    }

    public void setLength(short length) {
        this.length = length;
    }

    public String getBytesStr() {
        return bytesStr;
    }

    @Override
    public String toString() {
        return bytesStr;
    }
}
