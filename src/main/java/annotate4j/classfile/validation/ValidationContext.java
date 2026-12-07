package annotate4j.classfile.validation;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.ModuleInfo;
import annotate4j.classfile.structure.constantpool.PackageInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.version.ClassFileVersion;

import java.util.ArrayList;
import java.util.List;

/**
 * What a {@link ValidationRule} needs to know about the class file under validation,
 * answered without throwing on a malformed model. The walk creates one context per
 * validation and hands it to every hook of every rule.
 * <p>
 * <b>The file.</b> {@link #classFile()} is the model, {@link #version()} the version read
 * from its root — {@code ClassFileVersion.of}, both items as the unsigned {@code u2} they
 * are. {@link #defines(Class)} says whether that version defines a structure of the model:
 * it is {@link ClassFileVersion#defines(Class)}, the one comparison between the
 * {@code @Since} of a class and the version of the file.
 * <p>
 * <b>The constant pool.</b> An index of the model is a {@code u2} kept in a {@code short},
 * so a value from 32768 on is negative there; the accessors take the index as an
 * {@code int}, a {@code short} or a {@code Short} and read it as the unsigned value. No
 * accessor throws on an index that leads nowhere: {@link #poolEntry} gives {@code null}
 * for the index 0, an index past the end of the pool and the second position of a
 * {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info} (a placeholder of the model),
 * and a name accessor gives {@code null} when the entry is not of the kind it needs. The
 * names are looked up through the {@code CONSTANT_Utf8_info} entry the index leads to.
 * <p>
 * <b>Names and flags.</b> {@link #fieldName}, {@link #methodName} and their likes give the
 * name as the constant pool spells it — {@code <init>} stays {@code <init>} — or
 * {@code null} when it can not be resolved; the flag accessors give the unsigned flags,
 * 0 when the model has none.
 * <p>
 * <b>Addresses.</b> The location of a violation is built here, so that every rule writes
 * an address the same way. A number after {@code #} counts from 1, as the constant pool
 * does; an index in brackets is the position in its table, from 0; a name stands between
 * « and » and is left out when it can not be resolved.
 *
 * @author Eugene Savin
 */
public final class ValidationContext {

    private final ClassFile classFile;
    private final ClassFileVersion version;
    private final List<ConstantPoolItem> constantPool;
    private final List<Violation> violations = new ArrayList<Violation>();

    ValidationContext(ClassFile classFile) {
        this.classFile = classFile;
        this.version = ClassFileVersion.of(classFile);
        this.constantPool = classFile.getConstantPoolList();
    }

    /**
     * A context over a loaded model, for a tool that is not a rule of the validator but
     * writes the addresses the validator writes: the reference linker of the renaming
     * mechanism builds the address of every site of a file with the address methods of
     * this class. The context holds no state but its violations.
     *
     * @param classFile the model of a class file
     * @return the context
     */
    public static ValidationContext of(ClassFile classFile) {
        throw new UnsupportedOperationException("ValidationContext.of comes with plan task 3.1");
    }

    /**
     * The class file under validation.
     *
     * @return the model as it was read
     */
    public ClassFile classFile() {
        return classFile;
    }

    /**
     * The version of the class file: {@code minor_version} and {@code major_version} of
     * its root, as the unsigned values of the file.
     *
     * @return the version of the file
     */
    public ClassFileVersion version() {
        return version;
    }

    /**
     * Whether the version of the file defines a structure of the given class: a constant
     * by the class its tag selects, an attribute by the class its name selects, an
     * instruction by its class. A class that carries no {@code @Since} exists since 45.3
     * and is defined everywhere.
     *
     * @param structureType a class of the model
     * @return {@code true} when a class file of this version may contain the structure
     */
    public boolean defines(Class<?> structureType) {
        return version.defines(structureType);
    }

    /**
     * Reports a violation of a rule: its id and its level, with the message and the
     * address of the item.
     *
     * @param rule     the rule that found the violation
     * @param message  what is wrong, in the terms of the specification
     * @param location the address of the item, built by the address methods of this context
     */
    public void report(ValidationRule rule, String message, String location) {
        violations.add(new Violation(rule.id(), rule.severity(), message, location));
    }

    List<Violation> violations() {
        return violations;
    }

    /** Reports that a rule failed on an item: the walk goes on without the rule's answer for the item. */
    void reportFailure(ValidationRule rule, String location, RuntimeException failure) {
        violations.add(new Violation(RuleBasedClassFileValidator.INTERNAL_FAILURE_RULE_ID, Violation.Severity.ERROR,
                "rule " + rule.id() + " could not check " + location + ": " + failure, location));
    }

    /** Reports that the walk itself failed: what the rules found before stands, the rest of the file is unchecked. */
    void reportWalkFailure(RuntimeException failure) {
        violations.add(new Violation(RuleBasedClassFileValidator.INTERNAL_FAILURE_RULE_ID, Violation.Severity.ERROR,
                "the class file could not be walked: " + failure, classLocation()));
    }

    // ------------------------------------------------------------------ the constant pool

    /**
     * The number of positions of the constant pool: {@code constant_pool_count - 1},
     * placeholders of a {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info}
     * included; 0 when the model has no pool.
     *
     * @return the size of the pool
     */
    public int constantPoolSize() {
        return constantPool == null ? 0 : constantPool.size();
    }

    /**
     * The entry at an index of the constant pool.
     *
     * @param index the index, from 1
     * @return the entry, or {@code null} when the index is 0, past the end of the pool, or
     * the second position of a {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info}
     */
    public ConstantPoolItem poolEntry(int index) {
        if (index < 1 || index > constantPoolSize()) {
            return null;
        }
        return constantPool.get(index - 1);
    }

    /**
     * The entry at an index the model keeps in a {@code short}: read as the unsigned
     * {@code u2} it is.
     *
     * @param index the index as the model keeps it
     * @return the entry, or {@code null} when the index leads nowhere
     */
    public ConstantPoolItem poolEntry(short index) {
        return poolEntry(index & 0xFFFF);
    }

    /**
     * The entry at an index the model keeps in a {@code Short}, or {@code null} when there
     * is no index at all.
     *
     * @param index the index as the model keeps it, may be {@code null}
     * @return the entry, or {@code null} when the index is {@code null} or leads nowhere
     */
    public ConstantPoolItem poolEntry(Short index) {
        return index == null ? null : poolEntry(index & 0xFFFF);
    }

    /**
     * The string of the {@code CONSTANT_Utf8_info} entry at an index.
     *
     * @param index the index, from 1
     * @return the string, or {@code null} when the index leads nowhere or not to a UTF-8
     * constant with bytes
     */
    public String utf8(int index) {
        return poolEntry(index) instanceof Utf8Info utf8 && utf8.getBytesStr() != null ? utf8.getBytesStr() : null;
    }

    /**
     * The string of the {@code CONSTANT_Utf8_info} entry at an index the model keeps in a
     * {@code short}, read as the unsigned {@code u2} it is.
     *
     * @param index the index as the model keeps it
     * @return the string, or {@code null} when the index leads nowhere or not to a UTF-8 constant
     */
    public String utf8(short index) {
        return utf8(index & 0xFFFF);
    }

    /**
     * The string of the {@code CONSTANT_Utf8_info} entry at an index the model keeps in a
     * {@code Short}, or {@code null} when there is no index at all.
     *
     * @param index the index as the model keeps it, may be {@code null}
     * @return the string, or {@code null} when the index is {@code null} or leads nowhere
     */
    public String utf8(Short index) {
        return index == null ? null : utf8(index & 0xFFFF);
    }

    /**
     * The internal name of the class a {@code CONSTANT_Class_info} entry stands for, the
     * way the constant pool spells it: {@code java/lang/Object}.
     *
     * @param index the index of the entry, from 1
     * @return the name, or {@code null} when the index leads nowhere or not to a class
     * with a name
     */
    public String className(int index) {
        return poolEntry(index) instanceof ClassInfo classInfo ? utf8(classInfo.getNameIndex()) : null;
    }

    /**
     * The name of the class a {@code CONSTANT_Class_info} entry stands for, at an index
     * the model keeps in a {@code short}.
     *
     * @param index the index as the model keeps it
     * @return the name, or {@code null} when the index leads nowhere or not to a class with a name
     */
    public String className(short index) {
        return className(index & 0xFFFF);
    }

    /**
     * The name of the class a {@code CONSTANT_Class_info} entry stands for, at an index
     * the model keeps in a {@code Short}, or {@code null} when there is no index at all.
     *
     * @param index the index as the model keeps it, may be {@code null}
     * @return the name, or {@code null} when the index is {@code null} or leads nowhere
     */
    public String className(Short index) {
        return index == null ? null : className(index & 0xFFFF);
    }

    /**
     * The name of the module a {@code CONSTANT_Module_info} entry stands for.
     *
     * @param index the index of the entry, from 1
     * @return the name, or {@code null} when the index leads nowhere or not to a module
     * with a name
     */
    public String moduleName(int index) {
        return poolEntry(index) instanceof ModuleInfo moduleInfo ? utf8(moduleInfo.getNameIndex()) : null;
    }

    /**
     * The name of the module a {@code CONSTANT_Module_info} entry stands for, at an index
     * the model keeps in a {@code short}.
     *
     * @param index the index as the model keeps it
     * @return the name, or {@code null} when the index leads nowhere or not to a module with a name
     */
    public String moduleName(short index) {
        return moduleName(index & 0xFFFF);
    }

    /**
     * The name of the module a {@code CONSTANT_Module_info} entry stands for, at an index
     * the model keeps in a {@code Short}, or {@code null} when there is no index at all.
     *
     * @param index the index as the model keeps it, may be {@code null}
     * @return the name, or {@code null} when the index is {@code null} or leads nowhere
     */
    public String moduleName(Short index) {
        return index == null ? null : moduleName(index & 0xFFFF);
    }

    /**
     * The name of the package a {@code CONSTANT_Package_info} entry stands for, in its
     * internal form.
     *
     * @param index the index of the entry, from 1
     * @return the name, or {@code null} when the index leads nowhere or not to a package
     * with a name
     */
    public String packageName(int index) {
        return poolEntry(index) instanceof PackageInfo packageInfo ? utf8(packageInfo.getNameIndex()) : null;
    }

    /**
     * The name of the package a {@code CONSTANT_Package_info} entry stands for, at an
     * index the model keeps in a {@code short}.
     *
     * @param index the index as the model keeps it
     * @return the name, or {@code null} when the index leads nowhere or not to a package with a name
     */
    public String packageName(short index) {
        return packageName(index & 0xFFFF);
    }

    /**
     * The name of the package a {@code CONSTANT_Package_info} entry stands for, at an
     * index the model keeps in a {@code Short}, or {@code null} when there is no index at
     * all.
     *
     * @param index the index as the model keeps it, may be {@code null}
     * @return the name, or {@code null} when the index is {@code null} or leads nowhere
     */
    public String packageName(Short index) {
        return index == null ? null : packageName(index & 0xFFFF);
    }

    // ------------------------------------------------------------------ names and flags

    /**
     * The {@code access_flags} of the class file as an unsigned value: the
     * {@code ACC_MODULE} flag, for example, is {@code 0x8000}.
     *
     * @return the flags as an unsigned value; a model that was never read has 0
     */
    public int classFlags() {
        return classFile.getAccessFlag() & 0xFFFF;
    }

    /**
     * The {@code access_flags} of a field as an unsigned value.
     *
     * @param field the field, may be {@code null}
     * @return the flags, 0 when there is no field
     */
    public int fieldFlags(Field field) {
        return field == null ? 0 : field.getAccessFlags() & 0xFFFF;
    }

    /**
     * The {@code access_flags} of a method as an unsigned value.
     *
     * @param method the method, may be {@code null}
     * @return the flags, 0 when there is no method
     */
    public int methodFlags(Method method) {
        return method == null ? 0 : method.getAccessFlags() & 0xFFFF;
    }

    /**
     * The name of a field as the constant pool spells it.
     *
     * @param field the field, may be {@code null}
     * @return the name, or {@code null} when it can not be resolved
     */
    public String fieldName(Field field) {
        return field == null ? null : utf8(field.getNameIndex());
    }

    /**
     * The descriptor of a field as the constant pool spells it.
     *
     * @param field the field, may be {@code null}
     * @return the descriptor, or {@code null} when it can not be resolved
     */
    public String fieldDescriptor(Field field) {
        return field == null ? null : utf8(field.getDescriptorIndex());
    }

    /**
     * The name of a method as the constant pool spells it: {@code <init>} and
     * {@code <clinit>} are not replaced.
     *
     * @param method the method, may be {@code null}
     * @return the name, or {@code null} when it can not be resolved
     */
    public String methodName(Method method) {
        return method == null ? null : utf8(method.getNameIndex());
    }

    /**
     * The descriptor of a method as the constant pool spells it.
     *
     * @param method the method, may be {@code null}
     * @return the descriptor, or {@code null} when it can not be resolved
     */
    public String methodDescriptor(Method method) {
        return method == null ? null : utf8(method.getDescriptorIndex());
    }

    /**
     * The name of an attribute as the constant pool spells it: {@code "Code"}. The
     * reference {@code "#<index>"} when the name can not be resolved, which only a
     * malformed file or a hand-built model produces — an attribute is read into its class
     * through its name.
     *
     * @param attribute the attribute
     * @return the name, never {@code null}
     */
    public String attributeName(Attribute attribute) {
        int index = attribute.getAttributeNameIndex() & 0xFFFF;
        String name = utf8(index);
        return name != null ? name : "#" + index;
    }

    // ------------------------------------------------------------------ addresses

    /**
     * The address of the class file itself.
     *
     * @return {@code "class"}
     */
    public String classLocation() {
        return "class";
    }

    /**
     * The address of an entry of the constant pool.
     *
     * @param index the index of the entry, from 1
     * @return {@code "constant_pool #<index>"}
     */
    public String constantPoolLocation(int index) {
        return "constant_pool #" + index;
    }

    /**
     * The address of a field: {@code "field #2 «name»"}; the name is left out when it
     * can not be resolved.
     *
     * @param index the position of the field in the {@code fields} table, from 1
     * @param field the field, may be {@code null}
     * @return the address of the field
     */
    public String fieldLocation(int index, Field field) {
        return "field #" + index + quoted(fieldName(field));
    }

    /**
     * The address of a method: {@code "method #3 «foo» (I)"} — the name and the argument
     * types of its descriptor; either is left out when it can not be resolved.
     *
     * @param index  the position of the method in the {@code methods} table, from 1
     * @param method the method, may be {@code null}
     * @return the address of the method
     */
    public String methodLocation(int index, Method method) {
        String arguments = argumentsOf(methodDescriptor(method));
        return "method #" + index + quoted(methodName(method)) + (arguments == null ? "" : " " + arguments);
    }

    /**
     * The address of an attribute: the address of the owner of its table followed by
     * {@code "/ attribute «name»"}.
     *
     * @param ownerLocation the address of the class file, field, method, {@code Code}
     *                      attribute or record component whose table holds the attribute
     * @param attribute     the attribute
     * @return the address of the attribute
     */
    public String attributeLocation(String ownerLocation, Attribute attribute) {
        return ownerLocation + " / attribute «" + attributeName(attribute) + "»";
    }

    /**
     * The address of a component of a {@code Record} attribute: the address of the
     * attribute followed by {@code "/ component[<i>i</i>]"} and the name of the component.
     *
     * @param ownerLocation the address of the {@code Record} attribute
     * @param index         the position of the component in the {@code components} table, from 0
     * @param component     the component, may be {@code null}
     * @return the address of the component
     */
    public String recordComponentLocation(String ownerLocation, int index, RecordComponentInfo component) {
        String name = component == null ? null : utf8(component.getNameIndex());
        return rowLocation(ownerLocation, "component", index) + quoted(name);
    }

    /**
     * The address of an entry of a table inside an attribute: the address of the
     * attribute followed by {@code "/ <table>[<i>i</i>]"}, for example
     * {@code "attribute «InnerClasses» / classes[2]"}.
     *
     * @param ownerLocation the address of the attribute
     * @param table         the name of the table in the specification, {@code "requires"} or {@code "classes"}
     * @param index         the position of the entry in the table, from 0
     * @return the address of the entry
     */
    public String rowLocation(String ownerLocation, String table, int index) {
        return ownerLocation + " / " + table + "[" + index + "]";
    }

    /**
     * The address of an instruction of a {@code Code} attribute: the address of the
     * attribute followed by {@code "/ code[<i>offset</i>]"}, the offset of the opcode of
     * the instruction in the {@code code[]} array of the method
     * ({@code Operation.getOpcodeOffset()}); {@code -1} when the instruction was not read
     * from a {@code code[]} array.
     *
     * @param ownerLocation the address of the {@code Code} attribute
     * @param offset        the offset of the opcode of the instruction in {@code code[]}
     * @return the address of the instruction
     */
    public String instructionLocation(String ownerLocation, int offset) {
        return ownerLocation + " / code[" + offset + "]";
    }

    /** The name between « and », or nothing when there is no name. */
    private static String quoted(String name) {
        return name == null ? "" : " «" + name + "»";
    }

    /**
     * The argument types of a method descriptor: {@code "(I)"} for {@code "(I)V"}. The
     * descriptor up to the {@code )} that ends the argument types — no argument type
     * contains one; a descriptor without it is taken as it is.
     */
    private static String argumentsOf(String descriptor) {
        if (descriptor == null) {
            return null;
        }
        int end = descriptor.indexOf(')');
        return end < 0 ? descriptor : descriptor.substring(0, end + 1);
    }
}
