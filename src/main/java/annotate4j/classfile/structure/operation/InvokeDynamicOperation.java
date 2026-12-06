package annotate4j.classfile.structure.operation;

import annotate4j.classfile.version.Since;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * invokedynamic: the unsigned indexbyte1 and indexbyte2 are used to construct an index into
 * the run-time constant pool of the current class; the fourth and fifth operand bytes are
 * always zero. The instruction is 5 bytes long.
 *
 * @author Eugene Savin
 */
@Since(major = 51)
public class InvokeDynamicOperation extends Operation {

    public InvokeDynamicOperation() {
        OperationList.setCodePosition(OperationList.getCodePosition() + 5);
    }

    @FieldOrder(index = 2)
    private short index;

    @FieldOrder(index = 3)
    private short reserved;

    public String getMnemonic() {
        return "invokedynamic";
    }

    public short getIndex() {
        return index;
    }

    public void setIndex(short index) {
        this.index = index;
    }

    public short getReserved() {
        return reserved;
    }

    public void setReserved(short reserved) {
        this.reserved = reserved;
    }

    public String toString() {
        return super.toString() + " invokedynamic #" + (0x0FFFF & (int) index) + ";";
    }
}
