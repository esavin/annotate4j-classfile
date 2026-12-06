package annotate4j.classfile.validation;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.HasAttributeList;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.InnerClassesAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;

import java.util.List;
import java.util.function.BiFunction;

/**
 * The one walk of {@link RuleBasedClassFileValidator}: it visits the loaded tree in the
 * order of the file and calls the matching hook of every rule for each item, with the
 * address of the item. The order is: the class file, the constant pool, the fields (each
 * with its attributes), the methods (each with its attributes, the instructions of every
 * {@code Code} attribute and the attributes of the {@code Code} attribute), the attributes
 * of the class file. An attribute that holds a table of its own — {@code Module},
 * {@code InnerClasses}, {@code BootstrapMethods}, {@code Record} — is visited row by row
 * after the attribute itself; the attributes of a record component are visited after the
 * component. Nothing is looked up beyond the lists of the model, and nothing here throws
 * on a malformed model: a missing list is empty, a {@code null} element is skipped.
 *
 * @author Eugene Savin
 */
final class ClassFileWalker {

    private final ValidationContext context;
    private final List<ValidationRule> rules;

    ClassFileWalker(ValidationContext context, List<ValidationRule> rules) {
        this.context = context;
        this.rules = rules;
    }

    void walk() {
        ClassFile classFile = context.classFile();
        String classLocation = context.classLocation();
        dispatch(classLocation, (rule, location) -> rule.checkClassFile(classFile, location, context));

        List<ConstantPoolItem> pool = classFile.getConstantPoolList();
        for (int i = 0; i < size(pool); i++) {
            ConstantPoolItem entry = pool.get(i);
            if (entry == null) {
                continue;   // the second position of a CONSTANT_Long_info or CONSTANT_Double_info
            }
            int index = i + 1;
            dispatch(context.constantPoolLocation(index), (rule, location) -> rule.checkConstantPoolEntry(index, entry, location, context));
        }

        walkMembers(classFile.getFieldList(), AttributeSite.FIELD, context::fieldLocation, ValidationRule::checkField);
        walkMembers(classFile.getMethodList(), AttributeSite.METHOD, context::methodLocation, ValidationRule::checkMethod);
        walkAttributes(classFile.getAttributeList(), AttributeSite.CLASS_FILE, classLocation);
    }

    /** Every field or method with its attributes: the item itself first, then its table. */
    private <M> void walkMembers(List<M> members, AttributeSite site, BiFunction<Integer, M, String> locate, Member<M> member) {
        for (int i = 0; i < size(members); i++) {
            M item = members.get(i);
            if (item == null) {
                continue;
            }
            int index = i + 1;
            String location = locate.apply(index, item);
            dispatch(location, (rule, l) -> member.visit(rule, index, item, l, context));
            if (item instanceof HasAttributeList owner) {
                walkAttributes(owner.getAttributeList(), site, location);
            }
        }
    }

    /**
     * One attribute table: the table itself, then each attribute with what it holds. A
     * {@code Code} attribute is an attribute list of its own and is walked like one.
     */
    private void walkAttributes(List<Attribute> attributes, AttributeSite site, String ownerLocation) {
        if (attributes == null) {
            return;
        }
        dispatch(ownerLocation, (rule, location) -> rule.checkAttributes(site, attributes, location, context));
        for (int i = 0; i < size(attributes); i++) {
            Attribute attribute = attributes.get(i);
            if (attribute == null) {
                continue;
            }
            int index = i;
            String location = context.attributeLocation(ownerLocation, attribute);
            dispatch(location, (rule, l) -> rule.checkAttribute(site, index, attribute, l, context));
            if (attribute instanceof CodeAttribute code) {
                walkOperations(code, location);
                walkAttributes(code.getAttributeList(), AttributeSite.CODE, location);
            } else if (attribute instanceof ModuleAttribute module) {
                walkModule(module, location);
            } else if (attribute instanceof InnerClassesAttribute innerClasses) {
                walkRows(innerClasses, innerClasses.getInnerClassList(), "classes", location, ValidationRule::checkInnerClass);
            } else if (attribute instanceof BootstrapMethodsAttribute bootstrapMethods) {
                walkRows(bootstrapMethods, bootstrapMethods.getBootstrapMethods(), "bootstrap_methods", location,
                        ValidationRule::checkBootstrapMethod);
            } else if (attribute instanceof RecordAttribute record) {
                walkRecordComponents(record, location);
            }
        }
    }

    /** The four directive tables of a Module attribute. */
    private void walkModule(ModuleAttribute module, String location) {
        walkRows(module, module.getRequires(), "requires", location, ValidationRule::checkRequires);
        walkRows(module, module.getExports(), "exports", location, ValidationRule::checkExports);
        walkRows(module, module.getOpens(), "opens", location, ValidationRule::checkOpens);
        walkRows(module, module.getProvides(), "provides", location, ValidationRule::checkProvides);
    }

    /** Every component of a Record attribute, then the attributes of each. */
    private void walkRecordComponents(RecordAttribute record, String location) {
        List<RecordComponentInfo> components = record.getComponents();
        for (int i = 0; i < size(components); i++) {
            RecordComponentInfo component = components.get(i);
            if (component == null) {
                continue;
            }
            int index = i;
            String componentLocation = context.recordComponentLocation(location, index, component);
            dispatch(componentLocation, (rule, l) -> rule.checkRecordComponent(record, index, component, l, context));
            walkAttributes(component.getAttributes(), AttributeSite.RECORD_COMPONENT, componentLocation);
        }
    }

    /** The instructions of a Code attribute that the model could decode, addressed by the offset of their opcode in code[]. */
    private void walkOperations(CodeAttribute code, String location) {
        OperationList operationList = code.getOperationList();
        List<Operation> operations = operationList == null ? null : operationList.getOperations();
        for (int i = 0; i < size(operations); i++) {
            Operation operation = operations.get(i);
            if (operation == null) {
                continue;
            }
            int number = i + 1;
            dispatch(context.instructionLocation(location, operation.getOpcodeOffset()),
                    (rule, l) -> rule.checkOperation(code, number, operation, l, context));
        }
    }

    /** Every row of a table inside an attribute. */
    private <A extends Attribute, E> void walkRows(A attribute, List<E> rows, String table, String location, Row<A, E> row) {
        for (int i = 0; i < size(rows); i++) {
            E element = rows.get(i);
            if (element == null) {
                continue;
            }
            int index = i;
            String rowLocation = context.rowLocation(location, table, index);
            dispatch(rowLocation, (rule, l) -> row.visit(rule, attribute, index, element, l, context));
        }
    }

    /**
     * Calls one hook of every rule for one item. A rule that throws is reported and the
     * next rule, and the next item, is visited all the same.
     */
    private void dispatch(String location, Hook hook) {
        for (ValidationRule rule : rules) {
            try {
                hook.call(rule, location);
            } catch (RuntimeException e) {
                context.reportFailure(rule, location, e);
            }
        }
    }

    private static int size(List<?> list) {
        return list == null ? 0 : list.size();
    }

    /** One hook of a rule, bound to one item. */
    @FunctionalInterface
    private interface Hook {
        void call(ValidationRule rule, String location);
    }

    /** The hook for an item that owns an attribute table. */
    @FunctionalInterface
    private interface Member<M> {
        void visit(ValidationRule rule, int index, M item, String location, ValidationContext context);
    }

    /** The hook for a row of a table inside an attribute. */
    @FunctionalInterface
    private interface Row<A, E> {
        void visit(ValidationRule rule, A attribute, int index, E element, String location, ValidationContext context);
    }
}
