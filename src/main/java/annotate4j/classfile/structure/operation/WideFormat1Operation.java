package annotate4j.classfile.structure.operation;

import annotate4j.core.bin.annotation.FieldOrder;

public class WideFormat1Operation extends WideOperation {

    public WideFormat1Operation() {
        // wide with a load, a store or ret is 4 bytes long: wide, the opcode, two index bytes
        // (JVMS 6.5). The length is known only here, where the inner opcode has selected
        // the format; an increment in a setter would be counted twice, because the class
        // switch copies the fields of WideOperation into this instance through the setters.
        OperationList.setCodePosition(OperationList.getCodePosition() + 4);
    }

    @FieldOrder(index = 3)
    private short indexValue;

    public short getIndexValue() {
        return indexValue;
    }

    public void setIndexValue(short indexValue) {
        this.indexValue = indexValue;
    }
}
