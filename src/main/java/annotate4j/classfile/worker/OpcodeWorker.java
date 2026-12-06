package annotate4j.classfile.worker;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.LineNumberTable;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.loader.OperationListLoader;
import annotate4j.classfile.structure.attribute.LineNumberTableAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.core.Loader;
import annotate4j.core.bin.exceptions.FieldReadException;
import annotate4j.core.worker.IdentityMapWorker;

import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author Eugene Savin
 */
public class OpcodeWorker implements IdentityMapWorker<ClassFile> {

    private final static Logger log = Logger.getLogger(OpcodeWorker.class.getName());

    @Override
    public IdentityHashMap<Object, String> doWork(ClassFile classFile) {
        IdentityHashMap<Object, String> m = new IdentityHashMap<Object, String>();
        List<ConstantPoolItem> cp = classFile.getConstantPoolList();
        List<Method> methods = classFile.getMethodList();
        for (Method method : methods) {
            List<Attribute> aList = method.getAttributeList();
            for (Attribute a : aList) {
                if (a instanceof CodeAttribute) {
                    CodeAttribute ca = (CodeAttribute) a;
                    byte[] code = ca.getCode();
                    StringBuilder sb = new StringBuilder();
                    sb.append("<html>\n<br>");
                    List<Attribute> caList = ca.getAttributeList();
                    Map<Short, Short> lineNumberMap = new HashMap<Short, Short>();
                    for (Attribute aa : caList) {
                        if (aa instanceof LineNumberTableAttribute) {
                            LineNumberTableAttribute lnta = (LineNumberTableAttribute) aa;
                            List<LineNumberTable> lnt = lnta.getLineNumberTableList();
                            for (LineNumberTable l : lnt) {
                                lineNumberMap.put(l.getStartPc(), l.getLineNumber());
                            }
                        }
                    }
                    short i = 0;
                    ByteArrayInputStream bais = new ByteArrayInputStream(code);
                    Loader loader = new OperationListLoader(bais, new OperationList(code));
                    List<Operation> operations = new ArrayList<Operation>();
                    Map<Short, Short> operationToCodeOffset = new HashMap<Short, Short>();
                    short otcoi = 0;
                    try {
                        for (Operation op : ((OperationList) loader.load()).getOperations()) {
                            operationToCodeOffset.put(otcoi++, (short) op.getOpcodeOffset());
                            op.setConstantPoolList(cp);
                            operations.add(op);
                        }
                    } catch (FieldReadException fre) {
                        log.log(Level.FINE, "The code of the method could not be decoded into operations: "
                                + fre.getMessage());
                    }
                    for (Operation o : operations) {
                        String prefix =  "&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;";
                        Short lineNumber = lineNumberMap.get(operationToCodeOffset.get(i));
                        if (lineNumber != null) {
                            prefix = "/* " + lineNumber + " */&nbsp;";
                        }
                        sb.append(prefix).append(o.toString()).append("<br>");
                        i++;
                    }
                    sb.append(("\n</html>"));
                    m.put(ca, sb.toString());
                    break;
                }
            }
        }
        return m;
    }


}
