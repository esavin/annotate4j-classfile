package annotate4j.classfile.structure.operation;

import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * @author Eugene Savin
 * @version Aug 26, 2010
 */
public class LookupswitchOperation extends Operation {


    @FieldOrder(index = 2)
    @ContainerSize(fieldName = "padding")
    private byte[] paddingBytes;

    @FieldOrder(index = 3)
    private int defaultValue;

    @FieldOrder(index = 4)
    private int npairsCount;

    @FieldOrder(index = 5)
    @ContainerSize(fieldName = "matchOffsetsCount")
    private int[] matchOffsets;

    public LookupswitchOperation() {
        OperationList.setCodePosition(OperationList.getCodePosition() + 1);
    }

    public byte[] getPaddingBytes() {
        return paddingBytes;
    }

    public void setPaddingBytes(byte[] paddingBytes) {
        OperationList.setCodePosition(OperationList.getCodePosition() + getPadding());

        this.paddingBytes = paddingBytes;
    }

    /**
     * The number of padding bytes between the opcode and the default value: the default
     * value must start at an offset that is a multiple of 4 from the start of the code
     * array, so the padding is 0 to 3 bytes — 0 when the position is already aligned.
     */
    public int getPadding() {
        return (4 - OperationList.getCodePosition() % 4) % 4;
    }


    public int getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(int defaultValue) {
        OperationList.setCodePosition(OperationList.getCodePosition() + 4);
        this.defaultValue = defaultValue;
    }

    public int getNpairsCount() {
        return npairsCount;
    }

    public void setNpairsCount(int npairsCount) {
        OperationList.setCodePosition(OperationList.getCodePosition() + 4);
        this.npairsCount = npairsCount;
    }

    public int[] getMatchOffsets() {
        return matchOffsets;
    }

    public void setMatchOffsets(int[] matchOffsets) {
        OperationList.setCodePosition(OperationList.getCodePosition() + matchOffsets.length * 4);
        this.matchOffsets = matchOffsets;
    }

    public int getMatchOffsetsCount() {
        return npairsCount * 2;
    }

    public String getMnemonic() {
        return "lookupswitch";
    }

}
