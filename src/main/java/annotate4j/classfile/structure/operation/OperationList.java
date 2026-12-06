package annotate4j.classfile.structure.operation;

import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.bin.annotation.Inject;

import java.util.List;

/**
 * The instructions of the {@code code[]} array of a {@code Code} attribute, in order: a
 * derived representation that does not take part in reading and writing the class file.
 * The list is read with {@link annotate4j.classfile.loader.OperationListLoader}, which
 * publishes the offset of every instruction in the list while it reads it and stores the
 * offset and the length on the instruction afterwards. The state of the decode belongs to
 * the list, so two lists can be read at the same time.
 *
 * @author Eugene Savin
 */
public class OperationList {

    private byte[] code;

    /**
     * The offset in {@code code[]} of the instruction that is being read at the moment, or
     * {@code -1} while nothing is read. The loader publishes it before it reads an
     * instruction; {@code tableswitch} and {@code lookupswitch} take the padding from it
     * while they are being read, through {@link Operation#getOpcodeOffset()}.
     */
    private int currentOpcodeOffset = -1;

    public OperationList(byte[] code) {
        this.code = code;
    }

    @FieldOrder(index = 1)
    @ContainerSize(untilEof = true)
    @Inject(fieldName = "code")
    @Inject(fieldName = "operationList")
    List<Operation> operations;

    public List<Operation> getOperations() {
        return operations;
    }

    public void setOperations(List<Operation> operations) {
        this.operations = operations;
    }

    public byte[] getCode() {
        return code;
    }

    /**
     * The list itself: the getter that {@code @Inject(fieldName = "operationList")} hands
     * to every instruction of the list, so that an instruction can reach the state of the
     * load it belongs to.
     */
    public OperationList getOperationList() {
        return this;
    }

    public int getCurrentOpcodeOffset() {
        return currentOpcodeOffset;
    }

    public void setCurrentOpcodeOffset(int currentOpcodeOffset) {
        this.currentOpcodeOffset = currentOpcodeOffset;
    }
}
