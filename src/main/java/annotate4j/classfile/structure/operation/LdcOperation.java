package annotate4j.classfile.structure.operation;

import annotate4j.core.bin.annotation.FieldOrder;

/**
 * @author Eugene Savin
 * @version Aug 23, 2010
 */
public class LdcOperation extends Operation {

    @FieldOrder(index = 2)
    private byte index;

    public String getMnemonic() {
        return "ldc";
    }

    public byte getIndex() {
        return index;
    }

    public void setIndex(byte index) {
        this.index = index;
    }

    @Override
    public String toString() {
        // the index is a u1 operand stored in a signed byte: from 128 on it is negative
        return super.toString() + " " + getConstantPoolList().get((index & 0xFF) - 1).toString();
    }
}
