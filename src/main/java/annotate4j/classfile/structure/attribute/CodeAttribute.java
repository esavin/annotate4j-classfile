package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.loader.OperationListLoader;
import annotate4j.classfile.structure.ExceptionTable;
import annotate4j.classfile.structure.HasAttributeList;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.core.Loader;
import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.bin.annotation.Inject;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author Eugene Savin
 */
public class CodeAttribute extends Attribute implements HasAttributeList {

    private static final Logger log = Logger.getLogger(CodeAttribute.class.getName());

    @FieldOrder(index = 3)
    private short maxStack;

    @FieldOrder(index = 4)
    private short maxLocals;

    @FieldOrder(index = 5)
    private int codeLength;

    @FieldOrder(index = 6)
    @ContainerSize(fieldName = "codeLength")
    private byte[] code;

    private transient OperationList operationList;

    /** The parse error of the instruction list, kept instead of being swallowed; not a field of the format. */
    private transient FieldReadException operationListError;

    @FieldOrder(index = 7)
    private short exceptionTableLength;

    @FieldOrder(index = 8)
    @ContainerSize(fieldName = "exceptionTableLength")
    private List<ExceptionTable> exceptionTableList;

    @FieldOrder(index = 9)
    private short attributesCount;

    @FieldOrder(index = 10)
    @ContainerSize(fieldName = "attributesCount")
    @Inject(fieldName = "constantPoolList")
    private List<Attribute> attributeList;

    public List<Attribute> getAttributeList() {
        return attributeList;
    }

    public void setAttributeList(List<Attribute> attributeList) {
        this.attributeList = attributeList;
    }

    public short getAttributesCount() {
        return attributesCount;
    }

    public void setAttributesCount(short attributesCount) {
        this.attributesCount = attributesCount;
    }

    public byte[] getCode() {
        return code;
    }

    public void setCode(byte[] code) {
        this.code = code;
        OperationList root = new OperationList(code);
        Loader loader = new OperationListLoader(new ByteArrayInputStream(code), root);
        try {
            this.operationList = (OperationList) loader.load();
            this.operationListError = null;
            for (Operation operation: operationList.getOperations()){
                operation.setConstantPoolList(constantPoolList);
            }
        } catch(FieldReadException fre){
            // the derived representation failed, the file did not: code[] stays authoritative
            this.operationList = null;
            int offset = root.getCurrentOpcodeOffset();
            this.operationListError = new FieldReadException("The instruction list of the Code attribute"
                    + " could not be parsed: the instruction at offset " + offset + " of code[] could not be read: "
                    + fre.getMessage(), fre);
            log.log(Level.FINE, "The instruction list of a Code attribute could not be parsed:"
                    + " the instruction at offset " + offset + " of code[] could not be read: " + fre.getMessage());
        }
    }

    public OperationList getOperationList() {
        return operationList;
    }

    /**
     * The error that kept the instruction list of this attribute from being parsed, or
     * {@code null} if the list was parsed. A {@code code[]} array the model cannot decode —
     * an undefined opcode, a truncated instruction — does not break reading and writing:
     * the raw {@link #getCode() code[]} stays authoritative and the file round-trips byte
     * for byte; only the derived {@link #getOperationList() instruction list} is
     * unavailable, and this error says why and at which offset of {@code code[]}.
     */
    public FieldReadException getOperationListError() {
        return operationListError;
    }

    public int getCodeLength() {
        return codeLength;
    }

    public void setCodeLength(int codeLength) {
        this.codeLength = codeLength;
    }

    public short getExceptionTableLength() {
        return exceptionTableLength;
    }

    public void setExceptionTableLength(short exceptionTableLength) {
        this.exceptionTableLength = exceptionTableLength;
    }

    public List<ExceptionTable> getExceptionTableList() {
        return exceptionTableList;
    }

    public void setExceptionTableList(List<ExceptionTable> exceptionTableList) {
        this.exceptionTableList = exceptionTableList;
    }

    public short getMaxLocals() {
        return maxLocals;
    }

    public void setMaxLocals(short maxLocals) {
        this.maxLocals = maxLocals;
    }

    public short getMaxStack() {
        return maxStack;
    }

    public void setMaxStack(short maxStack) {
        this.maxStack = maxStack;
    }
    
}
