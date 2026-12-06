package annotate4j.classfile.validation;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.InnerClass;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.attribute.module.Exports;
import annotate4j.classfile.structure.attribute.module.Opens;
import annotate4j.classfile.structure.attribute.module.Provides;
import annotate4j.classfile.structure.attribute.module.Requires;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.operation.Operation;

import java.util.List;

/**
 * One rule of the class file validator: a condition of the JVM specification with the id
 * and the level the plan of the project gives it. A rule is independent of every other
 * rule: the walk of {@link RuleBasedClassFileValidator} calls one method of it for every
 * item of the file the method is named after, and the rule reports what it finds through
 * {@link ValidationContext#report}. A rule overrides only the methods it needs; the rest
 * do nothing. A new rule is a new class of this interface, and the walk stays as it is.
 * <p>
 * Two things a hook must never do: throw, and trust the model. An index of the model is a
 * {@code u2} in a {@code short} and may lead nowhere in a malformed file: the context
 * answers every question about the file without throwing — {@link ValidationContext#poolEntry}
 * gives {@code null} for an index that is 0, past the end of the pool or the second
 * position of a {@code CONSTANT_Long_info}, and so do the name and flag accessors. An
 * item a rule can not resolve is skipped: the validity of the indexes is a rule of its
 * own. A rule that throws is reported as a failure of the validator
 * ({@link RuleBasedClassFileValidator#INTERNAL_FAILURE_RULE_ID}), not as a violation of
 * the file, and the walk goes on.
 * <p>
 * Every hook gets the address of its item, ready for a report. The numbers after
 * {@code #} count from 1, as the constant pool does; an index in brackets is the position
 * in its table, from 0.
 *
 * @author Eugene Savin
 */
public interface ValidationRule {

    /**
     * The id of the rule in the plan of the project, {@code "V-03"}.
     *
     * @return the id every violation of the rule carries
     */
    String id();

    /**
     * The level of the rule: the severity of every violation it reports.
     *
     * @return {@link Violation.Severity#ERROR} or {@link Violation.Severity#WARNING}
     */
    Violation.Severity severity();

    /**
     * The class file itself: its version and its flags. Called once, before anything
     * else, with the location {@code "class"}.
     *
     * @param classFile the model under validation
     * @param location  the address of the file
     * @param context   what the rule needs to know about the file
     */
    default void checkClassFile(ClassFile classFile, String location, ValidationContext context) {
    }

    /**
     * One entry of the constant pool, at {@code "constant_pool #<i>n</i>"}; the second
     * position of a {@code CONSTANT_Long_info} or {@code CONSTANT_Double_info} is a
     * placeholder and is not visited.
     *
     * @param index    the index of the entry, from 1
     * @param entry    the entry as it was read
     * @param location the address of the entry
     * @param context  what the rule needs to know about the file
     */
    default void checkConstantPoolEntry(int index, ConstantPoolItem entry, String location, ValidationContext context) {
    }

    /**
     * One field, at {@code "field #<i>n</i> «name»"}, before its attributes.
     *
     * @param index    the position of the field in the {@code fields} table, from 1
     * @param field    the field as it was read
     * @param location the address of the field
     * @param context  what the rule needs to know about the file
     */
    default void checkField(int index, Field field, String location, ValidationContext context) {
    }

    /**
     * One method, at {@code "method #<i>n</i> «name» (argument types)"}, before its
     * attributes.
     *
     * @param index    the position of the method in the {@code methods} table, from 1
     * @param method   the method as it was read
     * @param location the address of the method
     * @param context  what the rule needs to know about the file
     */
    default void checkMethod(int index, Method method, String location, ValidationContext context) {
    }

    /**
     * One attribute table, before its attributes: the table of the class file, of a
     * field, of a method, of a {@code Code} attribute or of a record component. A rule
     * about what a table may contain — an attribute that may occur once, an attribute
     * that may not occur there — starts here.
     *
     * @param site       the table
     * @param attributes the attributes as they were read
     * @param location   the address of the owner of the table
     * @param context    what the rule needs to know about the file
     */
    default void checkAttributes(AttributeSite site, List<Attribute> attributes, String location, ValidationContext context) {
    }

    /**
     * One attribute of any table, at the address of its owner followed by
     * {@code "/ attribute «name»"}; called after {@link #checkAttributes} of its table.
     * Before this call the walk has not looked into the attribute; what it contains is
     * reached through the object or through the hooks below.
     *
     * @param site       the table of the attribute
     * @param index      the position of the attribute in the table, from 0
     * @param attribute  the attribute as it was read: the predefined attribute its name
     *                   stands for, or {@code UnknownAttribute} for any other name
     * @param location   the address of the attribute
     * @param context    what the rule needs to know about the file
     */
    default void checkAttribute(AttributeSite site, int index, Attribute attribute, String location, ValidationContext context) {
    }

    /**
     * One component of a {@code Record} attribute, at the address of the attribute
     * followed by {@code "/ component[<i>i</i>] «name»"}, before the attributes of the
     * component.
     *
     * @param record     the {@code Record} attribute
     * @param index      the position of the component in the {@code components} table, from 0
     * @param component  the component as it was read
     * @param location   the address of the component
     * @param context    what the rule needs to know about the file
     */
    default void checkRecordComponent(RecordAttribute record, int index, RecordComponentInfo component, String location,
                                      ValidationContext context) {
    }

    /**
     * One entry of the {@code requires} table of a {@code Module} attribute, at
     * {@code "attribute «Module» / requires[<i>i</i>]"}.
     *
     * @param module     the {@code Module} attribute
     * @param index      the position of the entry in the table, from 0
     * @param requires   the entry as it was read
     * @param location   the address of the entry
     * @param context    what the rule needs to know about the file
     */
    default void checkRequires(ModuleAttribute module, int index, Requires requires, String location, ValidationContext context) {
    }

    /**
     * One entry of the {@code exports} table of a {@code Module} attribute, at
     * {@code "attribute «Module» / exports[<i>i</i>]"}.
     *
     * @param module     the {@code Module} attribute
     * @param index      the position of the entry in the table, from 0
     * @param exports    the entry as it was read
     * @param location   the address of the entry
     * @param context    what the rule needs to know about the file
     */
    default void checkExports(ModuleAttribute module, int index, Exports exports, String location, ValidationContext context) {
    }

    /**
     * One entry of the {@code opens} table of a {@code Module} attribute, at
     * {@code "attribute «Module» / opens[<i>i</i>]"}.
     *
     * @param module     the {@code Module} attribute
     * @param index      the position of the entry in the table, from 0
     * @param opens      the entry as it was read
     * @param location   the address of the entry
     * @param context    what the rule needs to know about the file
     */
    default void checkOpens(ModuleAttribute module, int index, Opens opens, String location, ValidationContext context) {
    }

    /**
     * One entry of the {@code provides} table of a {@code Module} attribute, at
     * {@code "attribute «Module» / provides[<i>i</i>]"}.
     *
     * @param module     the {@code Module} attribute
     * @param index      the position of the entry in the table, from 0
     * @param provides   the entry as it was read
     * @param location   the address of the entry
     * @param context    what the rule needs to know about the file
     */
    default void checkProvides(ModuleAttribute module, int index, Provides provides, String location, ValidationContext context) {
    }

    /**
     * One entry of the {@code classes} table of an {@code InnerClasses} attribute, at
     * {@code "attribute «InnerClasses» / classes[<i>i</i>]"}.
     *
     * @param innerClasses the {@code InnerClasses} attribute
     * @param index        the position of the entry in the table, from 0
     * @param innerClass   the entry as it was read
     * @param location     the address of the entry
     * @param context      what the rule needs to know about the file
     */
    default void checkInnerClass(InnerClassesAttribute innerClasses, int index, InnerClass innerClass, String location,
                                 ValidationContext context) {
    }

    /**
     * One entry of the {@code bootstrap_methods} table of a {@code BootstrapMethods}
     * attribute, at {@code "attribute «BootstrapMethods» / bootstrap_methods[<i>i</i>]"}.
     *
     * @param bootstrapMethods the {@code BootstrapMethods} attribute
     * @param index            the position of the entry in the table, from 0
     * @param bootstrapMethod  the entry as it was read
     * @param location         the address of the entry
     * @param context          what the rule needs to know about the file
     */
    default void checkBootstrapMethod(BootstrapMethodsAttribute bootstrapMethods, int index, BootstrapMethod bootstrapMethod,
                                      String location, ValidationContext context) {
    }

    /**
     * One instruction of a {@code Code} attribute, at the address of the attribute
     * followed by {@code "/ code[<i>offset</i>]"} — the offset of the opcode of the
     * instruction in the {@code code[]} array of the method. Only the instructions of a
     * {@code code[]} array that the model could decode are visited.
     *
     * @param code       the {@code Code} attribute
     * @param index      the position of the instruction, from 1
     * @param operation  the instruction as it was read
     * @param location   the address of the instruction
     * @param context    what the rule needs to know about the file
     */
    default void checkOperation(CodeAttribute code, int index, Operation operation, String location, ValidationContext context) {
    }
}
