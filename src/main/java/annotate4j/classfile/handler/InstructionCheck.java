package annotate4j.classfile.handler;

import annotate4j.classfile.structure.ClassFile;

import java.io.PrintStream;

/**
 * The instruction representation check of {@link ImageSweep} ({@code --ops}), plan task 0.2.
 * After a class file was read, every {@code Code} attribute of it — of the class, of a field,
 * of a method, or nested in any attribute list, the record components included — is reported on:
 * (a) {@code getOperationList()} is {@code null}: the model could not decode the {@code code[]}
 * at all; (b) {@code toString()} of an instruction throws; (c) the number of instructions in
 * the list of the model differs from the number that {@link annotate4j.classfile.utils.InstructionWalker},
 * which reads the raw {@code code[]} alone, finds: a list that is silently wrong.
 * The check is a measurement, it never throws: everything an instruction or the walk of the
 * model raises is caught and counted, apart from {@code OutOfMemoryError}.
 *
 * @author Eugene Savin
 */
final class InstructionCheck {

    /** Examines every {@code Code} attribute of a class file that was read; {@code file} names it in the examples. */
    void examine(ClassFile classFile, String file) {
        throw new UnsupportedOperationException("InstructionCheck is not implemented yet");
    }

    /** The number of {@code Code} attributes with at least one problem of any kind. */
    int problemAttributes() {
        throw new UnsupportedOperationException("InstructionCheck is not implemented yet");
    }

    /** The number of class files the check could not walk at all. */
    int internalErrors() {
        throw new UnsupportedOperationException("InstructionCheck is not implemented yet");
    }

    void report(PrintStream out) {
        throw new UnsupportedOperationException("InstructionCheck is not implemented yet");
    }
}
