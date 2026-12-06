package annotate4j.classfile.structure.attribute;

import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.utils.ModifiedUtf8;
import annotate4j.core.HasInheritor;
import annotate4j.core.bin.annotation.FieldOrder;
import annotate4j.core.exceptions.InheritorNotFoundException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The base of every attribute of a class file. The first six bytes of an
 * {@code attribute_info} — {@code attribute_name_index} and {@code attribute_length} — are
 * read here; the name selects the subclass the rest is read with ({@link #getInheritor()}).
 *
 * @author Eugene Savin
 */
public class Attribute implements HasInheritor<Attribute> {
    /** The predefined attributes by name (the JVM specification, section 4.7). */
    private static final Map<String, Class<? extends Attribute>> m = new HashMap<String, Class<? extends Attribute>>();

    /**
     * The predefined attributes and {@link UnknownAttribute}: what the validators of core
     * walk. {@code UnknownAttribute} is deliberately not in the table above — it is what
     * every name outside the table is read into.
     */
    private static final Collection<Class<? extends Attribute>> inheritors;

    static {

        m.put("ConstantValue", ConstantValueAttribute.class);
        m.put("Code", CodeAttribute.class);
        m.put("StackMapTable", StackMapTable.class);
        m.put("Exceptions", ExceptionsAttribute.class);
        m.put("InnerClasses", InnerClassesAttribute.class);
        m.put("EnclosingMethod", EnclosingMethodAttribute.class);
        m.put("Synthetic", SyntheticAttribute.class);
        m.put("Signature", SignatureAttribute.class);
        m.put("SourceFile", SourceFileAttribute.class);
        m.put("SourceDebugExtension", SourceDebugExtensionAttribute.class);
        m.put("LineNumberTable", LineNumberTableAttribute.class);
        m.put("LocalVariableTable", LocalVariableTableAttribute.class);
        m.put("LocalVariableTypeTable", LocalVariableTypeTableAttribute.class);
        m.put("Deprecated", DeprecatedAttribute.class);
        m.put("RuntimeVisibleAnnotations", RuntimeVisibleAnnotationsAttribute.class);
        m.put("RuntimeInvisibleAnnotations", RuntimeInvisibleAnnotationsAttribute.class);
        m.put("RuntimeVisibleParameterAnnotations", RuntimeVisibleParameterAnnotationsAttribute.class);
        m.put("RuntimeInvisibleParameterAnnotations", RuntimeInvisibleParameterAnnotationsAttribute.class);
        m.put("RuntimeVisibleTypeAnnotations", RuntimeVisibleTypeAnnotationsAttribute.class);
        m.put("RuntimeInvisibleTypeAnnotations", RuntimeInvisibleTypeAnnotationsAttribute.class);
        m.put("AnnotationDefault", AnnotationDefaultAttribute.class);
        m.put("BootstrapMethods", BootstrapMethodsAttribute.class);
        m.put("MethodParameters", MethodParametersAttribute.class);
        m.put("Module", ModuleAttribute.class);
        m.put("ModulePackages", ModulePackagesAttribute.class);
        m.put("ModuleMainClass", ModuleMainClassAttribute.class);
        m.put("NestHost", NestHostAttribute.class);
        m.put("NestMembers", NestMembersAttribute.class);
        m.put("Record", RecordAttribute.class);
        m.put("PermittedSubclasses", PermittedSubclassesAttribute.class);

        List<Class<? extends Attribute>> all = new ArrayList<Class<? extends Attribute>>(m.values());
        all.add(UnknownAttribute.class);
        inheritors = Collections.unmodifiableCollection(all);
    }

    @FieldOrder(index = 1)
    private short attributeNameIndex;

    @FieldOrder(index = 2)
    private int attributeLength;

    public int getAttributeLength() {
        return attributeLength;
    }

    public void setAttributeLength(int attributeLength) {
        this.attributeLength = attributeLength;
    }

    public short getAttributeNameIndex() {
        return attributeNameIndex;
    }

    public void setAttributeNameIndex(short attributeNameIndex) {
        this.attributeNameIndex = attributeNameIndex;
    }

    protected List<ConstantPoolItem> constantPoolList;



    /**
     * The class the body of the attribute is read with: the predefined attribute the name
     * stands for, or {@link UnknownAttribute} for any other name — an attribute the
     * specification does not define must be ignored, not rejected (the JVM specification,
     * section 4.7.1).
     *
     * @throws InheritorNotFoundException when {@code attribute_name_index} leads to no
     *                                   {@code CONSTANT_Utf8_info} entry
     */
    @Override
    public Class<? extends Attribute> getInheritor() throws InheritorNotFoundException {

        // attribute_name_index is a u2 kept in a short: its unsigned value addresses the pool
        int index = attributeNameIndex & 0xFFFF;
        if (index == 0 || index > constantPoolList.size()) {
            throw new InheritorNotFoundException("attribute_name_index is " + index
                    + ", outside the constant pool of " + constantPoolList.size() + " entries");
        }
        ConstantPoolItem cp = constantPoolList.get(index - 1);
        if (!(cp instanceof Utf8Info)) {
            throw new InheritorNotFoundException("attribute_name_index is " + index + ", a "
                    + (cp == null ? "second position of a two-position entry" : cp.getClass().getName())
                    + " in the constant pool, not a CONSTANT_Utf8_info");
        }
        Utf8Info info = (Utf8Info) cp;
        byte[] b = info.getBytes();
        String s = ModifiedUtf8.decode(b);
        Class<? extends Attribute> c = m.get(s);
        if (c == null) {
            return UnknownAttribute.class;
        }
        return c;
    }

    public void setConstantPoolList(List<ConstantPoolItem> constantPoolList) {
        this.constantPoolList = constantPoolList;
    }

    public List<ConstantPoolItem> getConstantPoolList() {
        return constantPoolList;
    }

    @Override
    public Collection<Class<? extends Attribute>> getInheritors() {
        return inheritors;
    }
}
