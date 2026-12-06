package annotate4j.classfile.loader;

import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.core.bin.exceptions.FieldReadException;
import annotate4j.core.bin.loader.InputStreamLoader;

import java.io.InputStream;
import java.lang.reflect.Field;

/**
 * Loads an {@link OperationList}, the instruction list the model derives from the
 * {@code code[]} array of a {@code Code} attribute. The loader reads that array alone, so
 * the byte counter of its stream is the offset in the array: before an instruction is read
 * its offset is published in the root list — {@code tableswitch} and {@code lookupswitch}
 * compute their padding from it while they are being read — and after the instruction has
 * been read, its offset and its length are stored on it. The state of a load is the root
 * list and the loader of that load alone, nothing is static, so concurrent loads do not
 * interfere.
 * <p>
 * The format logic lives in the {@link #readContainerEntry(Class, Field)} hook alone; the
 * reading itself — the class switch by opcode, the end-of-stream detection of the until-EOF
 * list, the truncation and zero-progress checks — is the generic loop of
 * {@code GenericLoader.readList}. Core clones the loader for every nested structure with
 * {@code super.clone()}, so the reference to the root list is shared by the whole clone tree
 * of the load.
 *
 * @author Eugene Savin
 */
public class OperationListLoader extends InputStreamLoader {

    /** The list being loaded: it receives the offset of every instruction any clone of this loader reads. */
    private final OperationList operationList;

    /**
     * Creates a loader that reads the instructions of the {@code code[]} array of
     * {@code operationList} from {@code in}.
     *
     * @param in            the stream over the {@code code[]} array of the list; owned and closed by the caller
     * @param operationList the root list, created over the same {@code code[]} array
     */
    public OperationListLoader(InputStream in, OperationList operationList) {
        super(in, operationList);
        this.operationList = operationList;
    }

    /**
     * Reads one instruction: its offset is published in the root list before the read — a
     * switch resolves the size of its padding from it while it is being read — and its
     * offset and length are stored on it after the read. Elements that are not instructions
     * are read unchanged.
     */
    @Override
    protected Object readContainerEntry(Class clazz, Field f) throws FieldReadException {
        if (!Operation.class.isAssignableFrom(clazz)) {
            return super.readContainerEntry(clazz, f);
        }
        long start = streamPosition();
        operationList.setCurrentOpcodeOffset((int) start);
        Object element = super.readContainerEntry(clazz, f);
        Operation operation = (Operation) element;
        operation.setOpcodeOffset((int) start);
        operation.setOpcodeLength((int) (streamPosition() - start));
        return operation;
    }
}
