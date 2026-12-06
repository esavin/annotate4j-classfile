package annotate4j.classfile.structure.constantpool;

import annotate4j.classfile.structure.HasDescriptorIndex;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * @author Eugene Savin
 */
public class NameAndTypeInfo extends ConstantPoolItem implements HasDescriptorIndex {

    @FieldOrder(index = 2)
    private short nameIndex;

    @FieldOrder(index = 3)
    private short descriptorIndex;

    public short getDescriptorIndex() {
        return descriptorIndex;
    }

    public void setDescriptorIndex(short descriptorIndex) {
        this.descriptorIndex = descriptorIndex;
    }

    public short getNameIndex() {
        return nameIndex;
    }

    public void setNameIndex(short nameIndex) {
        this.nameIndex = nameIndex;
    }

    @Override
    public String toString() {

        String name = ((Utf8Info) getConstantPoolEntry(nameIndex)).getBytesStr();
        String descriptor = ((Utf8Info) getConstantPoolEntry(descriptorIndex)).getBytesStr();
        return name + "  " + descriptor;
    }
}
