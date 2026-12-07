package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.NestHostAttribute;
import annotate4j.classfile.structure.attribute.NestMembersAttribute;
import annotate4j.classfile.structure.attribute.PermittedSubclassesAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a file of the class space declares (plan task 3.4): the class, its flags, its
 * superclass and its interfaces, every field and every method it declares with the flags
 * and the position, its nest and the classes it permits. Read from the file once; a
 * lookup in the hierarchy of a view asks this of a file and {@link ExternalClass} of a
 * class outside the space. Nothing here throws on a malformed file: an index that leads
 * nowhere gives no name, and the member or the supertype is left out.
 *
 * @author Eugene Savin
 */
final class EntryInfo {

    private final ClassFileEntry entry;
    private final ClassFile model;
    private final String name;
    private final int accessFlags;
    private final boolean module;
    private final String superclass;
    private final List<String> interfaces;
    /** The fields by {@code name:descriptor}. */
    private final Map<String, Declaration> fields;
    /** The methods, constructors and the initializer by {@code name:descriptor}. */
    private final Map<String, Declaration> methods;
    private final String nestHost;
    private final List<String> nestMembers;
    private final List<String> permittedSubclasses;

    private EntryInfo(ClassFileEntry entry) {
        this.entry = entry;
        this.model = entry.classFile();
        this.name = entry.binaryName();
        this.accessFlags = model.getAccessFlag() & 0xFFFF;
        this.module = entry.isModule();
        this.superclass = className(model.getSuperClassIndex());
        List<String> interfaces = new ArrayList<String>();
        if (model.getInterfaceIndexList() != null) {
            for (Short index : model.getInterfaceIndexList()) {
                String implemented = className(index);
                if (implemented != null) {
                    interfaces.add(implemented);
                }
            }
        }
        this.interfaces = Collections.unmodifiableList(interfaces);
        this.fields = fieldDeclarations(model.getFieldList());
        this.methods = methodDeclarations(model.getMethodList());
        String host = null;
        List<String> members = List.of();
        List<String> permitted = List.of();
        if (model.getAttributeList() != null) {
            for (Attribute attribute : model.getAttributeList()) {
                if (attribute instanceof NestHostAttribute nestHostAttribute) {
                    host = className(nestHostAttribute.getHostClassIndex());
                } else if (attribute instanceof NestMembersAttribute nestMembersAttribute
                        && nestMembersAttribute.getClasses() != null) {
                    List<String> listed = new ArrayList<String>();
                    for (Short index : nestMembersAttribute.getClasses()) {
                        String member = className(index);
                        if (member != null) {
                            listed.add(member);
                        }
                    }
                    members = Collections.unmodifiableList(listed);
                } else if (attribute instanceof PermittedSubclassesAttribute permittedAttribute
                        && permittedAttribute.getClasses() != null) {
                    List<String> listed = new ArrayList<String>();
                    for (Short index : permittedAttribute.getClasses()) {
                        String subclass = className(index);
                        if (subclass != null) {
                            listed.add(subclass);
                        }
                    }
                    permitted = Collections.unmodifiableList(listed);
                }
            }
        }
        this.nestHost = host;
        this.nestMembers = members;
        this.permittedSubclasses = permitted;
    }

    static EntryInfo of(ClassFileEntry entry) {
        return new EntryInfo(entry);
    }

    ClassFileEntry entry() {
        return entry;
    }

    String name() {
        return name;
    }

    int accessFlags() {
        return accessFlags;
    }

    boolean module() {
        return module;
    }

    boolean interfaceType() {
        return AccessFlags.has(accessFlags, AccessFlags.INTERFACE);
    }

    /** The superclass, or {@code null} when the class has none. */
    String superclass() {
        return superclass;
    }

    List<String> interfaces() {
        return interfaces;
    }

    Map<String, Declaration> fields() {
        return fields;
    }

    Map<String, Declaration> methods() {
        return methods;
    }

    Declaration field(String memberName, String descriptor) {
        return fields.get(memberName + ":" + descriptor);
    }

    Declaration method(String memberName, String descriptor) {
        return methods.get(memberName + ":" + descriptor);
    }

    Supertypes supertypes() {
        return new Supertypes(name, accessFlags, module, interfaceType(), superclass, interfaces, nestHost, nestMembers,
                permittedSubclasses);
    }

    /** The declarations of the fields, by {@code name:descriptor}. */
    private Map<String, Declaration> fieldDeclarations(List<Field> members) {
        Map<String, Declaration> declarations = new LinkedHashMap<String, Declaration>();
        if (members != null) {
            for (int i = 0; i < members.size(); i++) {
                Field member = members.get(i);
                if (member != null) {
                    put(declarations, i, member.getAccessFlags(), member.getNameIndex(), member.getDescriptorIndex());
                }
            }
        }
        return Collections.unmodifiableMap(declarations);
    }

    /** The declarations of the methods, the constructors and the initializer, by {@code name:descriptor}. */
    private Map<String, Declaration> methodDeclarations(List<Method> members) {
        Map<String, Declaration> declarations = new LinkedHashMap<String, Declaration>();
        if (members != null) {
            for (int i = 0; i < members.size(); i++) {
                Method member = members.get(i);
                if (member != null) {
                    put(declarations, i, member.getAccessFlags(), member.getNameIndex(), member.getDescriptorIndex());
                }
            }
        }
        return Collections.unmodifiableMap(declarations);
    }

    /** Puts a declaration; a member whose name or descriptor leads nowhere is left out. */
    private void put(Map<String, Declaration> declarations, int position, short flags, short nameIndex, short descriptorIndex) {
        String memberName = utf8(nameIndex);
        String descriptor = utf8(descriptorIndex);
        if (memberName == null || descriptor == null) {
            return;
        }
        declarations.put(memberName + ":" + descriptor, new Declaration(
                MemberKey.of(name, memberName, descriptor).in(entry.version()), entry, flags & 0xFFFF, position + 1));
    }

    /** The name of the class a {@code CONSTANT_Class_info} entry at the index spells, or {@code null}. */
    private String className(short index) {
        int position = index & 0xFFFF;
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        if (position == 0 || pool == null || position > pool.size()) {
            return null;
        }
        ConstantPoolItem item = pool.get(position - 1);
        if (!(item instanceof ClassInfo classInfo)) {
            return null;
        }
        return utf8(classInfo.getNameIndex());
    }

    private String utf8(short index) {
        int position = index & 0xFFFF;
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        if (position == 0 || pool == null || position > pool.size()) {
            return null;
        }
        ConstantPoolItem item = pool.get(position - 1);
        return item instanceof Utf8Info utf8 && utf8.getBytesStr() != null ? utf8.getBytesStr() : null;
    }
}
