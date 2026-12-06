package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.version.Since;
import annotate4j.core.bin.annotation.FieldOrder;

/**
 * @author Eugene Savin
 */
@Since(major = 49)
public class SignatureAttribute extends Attribute {

    @FieldOrder(index = 3)
    private short signatureIndex;

    public short getSignatureIndex() {
        return signatureIndex;
    }

    public void setSignatureIndex(short signatureIndex) {
        this.signatureIndex = signatureIndex;
    }
}
