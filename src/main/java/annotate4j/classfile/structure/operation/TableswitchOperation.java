package annotate4j.classfile.structure.operation;

import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * @author Eugene Savin
 * @version Aug 26, 2010
 */
public class TableswitchOperation extends Operation {


    @FieldOrder(index = 2)
    @ContainerSize(fieldName = "padding")
    private byte[] paddingBytes;

    @FieldOrder(index = 3)
    private int defaultValue;

    @FieldOrder(index = 4)
    private int lowValue;

    @FieldOrder(index = 5)
    private int highValue;


    @FieldOrder(index = 6)
    @ContainerSize(fieldName = "jumpOffsetsCount")
    private int[] jumpOffsets;

    public TableswitchOperation() {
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

    public int getJumpOffsetsCount() {
        return highValue - lowValue + 1;
    }

    public int getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(int defaultValue) {
        OperationList.setCodePosition(OperationList.getCodePosition() + 4);
        this.defaultValue = defaultValue;
    }

    public int getLowValue() {
        return lowValue;
    }

    public void setLowValue(int lowValue) {
        OperationList.setCodePosition(OperationList.getCodePosition() + 4);
        this.lowValue = lowValue;
    }

    public int getHighValue() {
        return highValue;
    }

    public void setHighValue(int highValue) {
        OperationList.setCodePosition(OperationList.getCodePosition() + 4);
        this.highValue = highValue;
    }

    public int[] getJumpOffsets() {
        return jumpOffsets;
    }

    public void setJumpOffsets(int[] jumpOffsets) {
        OperationList.setCodePosition(OperationList.getCodePosition() + jumpOffsets.length * 4);
        this.jumpOffsets = jumpOffsets;
    }

    public String getMnemonic() {
        return "tableswitch";
    }

}
