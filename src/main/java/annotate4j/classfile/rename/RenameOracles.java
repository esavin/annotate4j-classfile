package annotate4j.classfile.rename;

import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.space.ClassSpace;

import java.util.List;
import java.util.Map;

/**
 * The oracles of a class renaming (plan task 5.7). Signatures only until plan task 5.7
 * builds them.
 *
 * @author Eugene Savin
 */
public final class RenameOracles {

    private RenameOracles() {
    }

    /**
     * The state of the validator over the files of a space.
     *
     * @param violations the normalized violations of every class file, by {@code binaryName@version}
     * @param poolSizes  the number of entries of the pool of every class file, by the same key
     */
    public record Baseline(Map<String, List<String>> violations, Map<String, Integer> poolSizes) {
    }

    public static Baseline baseline(ClassSpace space) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static Baseline state(ClassSpace space, Map<String, String> newToOld) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static List<String> newViolations(Baseline baseline, Baseline state) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static List<String> staleTypes(ClassSpace space, Map<String, String> classes) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static List<String> referencesOutside(ClassSpace space, Map<String, String> classes) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static List<String> redumpDifferences(ClassSpace space) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static Map<String, String> initializationFailures(java.nio.file.Path jar, List<String> classes) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }

    public static List<String> postLinkDifferences(LinkSnapshot expected, LinkSnapshot found) {
        throw new UnsupportedOperationException("RenameOracles comes with plan task 5.7");
    }
}
