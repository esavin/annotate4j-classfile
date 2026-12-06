package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.version.Since;
import annotate4j.core.bin.annotation.ContainerSize;
import annotate4j.core.bin.annotation.FieldOrder;

import java.util.List;

@Since(major = 52)
public class MethodParametersAttribute extends Attribute {

    /**
     * {@code parameters_count}, a {@code u1}: a method descriptor is limited to 255
     * parameters (the JVM specification, section 4.7.24).
     */
    @FieldOrder(index = 3)
    private byte parametersCount;

    @FieldOrder(index = 4)
    @ContainerSize(fieldName = "parametersCount")
    private List<Parameter> parameters;

    public byte getParametersCount() {
        return parametersCount;
    }

    public void setParametersCount(byte parametersCount) {
        this.parametersCount = parametersCount;
    }

    public List<Parameter> getParameters() {
        return parameters;
    }

    public void setParameters(List<Parameter> parameters) {
        this.parameters = parameters;
    }
}
