package annotate4j.classfile.handler;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts problems by kind and keeps a few examples per kind: what the summaries of
 * {@link ImageSweep} are printed from. A kind is the text two problems share — the classes
 * of an exception chain and a message without its numbers — an example says where one
 * of them was met.
 *
 * @author Eugene Savin
 */
final class ProblemKinds {

    /** How many examples of one kind are kept. */
    private final static int MAX_EXAMPLES = 3;

    /** How many kinds are printed; the kinds beyond them are summed up in one line. */
    private final static int MAX_PRINTED_KINDS = 40;

    private final static class Kind {

        private int count;
        private final List<String> examples = new ArrayList<>();

    }

    private final Map<String, Kind> kinds = new HashMap<>();
    private int total;

    /** Counts one problem of the given kind and keeps the example unless the kind already has enough of them. */
    void add(String kind, String example) {
        Kind counted = kinds.computeIfAbsent(kind, key -> new Kind());
        counted.count++;
        if (counted.examples.size() < MAX_EXAMPLES) {
            counted.examples.add(example);
        }
        total++;
    }

    /** The number of problems counted, examples of one kind included. */
    int total() {
        return total;
    }

    boolean isEmpty() {
        return kinds.isEmpty();
    }

    /** Prints every kind with its count and its examples, the most frequent kind first. */
    void print(PrintStream out) {
        List<Map.Entry<String, Kind>> sorted = new ArrayList<>(kinds.entrySet());
        sorted.sort(Comparator.comparingInt((Map.Entry<String, Kind> entry) -> -entry.getValue().count)
                .thenComparing(Map.Entry::getKey));
        for (int i = 0; i < sorted.size(); i++) {
            Kind kind = sorted.get(i).getValue();
            if (i == MAX_PRINTED_KINDS) {
                int moreKinds = sorted.size() - i;
                int moreProblems = total;
                for (int j = 0; j < i; j++) {
                    moreProblems -= sorted.get(j).getValue().count;
                }
                out.println(pad(moreProblems) + "  ... and " + moreKinds + " more kind" + (moreKinds == 1 ? "" : "s")
                        + " with " + moreProblems + " problem" + (moreProblems == 1 ? "" : "s") + " in total");
                return;
            }
            out.println(pad(kind.count) + "  " + sorted.get(i).getKey());
            for (String example : kind.examples) {
                out.println("         e.g. " + example);
            }
        }
    }

    private static String pad(int number) {
        String digits = String.valueOf(number);
        return " ".repeat(Math.max(0, 8 - digits.length())) + digits;
    }
}
