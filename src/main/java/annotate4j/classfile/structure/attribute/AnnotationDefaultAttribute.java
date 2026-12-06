package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.structure.annotation.ElementValue;
import annotate4j.classfile.version.Since;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * @author Eugene Savin
 */
@Since(major = 49)
public class AnnotationDefaultAttribute extends Attribute {

    @FieldOrder(index = 3)
    private ElementValue defaultValue;

    public ElementValue getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(ElementValue defaultValue) {
        this.defaultValue = defaultValue;
    }
}
