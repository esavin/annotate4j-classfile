package annotate4j.classfile.worker;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.core.worker.IdentityMapWorker;

import java.util.IdentityHashMap;

/**
 * @author Eugene Savin
 */
public class ClassAccessFlagWorker implements IdentityMapWorker<ClassFile> {
    @Override
    public IdentityHashMap<Object, String> doWork(ClassFile classFile) {
        IdentityHashMap<Object, String> m = new IdentityHashMap<Object, String>();
        Short flag = classFile.getAccessFlag();
        StringBuffer sb = new StringBuffer();
        boolean isInterface = false;
        if ((flag | 0x1) == flag) {
            sb.append("public ");
        }
        if ((flag | 0x10) == flag) {
            sb.append("final ");
        }
        if ((flag | 0x200) == flag) {
            isInterface = true;
        }
        if (((flag | 0x400) == flag) && !isInterface ) {
            sb.append("abstract ");
        }
        // there is no ACC_RECORD flag in a class file: a record is identified by the
        // Record attribute and the superclass java/lang/Record
        if ((flag | 0x1000) == flag) {
            sb.append("ACC_SYNTHETIC "); // declared synthetic; not present in the source code
        }
        if ((flag | 0x2000) == flag) {
            sb.append("ACC_ANNOTATION "); // declared as an annotation type
        }
        if ((flag | 0x4000) == flag) {
            sb.append("ACC_ENUM "); // declared as an enum
        }
        if ((flag | 0x8000) == flag) {
            sb.append("ACC_MODULE "); // a module-info class file
        }
        if (isInterface){
            sb.append("interface");
        } else {
            sb.append("class");
        }
        m.put(flag, sb.toString());
        return m;
    }
}
