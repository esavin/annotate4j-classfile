package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.version.Since;
import annotate4j.core.bin.annotation.FieldOrder;

@Since(major = 53)
public class ModuleMainClassAttribute extends Attribute {

    @FieldOrder(index = 3)
    private short mainClassIndex;

    public short getMainClassIndex() {
        return mainClassIndex;
    }

    public void setMainClassIndex(short mainClassIndex) {
        this.mainClassIndex = mainClassIndex;
    }
}
