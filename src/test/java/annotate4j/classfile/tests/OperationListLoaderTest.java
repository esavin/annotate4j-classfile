package annotate4j.classfile.tests;

import annotate4j.classfile.loader.OperationListLoader;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * The loader of an instruction list keeps the state of the decode in the root list, not in a
 * field of the loader. Core clones the loader before it reads a nested structure — a shallow
 * copy made with {@code super.clone()} — so a counter of its own would be one copy per clone,
 * while the reference to the root list is the same object for the whole clone tree.
 *
 * @author Eugene Savin
 */
public class OperationListLoaderTest {

    /** Gives the test the clone core makes of a loader before it reads a nested structure. */
    public static class CloningLoader extends OperationListLoader {

        public CloningLoader(InputStream in, OperationList operationList) {
            super(in, operationList);
        }

        OperationListLoader cloneOfLoader() throws CloneNotSupportedException {
            return (OperationListLoader) super.clone();
        }
    }

    @Test
    public void testACloneOfTheLoaderReadsTheListWithTheStateOfTheRootList() throws Exception {
        // four nops, a tableswitch at offset 4 (three padding bytes, one jump offset), a return
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[4]);
        out.write(0xAA);
        out.writeBytes(new byte[3]);
        writeInt(out, 20);                      // default: the return, 20 bytes after the switch
        writeInt(out, 0);                       // low
        writeInt(out, 0);                       // high
        writeInt(out, 20);                      // the jump offset of case 0
        out.write(0xB1);                        // return
        byte[] code = out.toByteArray();
        Assert.assertEquals(code.length, 25);

        OperationList root = new OperationList(code);
        CloningLoader loader = new CloningLoader(new ByteArrayInputStream(code), root);
        OperationListLoader clone = loader.cloneOfLoader();
        Assert.assertNotSame(clone, loader, "the clone is another loader");

        OperationList list = (OperationList) clone.load();
        Assert.assertSame(list, root, "the clone fills the root list");
        List<Operation> operations = list.getOperations();
        Assert.assertEquals(InstructionWalker.describe(InstructionWalker.recorded(operations)),
                InstructionWalker.describe(InstructionWalker.walk(code)),
                "the clone publishes the offsets in the root list and stores them on the instructions");
        for (Operation operation : operations) {
            Assert.assertSame(operation.getOperationList(), root, "every instruction refers to the root list");
        }
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }
}
