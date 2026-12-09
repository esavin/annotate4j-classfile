package annotate4j.classfile.rename;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.MethodTypeInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;

import java.util.List;

/**
 * The bootstrap methods the class library gives the lambdas and the records of the
 * specification (plan task 6.2; the JVM specification, section 4.4.10): the
 * {@code LambdaMetafactory} and its {@code altMetafactory} — the SAM of the call site is
 * the pair of the name the call site spells and the method type of its first argument —,
 * and the {@code ObjectMethods} of the records. A call site of a renamed SAM follows the
 * renaming: the name it spells is what the interface method is called by. A bootstrap of
 * the class library whose structure the mechanism does not read is
 * {@code E-BOOTSTRAP-UNSUPPORTED} when the renaming of the members would touch what it
 * names, and never a silent skip.
 *
 * @author Eugene Savin
 */
final class Lambdas {

    /** The bootstrap method that turns a lambda into an object of its functional interface. */
    static final String LAMBDA_METAFACTORY = "java/lang/invoke/LambdaMetafactory";
    /** The name of the metafactory, and of its variant that takes its instructions from its arguments. */
    static final String METAFACTORY = "metafactory";
    static final String ALT_METAFACTORY = "altMetafactory";

    private Lambdas() {
    }

    /**
     * What the bootstrap method of the call site is.
     */
    enum Kind {
        /** No bootstrap method, or one the mechanism has no business with. */
        NONE,
        /** The {@code metafactory} of {@code LambdaMetafactory}, of the form the compiler writes. */
        METAFACTORY,
        /** The {@code altMetafactory} of {@code LambdaMetafactory}, of the form the compiler writes. */
        ALT_METAFACTORY,
        /** A bootstrap of {@code LambdaMetafactory} whose arguments the mechanism can not read. */
        UNSUPPORTED
    }

    /** The bootstrap method the call site is given, or {@code null} when the file has no bootstrap methods. */
    static BootstrapMethod bootstrapOf(ClassFileEntry entry, annotate4j.classfile.structure.constantpool.CommonDynamicInfo dynamic) {
        // the bootstrap_method_attr_index is an index into the bootstrap_methods array of the attribute, from 0
        int index = dynamic.getBootstrapMethodAttrIndex() & 0xFFFF;
        if (entry.classFile().getAttributeList() == null) {
            return null;
        }
        for (Attribute attribute : entry.classFile().getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null) {
                if (index < bootstraps.getBootstrapMethods().size()) {
                    return bootstraps.getBootstrapMethods().get(index);
                }
                return null;
            }
        }
        return null;
    }

    /** What the bootstrap method of the call site is, by the method handle it names. */
    static Kind kindOf(List<ConstantPoolItem> pool, BootstrapMethod bootstrap) {
        if (bootstrap == null) {
            return Kind.NONE;
        }
        int handle = bootstrap.getBootstrapMethodRef() & 0xFFFF;
        if (handle < 1 || handle > pool.size() || !(pool.get(handle - 1) instanceof MethodHandleInfo methodHandle)) {
            return Kind.NONE;
        }
        int reference = methodHandle.getReferenceIndex() & 0xFFFF;
        if (reference < 1 || reference > pool.size() || !(pool.get(reference - 1) instanceof CommonRefInfo ref)) {
            return Kind.NONE;
        }
        int classIndex = ref.getClassIndex() & 0xFFFF;
        int natIndex = ref.getNameAndTypeIndex() & 0xFFFF;
        if (classIndex < 1 || classIndex > pool.size() || natIndex < 1 || natIndex > pool.size()
                || !(pool.get(classIndex - 1) instanceof annotate4j.classfile.structure.constantpool.ClassInfo owner)
                || !(pool.get(natIndex - 1) instanceof NameAndTypeInfo named)) {
            return Kind.NONE;
        }
        String ownerName = text(pool, owner.getNameIndex());
        String methodName = text(pool, named.getNameIndex());
        if (!LAMBDA_METAFACTORY.equals(ownerName)) {
            return Kind.NONE;
        }
        boolean supported = bootstrap.getBootstrapArguments() != null && !bootstrap.getBootstrapArguments().isEmpty()
                && bootstrap.getBootstrapArguments().get(0) >= 1
                && pool.get((bootstrap.getBootstrapArguments().get(0) & 0xFFFF) - 1) instanceof MethodTypeInfo;
        if (METAFACTORY.equals(methodName)) {
            return supported ? Kind.METAFACTORY : Kind.UNSUPPORTED;
        }
        if (ALT_METAFACTORY.equals(methodName)) {
            return supported ? Kind.ALT_METAFACTORY : Kind.UNSUPPORTED;
        }
        return Kind.UNSUPPORTED;        // a bootstrap of the metafactory under a name it does not have
    }

    /** The method type the first argument of the bootstrap spells: the SAM of the call site, erased. */
    static String samMethodType(List<ConstantPoolItem> pool, BootstrapMethod bootstrap) {
        if (bootstrap == null || bootstrap.getBootstrapArguments() == null || bootstrap.getBootstrapArguments().isEmpty()) {
            return null;
        }
        int index = bootstrap.getBootstrapArguments().get(0) & 0xFFFF;
        if (index < 1 || index > pool.size() || !(pool.get(index - 1) instanceof MethodTypeInfo type)) {
            return null;
        }
        return text(pool, type.getDescriptorIndex());
    }

    /**
     * The member the {@code implMethod} of the bootstrap names — the second argument, the
     * method handle that the lambda is invoked through: what the serialized form of
     * a serializable lambda spells by its name.
     *
     * @return {@code owner#name:descriptor}, or {@code null}
     */
    static String implMethod(List<ConstantPoolItem> pool, BootstrapMethod bootstrap) {
        if (bootstrap == null || bootstrap.getBootstrapArguments() == null || bootstrap.getBootstrapArguments().size() < 2) {
            return null;
        }
        int index = bootstrap.getBootstrapArguments().get(1) & 0xFFFF;
        if (index < 1 || index > pool.size() || !(pool.get(index - 1) instanceof MethodHandleInfo methodHandle)) {
            return null;
        }
        return memberOf(pool, methodHandle.getReferenceIndex());
    }

    /** The member the reference of a method handle names, {@code owner#name:descriptor}, or {@code null}. */
    static String memberOf(List<ConstantPoolItem> pool, short referenceIndex) {
        int index = referenceIndex & 0xFFFF;
        if (index < 1 || index > pool.size() || !(pool.get(index - 1) instanceof CommonRefInfo ref)) {
            return null;
        }
        int classIndex = ref.getClassIndex() & 0xFFFF;
        int natIndex = ref.getNameAndTypeIndex() & 0xFFFF;
        if (classIndex < 1 || classIndex > pool.size() || natIndex < 1 || natIndex > pool.size()
                || !(pool.get(classIndex - 1) instanceof annotate4j.classfile.structure.constantpool.ClassInfo owner)
                || !(pool.get(natIndex - 1) instanceof NameAndTypeInfo named)) {
            return null;
        }
        String ownerName = text(pool, owner.getNameIndex());
        String methodName = text(pool, named.getNameIndex());
        String descriptor = text(pool, named.getDescriptorIndex());
        if (ownerName == null || methodName == null || descriptor == null) {
            return null;
        }
        return ownerName + "#" + methodName + ":" + descriptor;
    }

    /** The decoded text of the {@code Utf8} entry at the index, or {@code null}. */
    private static String text(List<ConstantPoolItem> pool, short index) {
        int position = index & 0xFFFF;
        if (position < 1 || position > pool.size()
                || !(pool.get(position - 1) instanceof annotate4j.classfile.structure.constantpool.Utf8Info utf8)) {
            return null;
        }
        return utf8.getBytesStr();
    }

    /**
     * Whether the file holds a bootstrap method of the class library whose
     * {@code implMethod} names the member: what a serialized lambda spells by its name.
     *
     * @param entry      the file
     * @param owner      the binary name of the class that declares the member
     * @param name       the name of the member
     * @param descriptor the descriptor of the member
     * @return {@code true} when a bootstrap of a lambda names it
     */
    static boolean isImplementationMethod(ClassFileEntry entry, String owner, String name, String descriptor) {
        ClassFile file = entry.classFile();
        List<ConstantPoolItem> pool = file.getConstantPoolList();
        if (file.getAttributeList() == null) {
            return false;
        }
        String key = owner + "#" + name + ":" + descriptor;
        for (Attribute attribute : file.getAttributeList()) {
            if (!(attribute instanceof BootstrapMethodsAttribute bootstraps) || bootstraps.getBootstrapMethods() == null) {
                continue;
            }
            for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                Kind kind = kindOf(pool, bootstrap);
                if (kind == Kind.NONE) {
                    continue;
                }
                String impl = implMethod(pool, bootstrap);
                if (key.equals(impl) || (impl != null && impl.equals(key))) {
                    return true;
                }
            }
        }
        return false;
    }
}
