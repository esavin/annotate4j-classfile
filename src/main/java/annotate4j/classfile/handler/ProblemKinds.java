package annotate4j.classfile.handler;

import java.io.PrintStream;

/**
 * Counts problems by kind and keeps a few examples per kind: what the summaries of
 * {@link ImageSweep} are printed from. A kind is the text two problems share — the classes
 * of an exception chain and a message without its numbers — an example says where one
 * of them was met.
 *
 * @author Eugene Savin
 */
final class ProblemKinds {

    /** Counts one problem of the given kind and keeps the example unless the kind already has enough of them. */
    void add(String kind, String example) {
        throw new UnsupportedOperationException("ProblemKinds is not implemented yet");
    }

    /** The number of problems counted, examples of one kind included. */
    int total() {
        throw new UnsupportedOperationException("ProblemKinds is not implemented yet");
    }

    boolean isEmpty() {
        throw new UnsupportedOperationException("ProblemKinds is not implemented yet");
    }

    /** Prints every kind with its count and its examples, the most frequent kind first. */
    void print(PrintStream out) {
        throw new UnsupportedOperationException("ProblemKinds is not implemented yet");
    }
}
