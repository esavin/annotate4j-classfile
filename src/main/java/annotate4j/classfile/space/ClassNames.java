package annotate4j.classfile.space;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;

import java.util.List;

/**
 * What the model of a class file says about the class or the module it declares, answered
 * without throwing on a malformed model: a name that leads nowhere is {@code null}. An
 * index of the model is a {@code u2} kept in a {@code short}, so every index is read as
 * the unsigned value it is.
 *
 * @author Eugene Savin
 */
final class ClassNames {

    private ClassNames() {
    }

    /**
     * The binary name of the class a class file declares — the name its {@code this_class}
     * entry spells — or {@code null} when the index leads nowhere, not to a
     * {@code CONSTANT_Class_info}, or not to a {@code CONSTANT_Utf8_info}.
     *
     * @param file the model of a class file
     * @return the binary name, or {@code null}
     */
    static String className(ClassFile file) {
        ConstantPoolItem item = entry(file.getConstantPoolList(), file.getThisClassIndex() & 0xFFFF);
        return item instanceof ClassInfo classInfo ? utf8(file, classInfo.getNameIndex()) : null;
    }

    /**
     * Whether the class file declares a module: its {@code access_flags} have the
     * {@code ACC_MODULE} flag (the JVM specification, section 4.1).
     *
     * @param file the model of a class file
     * @return {@code true} for a module descriptor
     */
    static boolean isModule(ClassFile file) {
        return (file.getAccessFlag() & 0xFFFF & ClassFileEntry.ACC_MODULE) != 0;
    }

    /**
     * The real name of the module a module descriptor declares — the
     * {@code module_name_index} of its {@code Module} attribute — or {@code null} when
     * there is no {@code Module} attribute or an index leads nowhere.
     *
     * @param file the model of a module descriptor
     * @return the name of the module, or {@code null}
     */
    static String moduleName(ClassFile file) {
        List<Attribute> attributes = file.getAttributeList();
        for (Attribute attribute : attributes == null ? List.<Attribute>of() : attributes) {
            if (attribute instanceof ModuleAttribute module) {
                ConstantPoolItem item = entry(file.getConstantPoolList(), module.getModuleNameIndex() & 0xFFFF);
                return item instanceof ModuleInfo moduleInfo ? utf8(file, moduleInfo.getNameIndex()) : null;
            }
        }
        return null;
    }

    private static String utf8(ClassFile file, short index) {
        ConstantPoolItem item = entry(file.getConstantPoolList(), index & 0xFFFF);
        return item instanceof Utf8Info utf8 ? utf8.getBytesStr() : null;
    }

    /** The entry of the pool at an index, or {@code null} when the index is 0, past the end, or a placeholder. */
    private static ConstantPoolItem entry(List<ConstantPoolItem> pool, int index) {
        if (pool == null || index < 1 || index > pool.size()) {
            return null;
        }
        return pool.get(index - 1);
    }
}
