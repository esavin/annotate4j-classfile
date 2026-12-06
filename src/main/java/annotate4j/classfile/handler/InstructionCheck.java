package annotate4j.classfile.handler;

import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.HasAttributeList;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.utils.InstructionWalker;

import java.io.PrintStream;
import java.util.List;

/**
 * The instruction representation check of {@link ImageSweep} ({@code --ops}), plan task 0.2.
 * After a class file was read, every {@code Code} attribute of it — of the class, of a field,
 * of a method, or nested in any attribute list, the record components included — is reported on:
 * <ul>
 * <li>(a) {@code getOperationList()} is {@code null}: the model could not decode the
 * {@code code[]} at all;</li>
 * <li>(b) {@code toString()} of an instruction throws;</li>
 * <li>(c) the number of instructions in the list of the model differs from the number that
 * {@link InstructionWalker}, which reads the raw {@code code[]} alone, finds: a list that is
 * silently wrong.</li>
 * </ul>
 * The check is a measurement, it never throws: everything an instruction or the walk of the
 * model raises is caught and counted, apart from {@code OutOfMemoryError}.
 *
 * @author Eugene Savin
 */
final class InstructionCheck {

    private final static String NULL_LIST = "getOperationList() == null";

    private int codeAttributes;
    private int nullLists;
    private int toStringExceptions;
    private int countMismatches;
    private int comparedLists;
    private int walkerUndecodable;
    private int internalErrors;
    private int problemAttributes;

    private final ProblemKinds nullListExamples = new ProblemKinds();
    private final ProblemKinds toStringKinds = new ProblemKinds();
    private final ProblemKinds mismatchKinds = new ProblemKinds();
    private final ProblemKinds undecodableKinds = new ProblemKinds();
    private final ProblemKinds internalErrorKinds = new ProblemKinds();

    /** Examines every {@code Code} attribute of a class file that was read; {@code file} names it in the examples. */
    void examine(ClassFile classFile, String file) {
        try {
            List<ConstantPoolItem> pool = classFile.getConstantPoolList();
            String where = file + ": " + className(pool, classFile.getThisClassIndex());
            examine(pool, classFile.getAttributeList(), where);
            List<Field> fields = classFile.getFieldList();
            if (fields != null) {
                for (Field field : fields) {
                    examine(pool, field.getAttributeList(), where + "." + utf8(pool, field.getNameIndex()));
                }
            }
            List<Method> methods = classFile.getMethodList();
            if (methods != null) {
                for (Method method : methods) {
                    examine(pool, method.getAttributeList(),
                            where + "." + utf8(pool, method.getNameIndex()) + utf8(pool, method.getDescriptorIndex()));
                }
            }
        } catch (OutOfMemoryError e) {
            throw e;
        } catch (Throwable failure) {
            // the check itself failed on this class file: a problem of the tool, counted as such
            internalErrors++;
            internalErrorKinds.add(ImageSweep.kindOf(failure), file);
        }
    }

    /** Examines every attribute of one attribute list; the {@code Code} attributes, and whatever lists the other attributes carry. */
    private void examine(List<ConstantPoolItem> pool, List<Attribute> attributes, String where) {
        if (attributes == null) {
            return;
        }
        for (Attribute attribute : attributes) {
            if (attribute instanceof CodeAttribute) {
                CodeAttribute code = (CodeAttribute) attribute;
                check(code, where);
                examine(pool, code.getAttributeList(), where + " / attribute Code");
            } else if (attribute instanceof RecordAttribute) {
                // the attributes of a record component sit inside the Record attribute
                List<RecordComponentInfo> components = ((RecordAttribute) attribute).getComponents();
                if (components != null) {
                    for (RecordComponentInfo component : components) {
                        examine(pool, component.getAttributes(), where + " / record component " + utf8(pool, component.getNameIndex()));
                    }
                }
            } else if (attribute instanceof HasAttributeList) {
                examine(pool, ((HasAttributeList) attribute).getAttributeList(), where + " / attribute " + attributeName(pool, attribute));
            }
        }
    }

    private void check(CodeAttribute codeAttribute, String where) {
        codeAttributes++;
        boolean problem = false;
        OperationList operationList = codeAttribute.getOperationList();
        List<Operation> operations = operationList == null ? null : operationList.getOperations();
        if (operations == null) {
            nullLists++;
            nullListExamples.add(NULL_LIST, where);
            problem = true;
        }
        byte[] code = codeAttribute.getCode();
        InstructionWalker.Walk walk = InstructionWalker.walk(code == null ? new byte[0] : code);
        if (!walk.isDecodable()) {
            walkerUndecodable++;
            undecodableKinds.add(walk.getProblem(), where + ": " + walk);
            problem = true;
        }
        if (operations == null) {
            problemAttributes++;
            return;
        }
        if (walk.isDecodable()) {
            comparedLists++;
            if (operations.size() != walk.getCount()) {
                countMismatches++;
                mismatchKinds.add("model " + (operations.size() > walk.getCount() ? "more" : "fewer") + " instructions than the walker",
                        where + ": model " + operations.size() + ", walker " + walk.getCount());
                problem = true;
            }
        }
        for (int i = 0; i < operations.size(); i++) {
            Operation operation = operations.get(i);
            try {
                operation.toString();
            } catch (OutOfMemoryError e) {
                throw e;
            } catch (Throwable failure) {
                toStringExceptions++;
                toStringKinds.add(failure.getClass().getSimpleName() + " in "
                                + (operation == null ? "a null instruction" : operation.getClass().getSimpleName() + ".toString()"),
                        where + ": instruction " + i);
                problem = true;
            }
        }
        if (problem) {
            problemAttributes++;
        }
    }

    /** The number of {@code Code} attributes with at least one problem of any kind. */
    int problemAttributes() {
        return problemAttributes;
    }

    /** The number of class files the check could not walk at all. */
    int internalErrors() {
        return internalErrors;
    }

    void report(PrintStream out) {
        out.println("--- instruction representation (--ops)");
        out.println("Code attributes examined: " + codeAttributes);
        out.println("operation list null (a): " + nullLists);
        out.println("toString() exceptions (b): " + toStringExceptions + " instructions");
        out.println("count mismatches (c): " + countMismatches + " of " + comparedLists + " lists compared with the walker");
        out.println("arrays the walker could not decode: " + walkerUndecodable);
        out.println("Code attributes with problems: " + problemAttributes);
        section(out, "(a) operation list null", nullListExamples);
        section(out, "(b) toString() exceptions by exception and instruction class", toStringKinds);
        section(out, "(c) count mismatches with the walker", mismatchKinds);
        section(out, "arrays the walker could not decode", undecodableKinds);
        if (internalErrors > 0) {
            out.println("--- internal errors of the check: " + internalErrors + " class file(s)");
            internalErrorKinds.print(out);
        }
    }

    private static void section(PrintStream out, String title, ProblemKinds kinds) {
        if (kinds.isEmpty()) {
            out.println("--- " + title + ": none");
        } else {
            out.println("--- " + title);
            kinds.print(out);
        }
    }

    private static String className(List<ConstantPoolItem> pool, Short thisClassIndex) {
        if (thisClassIndex == null) {
            return "?";
        }
        try {
            ConstantPoolItem item = pool.get((thisClassIndex & 0xFFFF) - 1);
            return item instanceof ClassInfo ? utf8(pool, ((ClassInfo) item).getNameIndex()) : "?";
        } catch (RuntimeException e) {
            return "?";
        }
    }

    private static String attributeName(List<ConstantPoolItem> pool, Attribute attribute) {
        return utf8(pool, attribute.getAttributeNameIndex());
    }

    /** The string of the {@code CONSTANT_Utf8_info} at {@code index}, an {@code u2} read into a signed type, or {@code ?}. */
    private static String utf8(List<ConstantPoolItem> pool, Short index) {
        return index == null ? "?" : utf8(pool, index.intValue());
    }

    private static String utf8(List<ConstantPoolItem> pool, int index) {
        try {
            ConstantPoolItem item = pool.get((index & 0xFFFF) - 1);
            return item instanceof Utf8Info ? ((Utf8Info) item).getBytesStr() : "<not a Utf8 entry>";
        } catch (RuntimeException e) {
            return "?";
        }
    }
}
